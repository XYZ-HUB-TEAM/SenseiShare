package com.senseishare.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.VideoFile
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.senseishare.app.data.FormatUtils
import com.senseishare.app.model.ShareMode
import com.senseishare.app.model.TransferDirection
import com.senseishare.app.model.TransferHistoryRecord
import com.senseishare.app.model.TransferStatus
import com.senseishare.app.theme.SenseiColors
import com.senseishare.app.theme.SenseiFontFamily
import com.senseishare.app.ui.components.senseiBounceClick
import com.senseishare.app.ui.components.senseiEntrance
import java.util.Calendar
import java.util.Locale

private enum class HistoryFilter(val label: String) {
    ALL("All"), SENT("Sent"), RECEIVED("Received")
}

private enum class TimeBucket(val label: String) {
    TODAY("Today"), YESTERDAY("Yesterday"), EARLIER("Earlier")
}

private fun bucketFor(timestampMs: Long): TimeBucket {
    val now = Calendar.getInstance()
    val startToday = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    val startYesterday = startToday - 86_400_000L
    return when {
        timestampMs >= startToday -> TimeBucket.TODAY
        timestampMs >= startYesterday -> TimeBucket.YESTERDAY
        else -> if (timestampMs <= now.timeInMillis) TimeBucket.EARLIER else TimeBucket.TODAY
    }
}

private fun iconForFile(mimeType: String, fileName: String): ImageVector {
    val lower = fileName.lowercase(Locale.US)
    return when {
        mimeType.startsWith("image/") -> Icons.Rounded.Image
        mimeType.startsWith("video/") -> Icons.Rounded.VideoFile
        mimeType.startsWith("audio/") -> Icons.Rounded.AudioFile
        mimeType == "application/pdf" || lower.endsWith(".pdf") -> Icons.Rounded.PictureAsPdf
        lower.endsWith(".apk") -> Icons.Rounded.Android
        lower.endsWith(".zip") || lower.endsWith(".rar") || lower.endsWith(".7z") -> Icons.Rounded.FolderZip
        mimeType.startsWith("text/") || lower.endsWith(".doc") || lower.endsWith(".docx") || lower.endsWith(".txt") -> Icons.Rounded.Description
        else -> Icons.Rounded.InsertDriveFile
    }
}

private fun modeLabel(mode: ShareMode): String = when (mode) {
    ShareMode.WIFI_LAN -> "Wi-Fi"
    ShareMode.HOTSPOT -> "Hotspot"
    ShareMode.BROWSER -> "Browser"
    ShareMode.WORMHOLE -> "Wormhole"
}

@Composable
fun HistoryScreen(
    records: List<TransferHistoryRecord>,
    onOpenRecord: (TransferHistoryRecord) -> Unit,
    onPreviewRecord: (TransferHistoryRecord) -> Unit = onOpenRecord,
    onResendRecord: (TransferHistoryRecord) -> Unit,
    onDeleteRecord: (TransferHistoryRecord) -> Unit,
    onBatchResend: (List<TransferHistoryRecord>) -> Unit = {},
    onBatchShare: (List<TransferHistoryRecord>) -> Unit = {},
    onBatchDelete: (List<TransferHistoryRecord>) -> Unit = {},
    onExportCsv: (List<TransferHistoryRecord>) -> Unit = {},
    onClearHistory: () -> Unit,
    onSendClick: () -> Unit,
    onReceiveClick: () -> Unit
) {
    var filter by remember { mutableStateOf(HistoryFilter.ALL) }
    var searchQuery by remember { mutableStateOf("") }
    var expandedId by remember { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    var selectMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    val totalSent = remember(records) {
        records.count { it.direction == TransferDirection.SENT && it.status == TransferStatus.COMPLETED }
    }
    val totalReceived = remember(records) {
        records.count { it.direction == TransferDirection.RECEIVED && it.status == TransferStatus.COMPLETED }
    }
    val completedCount = remember(records) {
        records.count { it.status == TransferStatus.COMPLETED }
    }
    val totalBytes = remember(records) {
        records.filter { it.status == TransferStatus.COMPLETED }.sumOf { it.sizeBytes }
    }
    val sentBytes = remember(records) {
        records.filter { it.direction == TransferDirection.SENT && it.status == TransferStatus.COMPLETED }.sumOf { it.sizeBytes }
    }
    val sentRatio = remember(totalBytes, sentBytes) {
        if (totalBytes <= 0L) 0.5f else (sentBytes.toFloat() / totalBytes.toFloat()).coerceIn(0.08f, 0.92f)
    }

    val filtered = remember(records, filter, searchQuery) {
        val q = searchQuery.trim().lowercase(Locale.US)
        records.filter { rec ->
            val matchesFilter = when (filter) {
                HistoryFilter.ALL -> true
                HistoryFilter.SENT -> rec.direction == TransferDirection.SENT
                HistoryFilter.RECEIVED -> rec.direction == TransferDirection.RECEIVED
            }
            val matchesQuery = q.isEmpty() ||
                rec.fileName.lowercase(Locale.US).contains(q) ||
                rec.peerName.lowercase(Locale.US).contains(q) ||
                FormatUtils.fileCategoryLabel(rec.mimeType, rec.fileName).lowercase(Locale.US).contains(q) ||
                modeLabel(rec.mode).lowercase(Locale.US).contains(q)
            matchesFilter && matchesQuery
        }
    }

    val grouped = remember(filtered) {
        TimeBucket.entries.mapNotNull { bucket ->
            val items = filtered.filter { bucketFor(it.timestampMs) == bucket }
            if (items.isEmpty()) null else bucket to items
        }
    }

    val filterIdx = filter.ordinal
    val animatedFilterIdxState = animateFloatAsState(
        targetValue = filterIdx.toFloat(),
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 380f),
        label = "historyFilterSlide"
    )

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 18.dp, bottom = if (selectMode) 174.dp else 114.dp, start = 20.dp, end = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Clean Header
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .senseiEntrance(0, offsetYDp = 12f),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "History",
                            fontFamily = SenseiFontFamily,
                            color = SenseiColors.Titanium,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-0.4).sp
                        )
                        Text(
                            text = when {
                                selectMode -> "${selectedIds.size} selected"
                                records.isEmpty() -> "No activity yet"
                                else -> "${records.size} transfer${if (records.size == 1) "" else "s"} logged"
                            },
                            fontFamily = SenseiFontFamily,
                            color = if (selectMode) SenseiColors.StatusReady else SenseiColors.Pewter,
                            fontSize = 12.sp
                        )
                    }
                    if (records.isNotEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (selectMode) SenseiColors.Titanium else Color(0xFF151519))
                                    .border(0.8.dp, Color(0x1EFFFFFF), RoundedCornerShape(50))
                                    .senseiBounceClick {
                                        if (selectMode) {
                                            selectMode = false
                                            selectedIds = emptySet()
                                        } else {
                                            selectMode = true
                                            expandedId = null
                                        }
                                    }
                                    .padding(horizontal = 11.dp, vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (selectMode) "Done" else "Select",
                                    fontFamily = SenseiFontFamily,
                                    color = if (selectMode) SenseiColors.Obsidian else SenseiColors.Silver,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            if (!selectMode) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(Color(0xFF151519))
                                        .border(0.8.dp, Color(0x1EFFFFFF), RoundedCornerShape(50))
                                        .senseiBounceClick { onExportCsv(filtered) }
                                        .padding(horizontal = 11.dp, vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "CSV",
                                        fontFamily = SenseiFontFamily,
                                        color = SenseiColors.Silver,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(Color(0xFF151519))
                                        .border(0.8.dp, Color(0x1EFFFFFF), RoundedCornerShape(50))
                                        .senseiBounceClick { confirmClear = true }
                                        .padding(horizontal = 11.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Clear history",
                                        tint = SenseiColors.Ash,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                            } else {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(Color(0xFF151519))
                                        .border(0.8.dp, Color(0x1EFFFFFF), RoundedCornerShape(50))
                                        .senseiBounceClick {
                                            selectedIds = if (selectedIds.size == filtered.size && filtered.isNotEmpty()) {
                                                emptySet()
                                            } else {
                                                filtered.map { it.id }.toSet()
                                            }
                                        }
                                        .padding(horizontal = 11.dp, vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (selectedIds.size == filtered.size && filtered.isNotEmpty()) "None" else "All",
                                        fontFamily = SenseiFontFamily,
                                        color = SenseiColors.Silver,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 2. Unified Summary Card with Sent/Received Data Ratio Bar
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .senseiEntrance(40, offsetYDp = 14f)
                        .clip(RoundedCornerShape(24.dp))
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(0xFF15151A), Color(0xFF0E0E12))
                            )
                        )
                        .border(0.85.dp, Color(0x20FFFFFF), RoundedCornerShape(24.dp))
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Column {
                            Text(
                                text = "Total moved",
                                fontFamily = SenseiFontFamily,
                                color = SenseiColors.Pewter,
                                fontSize = 11.5.sp
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = FormatUtils.formatBytes(totalBytes),
                                fontFamily = SenseiFontFamily,
                                color = SenseiColors.Titanium,
                                fontSize = 28.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = (-0.6).sp
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color(0xFF1E1E25))
                                .border(0.75.dp, Color(0x1CFFFFFF), RoundedCornerShape(50))
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = if (records.isEmpty()) "Ready"
                                else "${(completedCount * 100 / records.size)}% ok",
                                fontFamily = SenseiFontFamily,
                                color = if (records.isNotEmpty() && completedCount == records.size) {
                                    SenseiColors.StatusReady
                                } else {
                                    SenseiColors.Silver
                                },
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    // Slim Sent vs Received distribution bar
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color(0xFF22222A))
                    ) {
                        if (totalBytes > 0L) {
                            Row(modifier = Modifier.fillMaxSize()) {
                                Box(
                                    modifier = Modifier
                                        .weight(sentRatio)
                                        .fillMaxHeight()
                                        .background(SenseiColors.Titanium)
                                )
                                Spacer(modifier = Modifier.width(2.dp))
                                Box(
                                    modifier = Modifier
                                        .weight(1f - sentRatio)
                                        .fillMaxHeight()
                                        .background(SenseiColors.StatusReady.copy(alpha = 0.78f))
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        SummaryStat(
                            dotColor = SenseiColors.Titanium,
                            label = "Sent",
                            value = totalSent.toString()
                        )
                        SummaryStat(
                            dotColor = SenseiColors.StatusReady,
                            label = "Received",
                            value = totalReceived.toString()
                        )
                        SummaryStat(
                            dotColor = SenseiColors.Pewter,
                            label = "Files",
                            value = completedCount.toString()
                        )
                    }
                }
            }

            // 3. Search Bar (only shown once history has items)
            if (records.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .senseiEntrance(75, offsetYDp = 12f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xFF101014))
                            .border(0.8.dp, Color(0x1CFFFFFF), RoundedCornerShape(16.dp))
                            .padding(horizontal = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = SenseiColors.Pewter,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(modifier = Modifier.width(9.dp))
                        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (searchQuery.isEmpty()) {
                                Text(
                                    text = "Search files, devices or type…",
                                    fontFamily = SenseiFontFamily,
                                    color = SenseiColors.Smoke,
                                    fontSize = 13.sp
                                )
                            }
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                textStyle = TextStyle(
                                    fontFamily = SenseiFontFamily,
                                    color = SenseiColors.Titanium,
                                    fontSize = 13.sp
                                ),
                                cursorBrush = SolidColor(SenseiColors.Titanium),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (searchQuery.isNotEmpty()) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear search",
                                tint = SenseiColors.Ash,
                                modifier = Modifier
                                    .size(16.dp)
                                    .senseiBounceClick { searchQuery = "" }
                            )
                        }
                    }
                }
            }

            // 4. Sliding Segmented Filter (exact inner-track slider)
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(42.dp)
                        .senseiEntrance(95, offsetYDp = 12f)
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xFF101014))
                        .border(0.8.dp, Color(0x1EFFFFFF), RoundedCornerShape(50))
                        .padding(3.dp)
                ) {
                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val segW = maxWidth / 3f
                        Box(
                            modifier = Modifier
                                .width(segW)
                                .fillMaxHeight()
                                .graphicsLayer {
                                    translationX = animatedFilterIdxState.value * segW.toPx()
                                }
                                .clip(RoundedCornerShape(50))
                                .background(Color(0xFF232329))
                                .border(0.75.dp, Color(0x28FFFFFF), RoundedCornerShape(50))
                        )
                        Row(modifier = Modifier.fillMaxSize()) {
                            HistoryFilter.entries.forEach { f ->
                                val selected = filter == f
                                val col by animateColorAsState(
                                    targetValue = if (selected) SenseiColors.Titanium else SenseiColors.Pewter,
                                    animationSpec = tween(180),
                                    label = "historyFilterColor"
                                )
                                val count = when (f) {
                                    HistoryFilter.ALL -> records.size
                                    HistoryFilter.SENT -> records.count { it.direction == TransferDirection.SENT }
                                    HistoryFilter.RECEIVED -> records.count { it.direction == TransferDirection.RECEIVED }
                                }
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .senseiBounceClick(scaleDown = 0.95f) { filter = f },
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Text(
                                        text = f.label,
                                        fontFamily = SenseiFontFamily,
                                        color = col,
                                        fontSize = 12.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                    )
                                    if (count > 0) {
                                        Spacer(modifier = Modifier.width(5.dp))
                                        Text(
                                            text = count.toString(),
                                            fontFamily = SenseiFontFamily,
                                            color = if (selected) SenseiColors.Silver else SenseiColors.Smoke,
                                            fontSize = 10.5.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 5. Empty State or Grouped Timeline
            if (filtered.isEmpty()) {
                item {
                    val hasAny = records.isNotEmpty()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .senseiEntrance(120, offsetYDp = 14f)
                            .clip(RoundedCornerShape(24.dp))
                            .background(Color(0xFF0F0F13))
                            .border(0.8.dp, Color(0x18FFFFFF), RoundedCornerShape(24.dp))
                            .padding(vertical = 36.dp, horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(50.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF17171D))
                                .border(0.8.dp, Color(0x1EFFFFFF), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (hasAny) Icons.Rounded.Search else Icons.Rounded.History,
                                contentDescription = null,
                                tint = SenseiColors.Silver,
                                modifier = Modifier.size(23.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = if (hasAny) "No matching transfers" else "No transfers yet",
                            fontFamily = SenseiFontFamily,
                            color = SenseiColors.Titanium,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (hasAny) {
                                "Try a different keyword or switch back to All."
                            } else {
                                "Files you send or receive appear here so you can reopen or resend them in one tap."
                            },
                            fontFamily = SenseiFontFamily,
                            color = SenseiColors.Pewter,
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        )
                        Spacer(modifier = Modifier.height(18.dp))
                        if (hasAny) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(SenseiColors.Titanium)
                                    .senseiBounceClick {
                                        searchQuery = ""
                                        filter = HistoryFilter.ALL
                                    }
                                    .padding(horizontal = 20.dp, vertical = 9.dp)
                            ) {
                                Text(
                                    text = "Reset filters",
                                    fontFamily = SenseiFontFamily,
                                    color = SenseiColors.Obsidian,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        } else {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(SenseiColors.Titanium)
                                        .senseiBounceClick { onSendClick() }
                                        .padding(horizontal = 18.dp, vertical = 9.dp)
                                ) {
                                    Text(
                                        text = "Send files",
                                        fontFamily = SenseiFontFamily,
                                        color = SenseiColors.Obsidian,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(Color(0xFF1A1A20))
                                        .border(0.8.dp, Color(0x20FFFFFF), RoundedCornerShape(50))
                                        .senseiBounceClick { onReceiveClick() }
                                        .padding(horizontal = 18.dp, vertical = 9.dp)
                                ) {
                                    Text(
                                        text = "Receive",
                                        fontFamily = SenseiFontFamily,
                                        color = SenseiColors.Titanium,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                grouped.forEach { (bucket, bucketItems) ->
                    item(key = "header_${bucket.name}") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp, start = 4.dp, end = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = bucket.label,
                                fontFamily = SenseiFontFamily,
                                color = SenseiColors.Ash,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "${bucketItems.size}",
                                fontFamily = SenseiFontFamily,
                                color = SenseiColors.Smoke,
                                fontSize = 11.sp
                            )
                        }
                    }

                    itemsIndexed(bucketItems, key = { _, r -> r.id }) { idx, rec ->
                        val isExpanded = expandedId == rec.id
                        val isSelected = rec.id in selectedIds
                        HistoryItemCard(
                            rec = rec,
                            expanded = !selectMode && isExpanded,
                            selectMode = selectMode,
                            selected = isSelected,
                            delayMs = (idx * 30).coerceAtMost(210),
                            onToggleExpand = {
                                if (selectMode) {
                                    selectedIds = if (isSelected) selectedIds - rec.id else selectedIds + rec.id
                                } else {
                                    expandedId = if (isExpanded) null else rec.id
                                }
                            },
                            onPreview = { onPreviewRecord(rec) },
                            onOpen = { onOpenRecord(rec) },
                            onResend = { onResendRecord(rec) },
                            onDelete = {
                                if (expandedId == rec.id) expandedId = null
                                onDeleteRecord(rec)
                            }
                        )
                    }
                }
            }
        }

        // Batch Multi-Select Action Bar floating above the bottom dock
        AnimatedVisibility(
            visible = selectMode && selectedIds.isNotEmpty(),
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(140)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(start = 20.dp, end = 20.dp, bottom = 92.dp)
        ) {
            val selectedItems = records.filter { it.id in selectedIds }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0xF5181820))
                    .border(1.dp, SenseiColors.HairlineBright, RoundedCornerShape(20.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(SenseiColors.Titanium)
                        .senseiBounceClick {
                            onBatchResend(selectedItems)
                            selectMode = false
                            selectedIds = emptySet()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "RESEND (${selectedItems.size})",
                        color = SenseiColors.Obsidian,
                        fontSize = 10.5.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(0.9f)
                        .height(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF23232E))
                        .border(0.8.dp, SenseiColors.HairlineBright, RoundedCornerShape(12.dp))
                        .senseiBounceClick {
                            onBatchShare(selectedItems)
                            selectMode = false
                            selectedIds = emptySet()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "SHARE",
                        color = SenseiColors.Titanium,
                        fontSize = 10.5.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                }
                Box(
                    modifier = Modifier
                        .height(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0x28EF4444))
                        .border(0.8.dp, Color(0x55EF4444), RoundedCornerShape(12.dp))
                        .senseiBounceClick {
                            onBatchDelete(selectedItems)
                            selectMode = false
                            selectedIds = emptySet()
                        }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "DEL",
                        color = Color(0xFFFCA5A5),
                        fontSize = 10.5.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Clear History Confirmation Dialog
        AnimatedVisibility(
            visible = confirmClear,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(150))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.68f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { confirmClear = false }
                    .padding(horizontal = 28.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(26.dp))
                        .background(Color(0xFF121216))
                        .border(0.9.dp, Color(0x28FFFFFF), RoundedCornerShape(26.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {}
                        .padding(22.dp)
                ) {
                    Text(
                        text = "Clear transfer history?",
                        fontFamily = SenseiFontFamily,
                        color = SenseiColors.Titanium,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "This removes the activity log only. Files already saved in Downloads/SenseiShare stay safe.",
                        fontFamily = SenseiFontFamily,
                        color = SenseiColors.Ash,
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp
                    )
                    Spacer(modifier = Modifier.height(20.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0xFF1E1E25))
                                .senseiBounceClick { confirmClear = false },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Cancel",
                                fontFamily = SenseiFontFamily,
                                color = SenseiColors.Silver,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(SenseiColors.Titanium)
                                .senseiBounceClick {
                                    confirmClear = false
                                    onClearHistory()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Clear all",
                                fontFamily = SenseiFontFamily,
                                color = SenseiColors.Obsidian,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryStat(dotColor: Color, label: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = "$label ",
            fontFamily = SenseiFontFamily,
            color = SenseiColors.Pewter,
            fontSize = 11.5.sp
        )
        Text(
            text = value,
            fontFamily = SenseiFontFamily,
            color = SenseiColors.Titanium,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun HistoryItemCard(
    rec: TransferHistoryRecord,
    expanded: Boolean,
    selectMode: Boolean = false,
    selected: Boolean = false,
    delayMs: Int,
    onToggleExpand: () -> Unit,
    onPreview: () -> Unit = {},
    onOpen: () -> Unit,
    onResend: () -> Unit,
    onDelete: () -> Unit
) {
    val isSent = rec.direction == TransferDirection.SENT
    val statusColor = when (rec.status) {
        TransferStatus.COMPLETED -> SenseiColors.StatusReady
        TransferStatus.FAILED -> SenseiColors.StatusError
        else -> SenseiColors.Pewter
    }
    val hasUri = !rec.localUriString.isNullOrBlank()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(if (selected) Color(0xFF171E1B) else Color(0xFF101015))
            .border(
                if (selected) 1.dp else 0.8.dp,
                when {
                    selected -> SenseiColors.StatusReady.copy(alpha = 0.65f)
                    expanded -> Color(0x32FFFFFF)
                    else -> Color(0x18FFFFFF)
                },
                RoundedCornerShape(20.dp)
            )
            .senseiBounceClick(scaleDown = 0.985f) { onToggleExpand() }
            .padding(horizontal = 13.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (selectMode) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(if (selected) SenseiColors.StatusReady else Color(0xFF1D1D26))
                        .border(
                            1.2.dp,
                            if (selected) SenseiColors.StatusReady else Color(0x40FFFFFF),
                            CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (selected) {
                        Text(
                            text = "✓",
                            color = SenseiColors.Obsidian,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
                Spacer(modifier = Modifier.width(10.dp))
            }
            // Smart file-type icon tile with direction corner pill
            Box(modifier = Modifier.size(44.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF191920))
                        .border(0.75.dp, Color(0x1EFFFFFF), RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    com.senseishare.app.ui.components.MediaThumbnail(
                        uriString = rec.localUriString,
                        mimeType = rec.mimeType,
                        fileName = rec.fileName
                    ) {
                        Icon(
                            imageVector = iconForFile(rec.mimeType, rec.fileName),
                            contentDescription = null,
                            tint = SenseiColors.Titanium,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(if (isSent) SenseiColors.Titanium else SenseiColors.StatusReady)
                        .border(1.5.dp, Color(0xFF101015), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isSent) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward,
                        contentDescription = null,
                        tint = SenseiColors.Obsidian,
                        modifier = Modifier.size(9.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = rec.fileName,
                    fontFamily = SenseiFontFamily,
                    color = SenseiColors.Titanium,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(3.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "${rec.peerName} • ${FormatUtils.formatBytes(rec.sizeBytes)}",
                        fontFamily = SenseiFontFamily,
                        color = SenseiColors.Pewter,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xFF1A1A22))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = modeLabel(rec.mode),
                            fontFamily = SenseiFontFamily,
                            color = SenseiColors.Ash,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = FormatUtils.formatRelativeTime(rec.timestampMs),
                    fontFamily = SenseiFontFamily,
                    color = SenseiColors.Pewter,
                    fontSize = 10.5.sp
                )
                Spacer(modifier = Modifier.height(5.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(statusColor)
                    )
                    if (rec.status != TransferStatus.COMPLETED) {
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (rec.status == TransferStatus.FAILED) "Failed" else "Cancelled",
                            fontFamily = SenseiFontFamily,
                            color = statusColor,
                            fontSize = 10.sp
                        )
                    }
                }
            }
        }

        // Smooth inline action drawer on tap
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(tween(220)) + fadeIn(tween(180)),
            exit = shrinkVertically(tween(180)) + fadeOut(tween(120))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (hasUri) {
                    ActionPill(
                        icon = Icons.Rounded.OpenInNew,
                        label = "Preview",
                        primary = true,
                        modifier = Modifier.weight(1f),
                        onClick = onPreview
                    )
                    ActionPill(
                        icon = Icons.Rounded.Send,
                        label = "Send",
                        primary = false,
                        modifier = Modifier.weight(0.9f),
                        onClick = onResend
                    )
                }
                ActionPill(
                    icon = Icons.Rounded.DeleteOutline,
                    label = "Remove",
                    primary = false,
                    modifier = if (hasUri) Modifier.width(92.dp) else Modifier.weight(1f),
                    onClick = onDelete
                )
            }
        }
    }
}

@Composable
private fun ActionPill(
    icon: ImageVector,
    label: String,
    primary: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        modifier = modifier
            .height(36.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(if (primary) SenseiColors.Titanium else Color(0xFF1A1A22))
            .border(
                0.75.dp,
                if (primary) Color.Transparent else Color(0x1CFFFFFF),
                RoundedCornerShape(11.dp)
            )
            .senseiBounceClick(scaleDown = 0.94f) { onClick() },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (primary) SenseiColors.Obsidian else SenseiColors.Silver,
            modifier = Modifier.size(14.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            fontFamily = SenseiFontFamily,
            color = if (primary) SenseiColors.Obsidian else SenseiColors.Silver,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium
        )
    }
}
