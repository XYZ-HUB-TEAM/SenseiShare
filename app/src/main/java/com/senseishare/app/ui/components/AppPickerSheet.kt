package com.senseishare.app.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.senseishare.app.data.AppExtractor
import com.senseishare.app.data.FormatUtils
import com.senseishare.app.data.InstalledAppInfo
import com.senseishare.app.model.SharedFileItem
import com.senseishare.app.theme.SenseiColors
import com.senseishare.app.theme.SenseiFontFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Obsidian bottom-sheet APK picker for sharing any installed app offline (zero ads).
 */
@Composable
fun AppPickerSheet(
    visible: Boolean,
    onAddApps: (List<SharedFileItem>) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + slideInVertically(initialOffsetY = { it / 2 }, animationSpec = spring(dampingRatio = 0.86f)),
        exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 2 })
    ) {
        var query by remember(visible) { mutableStateOf("") }
        val selectedPkgs = remember(visible) { mutableStateListOf<String>() }

        val apps by produceState<List<InstalledAppInfo>?>(initialValue = null, key1 = visible) {
            value = if (!visible) null else withContext(Dispatchers.IO) {
                AppExtractor.listUserApps(context)
            }
        }

        val filtered = remember(apps, query) {
            val list = apps.orEmpty()
            val q = query.trim().lowercase()
            if (q.isEmpty()) list else list.filter {
                it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q)
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.72f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { onDismiss() }
                .padding(top = 56.dp, start = 12.dp, end = 12.dp, bottom = 12.dp),
            contentAlignment = Alignment.BottomCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.88f)
                    .clip(RoundedCornerShape(30.dp))
                    .background(SenseiColors.Carbon)
                    .border(1.dp, SenseiColors.HairlineBright, RoundedCornerShape(30.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {}
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "SHARE APPS",
                            color = SenseiColors.Pewter,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            letterSpacing = 1.8.sp
                        )
                        Text(
                            text = if (apps == null) "Loading apps…" else "${apps!!.size} installed",
                            color = SenseiColors.Titanium,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(SenseiColors.Graphite)
                            .border(0.8.dp, SenseiColors.Hairline, CircleShape)
                            .senseiBounceClick { onDismiss() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close",
                            tint = SenseiColors.Silver,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                // Search bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(SenseiColors.Graphite)
                        .border(0.8.dp, SenseiColors.Hairline, RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = SenseiColors.Pewter,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text(
                                text = "Search installed apps…",
                                color = SenseiColors.Smoke,
                                fontSize = 13.sp
                            )
                        }
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = TextStyle(color = SenseiColors.Titanium, fontSize = 13.sp),
                            cursorBrush = SolidColor(SenseiColors.Titanium),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (query.isNotEmpty()) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Clear",
                            tint = SenseiColors.Ash,
                            modifier = Modifier
                                .size(15.dp)
                                .senseiBounceClick { query = "" }
                        )
                    }
                }

                // App List
                if (apps == null) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            color = SenseiColors.Titanium,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                } else if (filtered.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No matching apps found",
                            color = SenseiColors.Pewter,
                            fontSize = 13.sp
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(vertical = 2.dp)
                    ) {
                        items(filtered, key = { it.packageName }) { app ->
                            val isSelected = app.packageName in selectedPkgs
                            AppRowItem(
                                app = app,
                                isSelf = app.packageName == context.packageName,
                                selected = isSelected,
                                onToggle = {
                                    if (isSelected) selectedPkgs.remove(app.packageName)
                                    else selectedPkgs.add(app.packageName)
                                }
                            )
                        }
                    }
                }

                // Bottom Action Button
                val count = selectedPkgs.size
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (count > 0) SenseiColors.Titanium else SenseiColors.Charcoal)
                        .senseiBounceClick(enabled = count > 0) {
                            val chosen = apps.orEmpty()
                                .filter { it.packageName in selectedPkgs }
                                .map { AppExtractor.toSharedFileItem(it) }
                            if (chosen.isNotEmpty()) {
                                onAddApps(chosen)
                            }
                            onDismiss()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (count > 0) "ADD $count APP${if (count == 1) "" else "S"}" else "SELECT APPS TO SEND",
                        color = if (count > 0) SenseiColors.Obsidian else SenseiColors.Pewter,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.4.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun AppRowItem(
    app: InstalledAppInfo,
    isSelf: Boolean,
    selected: Boolean,
    onToggle: () -> Unit
) {
    val context = LocalContext.current
    val iconBmp by produceState<Bitmap?>(
        initialValue = MediaThumbnailCache.get("app|${app.packageName}"),
        key1 = app.packageName
    ) {
        if (value == null) {
            value = withContext(Dispatchers.IO) {
                try {
                    val d = context.packageManager.getApplicationIcon(app.packageName)
                    MediaThumbnailCache.drawableToBitmap(d, 128).also {
                        MediaThumbnailCache.put("app|${app.packageName}", it)
                    }
                } catch (_: Exception) {
                    null
                }
            }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) Color(0xFF1E1E26) else SenseiColors.Graphite)
            .border(
                0.8.dp,
                if (selected) Color(0x55FFFFFF) else SenseiColors.Hairline,
                RoundedCornerShape(16.dp)
            )
            .senseiBounceClick(scaleDown = 0.985f) { onToggle() }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(SenseiColors.Slate),
            contentAlignment = Alignment.Center
        ) {
            val bmp = iconBmp
            if (bmp != null && !bmp.isRecycled) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = app.label,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Android,
                    contentDescription = null,
                    tint = SenseiColors.Silver,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = app.label,
                    fontFamily = SenseiFontFamily,
                    color = SenseiColors.Titanium,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (isSelf) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "THIS APP",
                        color = SenseiColors.Obsidian,
                        fontSize = 8.5.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(SenseiColors.Titanium)
                            .padding(horizontal = 6.dp, vertical = 1.5.dp)
                    )
                }
            }
            Text(
                text = buildString {
                    append(FormatUtils.formatBytes(app.sizeBytes))
                    if (app.versionName.isNotBlank()) append(" • v${app.versionName}")
                    if (app.isSplitApk) append(" • Base APK")
                },
                fontFamily = SenseiFontFamily,
                color = SenseiColors.Pewter,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.width(8.dp))

        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(if (selected) SenseiColors.Titanium else Color.Transparent)
                .border(1.2.dp, if (selected) SenseiColors.Titanium else SenseiColors.Smoke, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = SenseiColors.Obsidian,
                    modifier = Modifier.size(13.dp)
                )
            }
        }
    }
}
