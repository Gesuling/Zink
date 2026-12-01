package com.gesuling.zink.ui.settings

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import com.gesuling.zink.update.ZinkUpdateManager
import com.gesuling.zink.ui.anim.pressScale
import com.gesuling.zink.ui.theme.LocalZinkColors

private val Silver = Color(0xFFE0E0E0)
private val Muted = Color(0xFF888888)

fun compareVersions(v1: String, v2: String): Int {
    val parts1 = v1.removePrefix("v").split(".").map { it.toIntOrNull() ?: 0 }
    val parts2 = v2.removePrefix("v").split(".").map { it.toIntOrNull() ?: 0 }
    for (i in 0 until maxOf(parts1.size, parts2.size)) {
        val p1 = parts1.getOrElse(i) { 0 }
        val p2 = parts2.getOrElse(i) { 0 }
        if (p1 != p2) return p1.compareTo(p2)
    }
    return 0
}

data class ReleaseInfo(
    val version: String,
    val date: String,
    val isLatest: Boolean,
    val summary: String,
    val sections: List<ReleaseSection>
)

data class ReleaseSection(
    val title: String,
    val bullets: List<String>
)

private fun parseReleaseSections(body: String): Pair<String, List<ReleaseSection>> {
    val summaryLines = mutableListOf<String>()
    val sections = mutableListOf<ReleaseSection>()
    var currentTitle: String? = null
    var currentBullets = mutableListOf<String>()

    fun finishSection() {
        val title = currentTitle ?: return
        if (currentBullets.isNotEmpty()) {
            sections.add(ReleaseSection(title, currentBullets.toList()))
        }
        currentBullets = mutableListOf()
    }

    body.lines().forEach { rawLine ->
        val line = rawLine.trim()

        when {
            line.isBlank() -> Unit

            line.startsWith("### ") -> {
                finishSection()
                currentTitle = line.removePrefix("### ").trim()
            }

            line.startsWith("## ") || line.startsWith("# ") -> Unit

            line.startsWith("- ") || line.startsWith("* ") -> {
                if (currentTitle == null) {
                    currentTitle = "Updates"
                }
                currentBullets.add(line.drop(2).trim())
            }

            currentTitle == null -> summaryLines.add(line)
        }
    }

    finishSection()

    val summary = summaryLines.joinToString(" ").ifBlank {
        "Release updates and improvements."
    }

    return summary to sections
}

private fun formatReleaseDate(publishedAt: String): String {
    return runCatching {
        val date = java.time.LocalDate.parse(publishedAt.take(10))
        date.format(
            java.time.format.DateTimeFormatter.ofPattern(
                "d MMMM yyyy",
                java.util.Locale.getDefault()
            )
        )
    }.getOrDefault("Date unavailable")
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChangelogBottomSheet(
    onDismiss: () -> Unit
) {
    val colors = LocalZinkColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val expandedVersions = remember { mutableStateOf(emptySet<String>()) }
    val context = LocalContext.current
    var releases by remember { mutableStateOf(emptyList<ReleaseInfo>()) }
    var isLoading by remember { mutableStateOf(true) }
    var refreshToken by remember { mutableStateOf(0) }

    LaunchedEffect(refreshToken) {
        isLoading = true

        val history = ZinkUpdateManager.fetchReleaseHistory(context)

        releases = history.mapIndexed { index, item ->
            val (summary, sections) = parseReleaseSections(item.body)

            ReleaseInfo(
                version = item.tagName,
                date = formatReleaseDate(item.publishedAt),
                isLatest = index == 0,
                summary = summary,
                sections = sections
            )
        }

        isLoading = false
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.background,
        scrimColor = Color.Black.copy(alpha = 0.6f),
        dragHandle = {
            BottomSheetDefaults.DragHandle(color = Muted)
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.85f)
                .padding(horizontal = 20.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    val titleFont = com.gesuling.zink.ui.theme.LocalTitleFont.current.fontFamily
                    Text(
                        text = "RELEASE CHANGELOG",
                        color = Silver,
                        fontFamily = titleFont,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Light,
                        letterSpacing = 3.sp
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "ZINK VERSION HISTORY & UPDATES",
                        color = Muted,
                        fontSize = 10.sp,
                        letterSpacing = 1.5.sp
                    )
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color(0x22FFFFFF))
                        .border(1.dp, Color.White.copy(alpha = 0.15f), CircleShape)
                        .pressScale()
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close",
                        tint = Silver,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(Modifier.height(24.dp))

            when {
                isLoading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            color = Silver,
                            strokeWidth = 2.dp
                        )
                    }
                }

                releases.isEmpty() -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "Release history unavailable",
                            color = Silver,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Check your connection and try again.",
                            color = Muted,
                            fontSize = 12.sp
                        )
                        Spacer(Modifier.height(12.dp))
                        TextButton(onClick = { refreshToken++ }) {
                            Text("RETRY", color = Silver)
                        }
                    }
                }

                else -> {
                    releases.forEach { release ->
                        val isExpanded =
                            expandedVersions.value.contains(release.version)

                        ReleaseCard(
                            release = release,
                            isExpanded = isExpanded,
                            onToggle = {
                                expandedVersions.value =
                                    if (isExpanded) {
                                        expandedVersions.value - release.version
                                    } else {
                                        expandedVersions.value + release.version
                                    }
                            }
                        )
                        Spacer(Modifier.height(14.dp))
                    }
                }
            }

            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
fun ReleaseCard(
    release: ReleaseInfo,
    isExpanded: Boolean,
    onToggle: () -> Unit
) {
    val colors = LocalZinkColors.current
    val dateDisplay = "Released \u00B7 ${release.date}"

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(colors.cardBackground)
            .border(
                width = 1.dp,
                color = if (release.isLatest) Color.White.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.10f),
                shape = RoundedCornerShape(18.dp)
            )
            .pressScale(onClick = onToggle)
            .padding(18.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = release.version,
                    color = Silver,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold
                )

                if (release.isLatest) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.White.copy(alpha = 0.12f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "CURRENT",
                            color = Silver,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp
                        )
                    }
                }
            }

            Text(
                text = dateDisplay,
                color = Muted,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium
            )
        }

        Spacer(Modifier.height(14.dp))

        Text(
            text = release.summary,
            color = Silver.copy(alpha = 0.85f),
            fontSize = 13.sp,
            lineHeight = 18.sp
        )

        AnimatedVisibility(
            visible = isExpanded,
            enter = expandVertically(animationSpec = tween(250)) + fadeIn(animationSpec = tween(250)),
            exit = shrinkVertically(animationSpec = tween(250)) + fadeOut(animationSpec = tween(250))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 14.dp)
            ) {
                HorizontalDivider(
                    color = Color.White.copy(alpha = 0.08f),
                    thickness = 1.dp
                )

                Spacer(Modifier.height(14.dp))

                release.sections.forEach { section ->
                    Text(
                        text = section.title,
                        color = Silver,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(6.dp))
                    section.bullets.forEach { bullet ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 3.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Text(
                                text = "•",
                                color = Muted,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(end = 8.dp)
                            )
                            Text(
                                text = bullet,
                                color = Silver.copy(alpha = 0.80f),
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }
            }
        }
    }
}
