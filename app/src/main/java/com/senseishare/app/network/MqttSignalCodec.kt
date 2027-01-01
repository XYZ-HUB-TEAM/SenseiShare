package com.senseishare.app.network

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Pure Kotlin MQTT 3.1.1 packet encoder/decoder + AES-256-GCM room signaling encryption.
 * Lets Sensei Share run zero-setup WebRTC signaling over TLS WebSockets (`wss://`) with
 * zero bulky MQTT SDK dependencies and zero plaintext metadata exposed on public brokers.
 */
object MqttSignalCodec {
    private const val PROTOCOL_NAME = "MQTT"
    private const val PROTOCOL_LEVEL_311: Byte = 4
    private const val CLEAN_SESSION: Byte = 0x02

    const val PACKET_CONNECT = 1
    const val PACKET_CONNACK = 2
    const val PACKET_PUBLISH = 3
    const val PACKET_SUBSCRIBE = 8
    const val PACKET_SUBACK = 9
    const val PACKET_PINGREQ = 12
    const val PACKET_PINGRESP = 13
    const val PACKET_DISCONNECT = 14

    const val DEFAULT_PRIMARY_BROKER = "wss://broker.emqx.io:8084/mqtt"
    const val DEFAULT_BACKUP_BROKER = "wss://broker.hivemq.com:8884/mqtt"
    const val DEFAULT_WEB_RECEIVER_URL = "https://xyz-hub-team.github.io/SenseiShare/"

    private const val KEY_SALT = "sensei-share-wormhole-v1|"
    private const val TOPIC_SALT = "sensei-share-topic-v1|"

    data class PublishFrame(val topic: String, val payload: String)

    fun encodeConnect(clientId: String, keepAliveSec: Int = 30): ByteArray {
        val vh = ByteArrayOutputStream().apply {
            writeUtf8(PROTOCOL_NAME)
            write(PROTOCOL_LEVEL_311.toInt())
            write(CLEAN_SESSION.toInt())
            write((keepAliveSec shr 8) and 0xFF)
            write(keepAliveSec and 0xFF)
        }
        val pl = ByteArrayOutputStream().apply {
            writeUtf8(clientId)
        }
        return wrapPacket(0x10, vh.toByteArray() + pl.toByteArray())
    }

    fun encodeSubscribe(packetId: Int, topic: String): ByteArray {
        val vh = ByteArrayOutputStream().apply {
            write((packetId shr 8) and 0xFF)
            write(packetId and 0xFF)
            writeUtf8(topic)
            write(0) // QoS 0
        }
        return wrapPacket(0x82, vh.toByteArray())
    }

    fun encodePublish(topic: String, payload: String): ByteArray {
        val vh = ByteArrayOutputStream().apply {
            writeUtf8(topic)
            write(payload.toByteArray(StandardCharsets.UTF_8))
        }
        return wrapPacket(0x30, vh.toByteArray())
    }

    fun encodePingReq(): ByteArray = byteArrayOf(0xC0.toByte(), 0x00)
    fun encodeDisconnect(): ByteArray = byteArrayOf(0xE0.toByte(), 0x00)

    /**
     * Parses one or more MQTT frames delivered inside a single WebSocket binary message.
     */
    fun decodeFrames(raw: ByteArray): List<Any> {
        val results = mutableListOf<Any>()
        var pos = 0
        while (pos < raw.size) {
            val header = raw[pos].toInt() and 0xFF
            val type = header ushr 4
            val qos = (header ushr 1) and 0x03
            pos++
            var multiplier = 1
            var remaining = 0
            while (pos < raw.size) {
                val digit = raw[pos++].toInt() and 0xFF
                remaining += (digit and 0x7F) * multiplier
                multiplier *= 128
                if ((digit and 0x80) == 0) break
            }
            if (remaining < 0 || pos + remaining > raw.size) break
            val end = pos + remaining
            when (type) {
                PACKET_CONNACK -> {
                    val code = if (remaining >= 2) raw[pos + 1].toInt() and 0xFF else 255
                    results.add(ConnAck(code))
                }
                PACKET_SUBACK -> results.add(SubAck)
                PACKET_PINGRESP -> results.add(PingResp)
                PACKET_PUBLISH -> {
                    if (remaining >= 2) {
                        val topicLen = ((raw[pos].toInt() and 0xFF) shl 8) or (raw[pos + 1].toInt() and 0xFF)
                        val topicStart = pos + 2
                        val topicEnd = topicStart + topicLen
                        if (topicEnd <= end) {
                            val topic = String(raw, topicStart, topicLen, StandardCharsets.UTF_8)
                            var payloadStart = topicEnd
                            if (qos > 0) payloadStart += 2 // skip packet id
                            if (payloadStart <= end) {
                                val payload = String(raw, payloadStart, end - payloadStart, StandardCharsets.UTF_8)
                                results.add(PublishFrame(topic, payload))
                            }
                        }
                    }
                }
            }
            pos = end
        }
        return results
    }

    data class ConnAck(val returnCode: Int) {
        val ok: Boolean get() = returnCode == 0
    }
    data object SubAck
    data object PingResp

    fun deriveTopicBase(code: String): String {
        val digest = sha256((TOPIC_SALT + code.trim()).toByteArray(StandardCharsets.UTF_8))
        val hex = digest.take(10).joinToString("") { "%02x".format(it) }
        return "senseishare/wh/v1/$hex"
    }

    fun deriveRoomKey(code: String): ByteArray =
        sha256((KEY_SALT + code.trim()).toByteArray(StandardCharsets.UTF_8))

    fun encryptSignal(code: String, plaintextJson: String): String {
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(deriveRoomKey(code), "AES"), GCMParameterSpec(128, iv))
        val ct = cipher.doFinal(plaintextJson.toByteArray(StandardCharsets.UTF_8))
        val combined = ByteArray(iv.size + ct.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(ct, 0, combined, iv.size, ct.size)
        return Base64.getEncoder().encodeToString(combined)
    }

    fun decryptSignal(code: String, b64Envelope: String): String? {
        return try {
            val combined = Base64.getDecoder().decode(b64Envelope.trim())
            if (combined.size <= 12 + 16) return null
            val iv = combined.copyOfRange(0, 12)
            val ct = combined.copyOfRange(12, combined.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(deriveRoomKey(code), "AES"), GCMParameterSpec(128, iv))
            String(cipher.doFinal(ct), StandardCharsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    private fun sha256(bytes: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(bytes)

    private fun ByteArrayOutputStream.writeUtf8(value: String) {
        val b = value.toByteArray(StandardCharsets.UTF_8)
        write((b.size shr 8) and 0xFF)
        write(b.size and 0xFF)
        write(b)
    }

    private fun wrapPacket(firstByte: Int, body: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(body.size + 5)
        out.write(firstByte)
        var x = body.size
        do {
            var digit = x % 128
            x /= 128
            if (x > 0) digit = digit or 0x80
            out.write(digit)
        } while (x > 0)
        out.write(body)
        return out.toByteArray()
    }
}
