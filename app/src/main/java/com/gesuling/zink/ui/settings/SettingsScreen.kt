package com.gesuling.zink.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gesuling.zink.ui.anim.pressScale
import com.gesuling.zink.ui.apply.LauncherRegistry
import com.gesuling.zink.ui.components.ZinkToolbarHeader
import com.gesuling.zink.ui.theme.LocalZinkColors
import com.gesuling.zink.ui.theme.TitleFontOption
import com.gesuling.zink.ui.wallpapers.WallpaperBitmapCache
import com.gesuling.zink.ui.wallpapers.WallpaperDownloadQuality
import com.gesuling.zink.ui.wallpapers.WallpaperQualityPreferences
import kotlinx.coroutines.delay

private val Silver = Color(0xFFE0E0E0)
private val Muted = Color(0xFF888888)

class SingleToastManager(private val context: Context) {
    private var currentToast: Toast? = null

    fun showToast(message: String, duration: Int = Toast.LENGTH_SHORT) {
        currentToast?.cancel()
        val newToast = Toast.makeText(context, message, duration)
        currentToast = newToast
        newToast.show()
    }

    fun cancelActive() {
        currentToast?.cancel()
        currentToast = null
    }
}

object ZinkCacheManager {
    fun clearCaches(context: Context): CacheClearResult {
        val ramBytesCleared = WallpaperBitmapCache.clear()

        var diskBytesCleared = 0L
        val cacheDirs = listOfNotNull(context.cacheDir, context.externalCacheDir)
        for (dir in cacheDirs) {
            if (dir.exists() && dir.isDirectory) {
                diskBytesCleared += deleteRecursive(dir)
            }
        }

        return CacheClearResult(ramBytesCleared, diskBytesCleared)
    }

    private fun deleteRecursive(file: java.io.File): Long {
        var cleared = 0L
        if (file.isDirectory) {
            file.listFiles()?.forEach { child ->
                cleared += deleteRecursive(child)
            }
        } else {
            val len = file.length()
            if (file.delete()) {
                cleared += len
            }
        }
        return cleared
    }
}

data class CacheClearResult(val ramBytes: Long, val diskBytes: Long) {
    val totalBytes: Long get() = ramBytes + diskBytes
}

fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format(java.util.Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    return String.format(java.util.Locale.US, "%.1f MB", mb)
}

private fun currentDefaultLauncherSummary(context: Context): String {
    val packageName = LauncherRegistry.detectDefaultLauncherPackage(context)
        ?: return "Apply ZINK icons to your default launcher."
    val label = LauncherRegistry.getApplicationLabel(context, packageName)
    return "Apply ZINK icons to $label."
}

@Composable
fun AnimatedSelectionChip(
    text: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val backgroundColor by animateColorAsState(
        targetValue = if (isSelected) Color(0xFF282830) else Color(0x11FFFFFF),
        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
        label = "chip_bg_color"
    )
    val borderColor by animateColorAsState(
        targetValue = if (isSelected) Color.White.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.08f),
        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
        label = "chip_border_color"
    )
    val textColor by animateColorAsState(
        targetValue = if (isSelected) Color.White else Muted,
        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
        label = "chip_text_color"
    )

    Box(
        modifier = modifier
            .height(36.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(backgroundColor)
            .border(
                width = 1.dp,
                color = borderColor,
                shape = RoundedCornerShape(14.dp)
            )
            .pressScale(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = textColor,
            fontSize = 12.sp,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

@Composable
fun AnimatedTrashCan(
    isAnimating: Boolean,
    modifier: Modifier = Modifier,
    tint: Color = Silver
) {
    val targetAngle = if (isAnimating) -35f else 0f
    val lidRotation by animateFloatAsState(
        targetValue = targetAngle,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "trash_lid_rotation"
    )

    Canvas(
        modifier = modifier.size(20.dp)
    ) {
        val w = size.width
        val h = size.height

        // 1. Trash Can Body
        val bodyPath = Path()
        bodyPath.moveTo(w * 0.22f, h * 0.38f)
        bodyPath.lineTo(w * 0.26f, h * 0.84f)
        bodyPath.quadraticTo(w * 0.27f, h * 0.90f, w * 0.33f, h * 0.90f)
        bodyPath.lineTo(w * 0.67f, h * 0.90f)
        bodyPath.quadraticTo(w * 0.73f, h * 0.90f, w * 0.74f, h * 0.84f)
        bodyPath.lineTo(w * 0.78f, h * 0.38f)
        bodyPath.close()

        drawPath(
            path = bodyPath,
            color = tint,
            style = Stroke(width = w * 0.08f, cap = StrokeCap.Round)
        )

        // Inner vertical rib lines
        drawLine(
            color = tint.copy(alpha = 0.6f),
            start = Offset(w * 0.42f, h * 0.48f),
            end = Offset(w * 0.42f, h * 0.78f),
            strokeWidth = w * 0.06f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint.copy(alpha = 0.6f),
            start = Offset(w * 0.58f, h * 0.48f),
            end = Offset(w * 0.58f, h * 0.78f),
            strokeWidth = w * 0.06f,
            cap = StrokeCap.Round
        )

        // 2. Trash Can Lid with rotation around left hinge
        withTransform({
            rotate(
                degrees = lidRotation,
                pivot = Offset(w * 0.18f, h * 0.32f)
            )
        }) {
            // Lid bar
            drawLine(
                color = tint,
                start = Offset(w * 0.12f, h * 0.32f),
                end = Offset(w * 0.88f, h * 0.32f),
                strokeWidth = w * 0.09f,
                cap = StrokeCap.Round
            )
            // Handle
            val handlePath = Path()
            handlePath.moveTo(w * 0.38f, h * 0.32f)
            handlePath.lineTo(w * 0.38f, h * 0.20f)
            handlePath.lineTo(w * 0.62f, h * 0.20f)
            handlePath.lineTo(w * 0.62f, h * 0.32f)
            drawPath(
                path = handlePath,
                color = tint,
                style = Stroke(width = w * 0.08f, cap = StrokeCap.Round)
            )
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun SettingsScreen(
    headerArtwork: String,
    onHeaderArtworkChange: (String) -> Unit,
    isPureAmoled: Boolean,
    onPureAmoledChange: (Boolean) -> Unit,
    titleFontOption: TitleFontOption = TitleFontOption.DEFAULT,
    onTitleFontChange: (TitleFontOption) -> Unit = {},
    onBackClick: () -> Unit,
    onApplyToLauncherClick: () -> Unit,
    launcherRefreshVersion: Int = 0,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    isSettingsOpen: Boolean = true
) {
    val context = LocalContext.current
    val colors = LocalZinkColors.current
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    val toastManager = remember(context) { SingleToastManager(context) }
    DisposableEffect(Unit) {
        onDispose {
            toastManager.cancelActive()
        }
    }

    var currentLauncherSummary by remember(context) {
        mutableStateOf(currentDefaultLauncherSummary(context))
    }
    LaunchedEffect(launcherRefreshVersion) {
        currentLauncherSummary = currentDefaultLauncherSummary(context)
    }

    var wallpaperQuality by remember {
        mutableStateOf(WallpaperQualityPreferences.get(context))
    }

    var isTrashAnimating by remember { mutableStateOf(false) }
    LaunchedEffect(isTrashAnimating) {
        if (isTrashAnimating) {
            delay(450)
            isTrashAnimating = false
        }
    }

    var showChangelog by remember { mutableStateOf(false) }
    val versionName = remember(context) {
        try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0.1.3"
        } catch (_: Exception) {
            "0.1.3"
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        Column(
            modifier = Modifier.fillMaxSize()
        ) {
            ZinkToolbarHeader(
                title = "SETTINGS",
                subtitle = "PREFERENCES & PACK SYSTEM",
                onBackClick = onBackClick,
                sharedTransitionScope = sharedTransitionScope,
                animatedVisibilityScope = animatedVisibilityScope,
                isSettingsOpen = isSettingsOpen
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(bottom = navBarBottom + 104.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
            ) {
                Spacer(Modifier.height(16.dp))

                // 1. APPEARANCE Group
                SettingsSectionHeader("APPEARANCE")
                Spacer(Modifier.height(8.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(colors.cardBackground)
                        .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(18.dp))
                ) {
                    // Row 1: Pure AMOLED Black
                    SettingsSwitchRow(
                        title = "Pure AMOLED Black",
                        subtitle = "Enable pure black backgrounds.",
                        checked = isPureAmoled,
                        onCheckedChange = onPureAmoledChange
                    )

                    SettingsDivider()

                    // Row 2: Unthemed Icon Scale
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Unthemed Icon Scale", color = Silver, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "Adjust icon size in unsupported launchers.",
                                color = Muted,
                                fontSize = 12.sp
                            )
                        }

                        Spacer(Modifier.width(12.dp))

                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0x22FFFFFF))
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("0.74×", color = Silver, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                    }

                    SettingsDivider()

                    // Row 3: Home Header Artwork
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Text("Home Header Artwork", color = Silver, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf("Frieren", "Obsidian", "Nocturne").forEach { style ->
                                AnimatedSelectionChip(
                                    text = style,
                                    isSelected = headerArtwork == style,
                                    onClick = { onHeaderArtworkChange(style) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    SettingsDivider()

                    // Row 4: Title Font Style
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Text("Title Font Style", color = Silver, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TitleFontOption.entries.forEach { option ->
                                AnimatedSelectionChip(
                                    text = option.label,
                                    isSelected = titleFontOption == option,
                                    onClick = { onTitleFontChange(option) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(20.dp))

                // 2. LAUNCHER & ICONS Group
                SettingsSectionHeader("LAUNCHER & ICONS")
                Spacer(Modifier.height(8.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(colors.cardBackground)
                        .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(18.dp))
                ) {
                    // Row 1: Apply to Launcher
                    SettingsClickableRow(
                        title = "Apply to Launcher",
                        subtitle = currentLauncherSummary,
                        trailing = {
                            Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = Muted)
                        },
                        onClick = {
                            currentLauncherSummary = currentDefaultLauncherSummary(context)
                            onApplyToLauncherClick()
                        }
                    )

                    SettingsDivider()

                    // Row 2: Wallpaper Download Quality
                    SettingsClickableRow(
                        title = "Wallpaper Download Quality",
                        subtitle = "Target resolution for downloaded wallpapers",
                        trailing = {
                            AnimatedContent(
                                targetState = wallpaperQuality.label,
                                transitionSpec = {
                                    (fadeIn(tween(200)) + scaleIn(tween(200), initialScale = 0.85f))
                                        .togetherWith(fadeOut(tween(180)) + scaleOut(tween(180), targetScale = 0.85f))
                                },
                                label = "quality_label_anim"
                            ) { text ->
                                Text(text, color = Silver, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            }
                        },
                        onClick = {
                            wallpaperQuality = if (wallpaperQuality == WallpaperDownloadQuality.ORIGINAL) {
                                WallpaperDownloadQuality.FHD_1080P
                            } else {
                                WallpaperDownloadQuality.ORIGINAL
                            }
                            WallpaperQualityPreferences.set(context, wallpaperQuality)
                            toastManager.showToast("Wallpaper quality: ${wallpaperQuality.label}")
                        }
                    )

                    SettingsDivider()

                    // Row 3: Clear Icon Cache
                    SettingsClickableRow(
                        title = "Clear Icon Cache",
                        subtitle = "Remove cached icons to free up storage.",
                        trailing = {
                            AnimatedTrashCan(
                                isAnimating = isTrashAnimating,
                                tint = Silver
                            )
                        },
                        onClick = {
                            isTrashAnimating = true
                            val result = ZinkCacheManager.clearCaches(context)
                            val ramText = formatBytes(result.ramBytes)
                            val diskText = formatBytes(result.diskBytes)
                            val msg = if (result.totalBytes > 0) {
                                "Cleared $ramText RAM cache and $diskText disk cache."
                            } else {
                                "Cache is already empty (0 KB cleared)."
                            }
                            toastManager.showToast(msg, duration = if (result.totalBytes > 0) Toast.LENGTH_LONG else Toast.LENGTH_SHORT)
                        }
                    )
                }

                Spacer(Modifier.height(20.dp))

                // 3. ABOUT Group
                SettingsSectionHeader("ABOUT")
                Spacer(Modifier.height(8.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(colors.cardBackground)
                        .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(18.dp))
                ) {
                    // Row 1: App Version (Informational)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("App Version", color = Silver, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.height(2.dp))
                            Text("Current installed application version", color = Muted, fontSize = 12.sp)
                        }

                        Spacer(Modifier.width(12.dp))

                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0x22FFFFFF))
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("v$versionName", color = Silver, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        }
                    }

                    SettingsDivider()

                    // Row 2: Changelogs
                    SettingsClickableRow(
                        title = "Changelogs",
                        subtitle = "Explore version history and updates.",
                        trailing = {
                            Icon(
                                imageVector = Icons.Outlined.ChevronRight,
                                contentDescription = "Changelogs",
                                tint = Muted,
                                modifier = Modifier.size(20.dp)
                            )
                        },
                        onClick = {
                            showChangelog = true
                        }
                    )

                    SettingsDivider()

                    // Row 3: GitHub Repository
                    SettingsClickableRow(
                        title = "GitHub Repository",
                        subtitle = "View source code & releases",
                        trailing = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                contentDescription = "GitHub Repository",
                                tint = Silver,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        onClick = {
                            context.startActivity(
                                Intent(
                                    Intent.ACTION_VIEW,
                                    Uri.parse("https://github.com/Gesuling/Zink")
                                )
                            )
                        }
                    )
                }
            }
        }

        if (showChangelog) {
            ChangelogBottomSheet(onDismiss = { showChangelog = false })
        }
    }
}

@Composable
fun SettingsSectionHeader(text: String) {
    val titleFont = com.gesuling.zink.ui.theme.LocalTitleFont.current.fontFamily
    Text(
        text = text,
        color = Muted,
        fontFamily = titleFont,
        fontSize = 11.sp,
        letterSpacing = 2.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 6.dp)
    )
}

@Composable
fun SettingsDivider() {
    HorizontalDivider(
        color = Color.White.copy(alpha = 0.08f),
        thickness = 1.dp
    )
}

@Composable
fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = Silver, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, color = Muted, fontSize = 12.sp)
        }

        Spacer(Modifier.width(12.dp))

        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = Color(0xFF33333E),
                uncheckedThumbColor = Muted,
                uncheckedTrackColor = Color(0x22FFFFFF),
                uncheckedBorderColor = Color.Transparent,
                checkedBorderColor = Color.Transparent
            )
        )
    }
}

@Composable
fun SettingsClickableRow(
    title: String,
    subtitle: String,
    trailing: @Composable () -> Unit,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pressScale(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = Silver, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, color = Muted, fontSize = 12.sp)
        }

        Spacer(Modifier.width(12.dp))

        trailing()
    }
}
