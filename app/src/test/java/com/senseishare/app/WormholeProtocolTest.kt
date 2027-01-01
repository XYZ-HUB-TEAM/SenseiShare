package com.senseishare.app

import com.senseishare.app.model.RemoteFileInfo
import com.senseishare.app.model.ShareMode
import com.senseishare.app.model.SharePayload
import com.senseishare.app.network.WormholeControl
import com.senseishare.app.network.WormholeProtocol
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.zip.CRC32

class WormholeProtocolTest {

    @Test
    fun normalizeServerUrl_acceptsHttpsAndAddsSchemeAndRejectsJunk() {
        assertEquals(
            "https://sensei-wormhole.demo.workers.dev",
            WormholeProtocol.normalizeServerUrl("https://sensei-wormhole.demo.workers.dev/")
        )
        assertEquals(
            "https://sensei-wormhole.demo.workers.dev",
            WormholeProtocol.normalizeServerUrl("sensei-wormhole.demo.workers.dev")
        )
        assertEquals(
            "http://192.168.1.50:8787",
            WormholeProtocol.normalizeServerUrl("192.168.1.50:8787")
        )
        assertEquals(
            "http://localhost:8787",
            WormholeProtocol.normalizeServerUrl("http://localhost:8787/")
        )
        assertNull(WormholeProtocol.normalizeServerUrl(""))
        assertNull(WormholeProtocol.normalizeServerUrl("not a url"))
    }

    @Test
    fun parseWormholeInput_handlesCodesUrlsAndQrJson() {
        val defaultServer = "https://wh.senseishare.workers.dev"

        val fromCode = WormholeProtocol.parseWormholeInput("482 910", defaultServer)
        assertNotNull(fromCode)
        assertEquals("482910", fromCode!!.code)
        assertEquals(defaultServer, fromCode.serverUrl)

        val fromUrl = WormholeProtocol.parseWormholeInput("https://other.workers.dev/901234/")
        assertNotNull(fromUrl)
        assertEquals("901234", fromUrl!!.code)
        assertEquals("https://other.workers.dev", fromUrl.serverUrl)

        val qrJson = SharePayload(
            url = "https://qr.workers.dev/556677",
            deviceName = "Pixel",
            mode = ShareMode.WORMHOLE,
            sessionToken = "",
            fileCount = 2,
            totalBytes = 1024L,
            wormholeCode = "556677",
            wormholeServer = "https://qr.workers.dev"
        ).toJsonString()
        val fromQr = WormholeProtocol.parseWormholeInput(qrJson)
        assertNotNull(fromQr)
        assertEquals("556677", fromQr!!.code)
        assertEquals("https://qr.workers.dev", fromQr.serverUrl)

        val instantBare = WormholeProtocol.parseWormholeInput("482910", null)
        assertNotNull(instantBare)
        assertTrue(instantBare!!.isInstant)
        assertEquals("482910", instantBare.code)

        val instantHash = WormholeProtocol.parseWormholeInput("https://xyz-hub-team.github.io/SenseiShare/#778899")
        assertNotNull(instantHash)
        assertTrue(instantHash!!.isInstant)
        assertEquals("778899", instantHash.code)

        assertTrue(WormholeProtocol.looksLikeBareCode("482-910"))
        assertFalse(WormholeProtocol.looksLikeBareCode("12345"))
    }

    @Test
    fun mqttSignalCodec_roundTripsPacketsAndAesGcmEnvelope() {
        val code = "482910"
        val topic = com.senseishare.app.network.MqttSignalCodec.deriveTopicBase(code) + "/s"
        assertTrue(topic.startsWith("senseishare/wh/v1/"))

        val payload = """{"t":"offer","rxId":"abc123","sdp":"v=0\r\n"}"""
        val encrypted = com.senseishare.app.network.MqttSignalCodec.encryptSignal(code, payload)
        assertFalse(encrypted.contains("sdp"))
        assertEquals(payload, com.senseishare.app.network.MqttSignalCodec.decryptSignal(code, encrypted))
        assertNull(com.senseishare.app.network.MqttSignalCodec.decryptSignal("999999", encrypted))

        val connBytes = com.senseishare.app.network.MqttSignalCodec.encodeConnect("ss-test-1")
        assertEquals(0x10, connBytes[0].toInt() and 0xFF)
        val subBytes = com.senseishare.app.network.MqttSignalCodec.encodeSubscribe(1, topic)
        assertEquals(0x82, subBytes[0].toInt() and 0xFF)
        val pubBytes = com.senseishare.app.network.MqttSignalCodec.encodePublish(topic, encrypted)
        val decoded = com.senseishare.app.network.MqttSignalCodec.decodeFrames(
            byteArrayOf(0x20, 0x02, 0x00, 0x00, 0x90.toByte(), 0x03, 0x00, 0x01, 0x00) + pubBytes
        )
        assertEquals(3, decoded.size)
        val ack = decoded[0] as com.senseishare.app.network.MqttSignalCodec.ConnAck
        assertTrue(ack.ok)
        val pub = decoded[2] as com.senseishare.app.network.MqttSignalCodec.PublishFrame
        assertEquals(topic, pub.topic)
        assertEquals(payload, com.senseishare.app.network.MqttSignalCodec.decryptSignal(code, pub.payload))
    }

    @Test
    fun controlMessages_roundTripCleanly() {
        val files = listOf(
            RemoteFileInfo(0, "movie.mp4", 123_456_789L, "video/mp4"),
            RemoteFileInfo(1, "notes.pdf", 4096L, "application/pdf")
        )
        val manifest = WormholeProtocol.parseControl(
            WormholeProtocol.encodeManifest("Sensei OnePlus", files, 123_460_885L)
        ) as WormholeControl.Manifest
        assertEquals("Sensei OnePlus", manifest.senderName)
        assertEquals(2, manifest.files.size)
        assertEquals("movie.mp4", manifest.files[0].name)

        val start = WormholeProtocol.parseControl(
            WormholeProtocol.encodeFileStart(files[0])
        ) as WormholeControl.FileStart
        assertEquals(0, start.index)
        assertEquals("video/mp4", start.mimeType)

        val crc = CRC32().apply { update("123456789".toByteArray(Charsets.UTF_8)) }
        val unsigned = WormholeProtocol.unsignedCrc32(crc)
        assertEquals(0xCBF43926L, unsigned)

        val end = WormholeProtocol.parseControl(
            WormholeProtocol.encodeFileEnd(0, 9L, unsigned)
        ) as WormholeControl.FileEnd
        assertEquals(0xCBF43926L, end.crc32Unsigned)

        assertEquals(WormholeControl.Accept, WormholeProtocol.parseControl(WormholeProtocol.encodeAccept()))
        assertEquals(WormholeControl.Done, WormholeProtocol.parseControl(WormholeProtocol.encodeDone()))
    }

    @Test
    fun parseIceServers_supportsStunAndTurnArrays() {
        val arr = JSONArray().apply {
            put(JSONObject().put("urls", JSONArray().put("stun:stun.cloudflare.com:3478")))
            put(
                JSONObject()
                    .put("urls", JSONArray().put("turn:a.relay.example:3478"))
                    .put("username", "u1")
                    .put("credential", "p1")
            )
        }
        val parsed = WormholeProtocol.parseIceServers(arr)
        assertEquals(2, parsed.size)
        assertFalse(parsed[0].isTurn)
        assertTrue(parsed[1].isTurn)
        assertEquals("u1", parsed[1].username)
        assertEquals("p1", parsed[1].credential)
    }

    @Test
    fun sharePayloadParse_recognizesWormholeLinks() {
        val parsed = SharePayload.parse("https://sensei.workers.dev/123456")
        assertNotNull(parsed)
        assertEquals(ShareMode.WORMHOLE, parsed!!.mode)
        assertEquals("123456", parsed.wormholeCode)
        assertEquals("https://sensei.workers.dev", parsed.wormholeServer)
    }
}
