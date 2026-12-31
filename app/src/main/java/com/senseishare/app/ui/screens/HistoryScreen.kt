package com.senseishare.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.senseishare.app.data.FormatUtils
import com.senseishare.app.model.TransferDirection
import com.senseishare.app.model.TransferHistoryRecord
import com.senseishare.app.model.TransferStatus
import com.senseishare.app.theme.SenseiColors
import com.senseishare.app.ui.components.senseiBounceClick
import com.senseishare.app.ui.components.senseiEntrance

private enum class HistoryFilter(val label: String) {
    ALL("All"), SENT("Sent"), RECEIVED("Received")
}

@Composable
fun HistoryScreen(
    records: List<TransferHistoryRecord>,
    onOpenRecord: (TransferHistoryRecord) -> Unit,
    onClearHistory: () -> Unit
) {
    var filter by remember { mutableStateOf(HistoryFilter.ALL) }

    val filtered = remember(records, filter) {
        when (filter) {
            HistoryFilter.ALL -> records
            HistoryFilter.SENT -> records.filter { it.direction == TransferDirection.SENT }
            HistoryFilter.RECEIVED -> records.filter { it.direction == TransferDirection.RECEIVED }
        }
    }

    val totalSent = remember(records) { records.count { it.direction == TransferDirection.SENT && it.status == TransferStatus.COMPLETED } }
    val totalReceived = remember(records) { records.count { it.direction == TransferDirection.RECEIVED && it.status == TransferStatus.COMPLETED } }
    val totalBytes = remember(records) { records.filter { it.status == TransferStatus.COMPLETED }.sumOf { it.sizeBytes } }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF101014), SenseiColors.Obsidian)
                )
            ),
        contentPadding = PaddingValues(top = 18.dp, bottom = 114.dp, start = 20.dp, end = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .senseiEntrance(0),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Column {
                    Text(
                        text = "ACTIVITY LOG",
                        color = SenseiColors.Pewter,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 2.sp
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Transfer History",
                        color = SenseiColors.Titanium,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                if (records.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(SenseiColors.Graphite)
                            .border(1.dp, SenseiColors.Hairline, CircleShape)
                            .senseiBounceClick { onClearHistory() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Clear history",
                            tint = SenseiColors.Ash,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        // Stats Strip
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .senseiEntrance(60),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StatTile("SENT", totalSent.toString(), Modifier.weight(1f))
                StatTile("RECEIVED", totalReceived.toString(), Modifier.weight(1f))
                StatTile("MOVED", FormatUtils.formatBytes(totalBytes), Modifier.weight(1.3f))
            }
        }

        // Filter Pills
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HistoryFilter.entries.forEach { f ->
                    val selected = filter == f
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (selected) SenseiColors.Titanium else SenseiColors.Graphite)
                            .border(
                                1.dp,
                                if (selected) Color.Transparent else SenseiColors.Hairline,
                                RoundedCornerShape(50)
                            )
                            .senseiBounceClick { filter = f }
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = f.label,
                            color = if (selected) SenseiColors.Obsidian else SenseiColors.Ash,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(SenseiColors.Carbon)
                        .border(1.dp, SenseiColors.Hairline, RoundedCornerShape(24.dp))
                        .padding(vertical = 44.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = null,
                        tint = SenseiColors.Smoke,
                        modifier = Modifier.size(32.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "No transfers yet",
                        color = SenseiColors.Ash,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "Completed drops appear here and open with one tap.",
                        color = SenseiColors.Pewter,
                        fontSize = 12.sp
                    )
                }
            }
        } else {
            itemsIndexed(filtered, key = { _, r -> r.id }) { idx, rec ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .senseiEntrance(delayMillis = (idx * 35).coerceAtMost(260))
                        .clip(RoundedCornerShape(20.dp))
                        .background(SenseiColors.Carbon)
                        .border(1.dp, SenseiColors.Hairline, RoundedCornerShape(20.dp))
                        .senseiBounceClick { onOpenRecord(rec) }
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(SenseiColors.Graphite)
                            .border(1.dp, SenseiColors.HairlineBright, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (rec.direction == TransferDirection.SENT) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward,
                            contentDescription = null,
                            tint = when (rec.status) {
                                TransferStatus.COMPLETED -> SenseiColors.Titanium
                                TransferStatus.FAILED -> SenseiColors.StatusError
                                else -> SenseiColors.Pewter
                            },
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = rec.fileName,
                            color = SenseiColors.Titanium,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "${rec.peerName}  •  ${FormatUtils.formatBytes(rec.sizeBytes)}  •  ${FormatUtils.formatRelativeTime(rec.timestampMs)}",
                            color = SenseiColors.Pewter,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(
                                when (rec.status) {
                                    TransferStatus.COMPLETED -> SenseiColors.StatusReady
                                    TransferStatus.FAILED -> SenseiColors.StatusError
                                    else -> SenseiColors.Smoke
                                }
                            )
                    )
                }
            }
        }
    }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(SenseiColors.Carbon)
            .border(1.dp, SenseiColors.Hairline, RoundedCornerShape(18.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Text(
            text = label,
            color = SenseiColors.Pewter,
            fontSize = 9.sp,
            fontFamily = FontFamily.Monospace,
            letterSpacing = 1.4.sp
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = value,
            color = SenseiColors.Titanium,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}
