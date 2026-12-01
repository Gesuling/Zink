package com.gesuling.zink.ui.requests

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import coil.compose.AsyncImage
import com.gesuling.zink.ui.anim.NaturalOrderComparator
import com.gesuling.zink.ui.anim.glowingBorderOnPress
import com.gesuling.zink.ui.anim.pressScale
import com.gesuling.zink.ui.icons.AppIconItem
import com.gesuling.zink.ui.icons.RemoteIconRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

import com.gesuling.zink.ui.theme.LocalZinkColors
import com.gesuling.zink.ui.theme.LocalTitleFont
import com.gesuling.zink.ui.components.ZinkPageHeader
import java.util.ArrayList
import java.util.HashSet

private val Silver = Color(0xFFE0E0E0)
private val Muted = Color(0xFF888888)

data class UnthemedAppItem(
    val appName: String,
    val packageName: String,
    val componentName: String,
    val icon: Drawable? = null
)

data class RequestsStateSnapshot(
    val selectedMode: Int = 0,
    val searchQuery: String = "",
    val selectedPackageNames: Set<String> = emptySet(),
    val selectedThemedAppIds: Set<Int> = emptySet(),
    val manualAppName: String = "",
    val manualPackageName: String = "",
    val manualNote: String = ""
)

internal fun encodeIntSetToStringSet(set: Set<Int>): Set<String> =
    set.mapTo(mutableSetOf()) { it.toString() }

internal fun decodeStringSetToIntSet(set: Set<String>?): Set<Int> =
    set?.mapNotNullTo(mutableSetOf()) { it.toIntOrNull() } ?: emptySet()

internal fun restoreRequestsStateSnapshot(
    savedMode: Int?,
    savedQuery: String?,
    savedPackages: Set<String>?,
    savedThemedIds: Set<String>?,
    savedManualName: String?,
    savedManualPkg: String?,
    savedManualNote: String?
): RequestsStateSnapshot = RequestsStateSnapshot(
    selectedMode = (savedMode ?: 0).coerceIn(0, 2),
    searchQuery = savedQuery ?: "",
    selectedPackageNames = savedPackages ?: emptySet(),
    selectedThemedAppIds = decodeStringSetToIntSet(savedThemedIds),
    manualAppName = savedManualName ?: "",
    manualPackageName = savedManualPkg ?: "",
    manualNote = savedManualNote ?: ""
)

object RequestsSelectionManager {
    var selectedMode by mutableIntStateOf(0)
    var searchQuery by mutableStateOf("")
    val selectedPackageNames = mutableStateSetOf<String>()
    val selectedThemedAppIds = mutableStateSetOf<Int>()
    var manualAppName by mutableStateOf("")
    var manualPackageName by mutableStateOf("")
    var manualNote by mutableStateOf("")

    fun restore(context: Context) {}

    fun setMode(context: Context, mode: Int) {
        selectedMode = mode.coerceIn(0, 2)
    }

    fun setSearchQuery(context: Context, query: String) {
        searchQuery = query
    }

    fun togglePackageSelection(context: Context, packageName: String) {
        if (selectedPackageNames.contains(packageName)) {
            selectedPackageNames.remove(packageName)
        } else {
            selectedPackageNames.add(packageName)
        }
    }

    fun selectAllPackages(context: Context, packageNames: List<String>) {
        selectedPackageNames.clear()
        selectedPackageNames.addAll(packageNames)
    }

    fun deselectAllPackages(context: Context) {
        selectedPackageNames.clear()
    }

    fun toggleThemedAppSelection(context: Context, appId: Int) {
        if (selectedThemedAppIds.contains(appId)) {
            selectedThemedAppIds.remove(appId)
        } else {
            selectedThemedAppIds.add(appId)
        }
    }

    fun selectAllThemedApps(context: Context, appIds: List<Int>) {
        selectedThemedAppIds.clear()
        selectedThemedAppIds.addAll(appIds)
    }

    fun deselectAllThemedApps(context: Context) {
        selectedThemedAppIds.clear()
    }

    fun setManualAppName(context: Context, name: String) {
        manualAppName = name
    }

    fun setManualPackageName(context: Context, pkg: String) {
        manualPackageName = pkg
    }

    fun setManualNote(context: Context, note: String) {
        manualNote = note
    }

    fun snapshot(): RequestsStateSnapshot = RequestsStateSnapshot(
        selectedMode = selectedMode,
        searchQuery = searchQuery,
        selectedPackageNames = selectedPackageNames.toSet(),
        selectedThemedAppIds = selectedThemedAppIds.toSet(),
        manualAppName = manualAppName,
        manualPackageName = manualPackageName,
        manualNote = manualNote
    )

    fun resetForTesting() {
        selectedMode = 0
        searchQuery = ""
        selectedPackageNames.clear()
        selectedThemedAppIds.clear()
        manualAppName = ""
        manualPackageName = ""
        manualNote = ""
    }

    fun resetSessionState() {
        resetForTesting()
    }
}

fun serializeRequest(
    selectedMode: Int,
    installedUnthemedApps: List<UnthemedAppItem>,
    selectedPackageNames: Set<String>,
    themedAppList: List<AppIconItem>,
    selectedThemedAppIds: Set<Int>,
    manualAppName: String,
    manualPackageName: String,
    manualNote: String
): SerializedRequest {
    return when (selectedMode) {
        0 -> {
            val selectedApps = installedUnthemedApps.filter { it.packageName in selectedPackageNames }
            val count = selectedApps.size
            val subject = "Zink Icon Request ($count apps)"
            val body = java.lang.StringBuilder().apply {
                append("Requested Unthemed Apps ($count)\n\n")
                if (selectedApps.isEmpty()) {
                    append("No unthemed apps selected.\n")
                } else {
                    for (i in 0 until selectedApps.size) {
                        val app = selectedApps[i]
                        append("${i + 1}. ${app.appName} (${app.packageName})\n")
                        append("   Component: ComponentInfo{${app.componentName}}\n")
                    }
                }
                append("\nSent from Zink Icon Pack App\n")
            }.toString()
            SerializedRequest(subject, body, count)
        }
        1 -> {
            val selectedApps = themedAppList.filter { it.id in selectedThemedAppIds }
            val count = selectedApps.size
            val subject = "Zink Icon Request ($count apps)"
            val body = java.lang.StringBuilder().apply {
                append("Requested Themed Catalogue Apps ($count)\n\n")
                if (selectedApps.isEmpty()) {
                    append("No catalogue apps selected.\n")
                } else {
                    for (i in 0 until selectedApps.size) {
                        val app = selectedApps[i]
                        append("${i + 1}. ${app.appName} (${app.packageName})\n")
                        if (app.category.length > 0) {
                            append("   Category: ${app.category}\n")
                        }
                    }
                }
                append("\nSent from Zink Icon Pack App\n")
            }.toString()
            SerializedRequest(subject, body, count)
        }
        else -> {
            val count = if (manualAppName.length > 0 || manualPackageName.length > 0) 1 else 0
            val subject = "Zink Manual Icon Request"
            val body = java.lang.StringBuilder().apply {
                append("Manual Icon Request\n\n")
                append("App Name: ${if (manualAppName.length == 0) "N/A" else manualAppName}\n")
                append("Package / Link: ${if (manualPackageName.length == 0) "N/A" else manualPackageName}\n")
                if (manualNote.length > 0) {
                    append("Designer Note: $manualNote\n")
                }
                append("\nSent from Zink Icon Pack App\n")
            }.toString()
            SerializedRequest(subject, body, count)
        }
    }
}

data class SerializedRequest(
    val subject: String,
    val body: String,
    val count: Int
)

@Composable
fun RequestsScreen() {
    val context = LocalContext.current
    val colors = LocalZinkColors.current

    val selectedMode = RequestsSelectionManager.selectedMode
    val searchQuery = RequestsSelectionManager.searchQuery
    val selectedPackageNames = RequestsSelectionManager.selectedPackageNames
    val selectedThemedAppIds = RequestsSelectionManager.selectedThemedAppIds
    val manualAppName = RequestsSelectionManager.manualAppName
    val manualPackageName = RequestsSelectionManager.manualPackageName
    val manualNote = RequestsSelectionManager.manualNote

    var isLoadingApps by remember { mutableStateOf(true) }

    var themedAppList by remember {
        mutableStateOf(
            RemoteIconRepository.readAll(context)
                .sortedWith(compareBy(NaturalOrderComparator) { it.appName })
        )
    }

    var installedUnthemedApps by remember { mutableStateOf<List<UnthemedAppItem>>(emptyList()) }

    LaunchedEffect(context) {
        val syncedThemedApps = runCatching {
            RemoteIconRepository.sync(context)
        }.getOrElse {
            RemoteIconRepository.readAll(context)
        }

        themedAppList = syncedThemedApps.sortedWith(
            compareBy(NaturalOrderComparator) { it.appName }
        )

        val mappedPackages = themedAppList.map { it.packageName }.toSet()

        withContext(Dispatchers.IO) {
            val installed = try {
                val pm = context.packageManager
                val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
                    addCategory(Intent.CATEGORY_LAUNCHER)
                }
                val resolvedInfo = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                    pm.queryIntentActivities(mainIntent, PackageManager.ResolveInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.queryIntentActivities(mainIntent, 0)
                }

                val list = ArrayList<UnthemedAppItem>()
                val seenPkg = HashSet<String>()
                for (i in 0 until resolvedInfo.size) {
                    val resolve = resolvedInfo[i]
                    val pkg = resolve.activityInfo.packageName
                    if (pkg != context.packageName && pkg !in mappedPackages && seenPkg.add(pkg)) {
                        val label = resolve.loadLabel(pm).toString()
                        val compName = "${resolve.activityInfo.packageName}/${resolve.activityInfo.name}"
                        val iconDrawable = resolve.loadIcon(pm)
                        list.add(UnthemedAppItem(label, pkg, compName, iconDrawable))
                    }
                }
                list.sortedWith(compareBy(NaturalOrderComparator) { it.appName })
            } catch (_: Exception) {
                emptyList()
            }

            withContext(Dispatchers.Main) {
                installedUnthemedApps = installed
                isLoadingApps = false
            }
        }
    }

    val filteredApps = remember(searchQuery, installedUnthemedApps) {
        installedUnthemedApps.filter { item ->
            searchQuery.isBlank() ||
                    item.appName.contains(searchQuery, ignoreCase = true) ||
                    item.packageName.contains(searchQuery, ignoreCase = true)
        }.sortedWith(compareBy(NaturalOrderComparator) { it.appName })
    }

    val filteredThemedApps = remember(searchQuery, themedAppList) {
        themedAppList.filter { item ->
            searchQuery.isBlank() ||
                    item.appName.contains(searchQuery, ignoreCase = true) ||
                    item.packageName.contains(searchQuery, ignoreCase = true)
        }.sortedWith(compareBy(NaturalOrderComparator) { it.appName })
    }

    fun submitRequest() {
        val serialized = serializeRequest(
            selectedMode = selectedMode,
            installedUnthemedApps = installedUnthemedApps,
            selectedPackageNames = selectedPackageNames,
            themedAppList = themedAppList,
            selectedThemedAppIds = selectedThemedAppIds,
            manualAppName = manualAppName,
            manualPackageName = manualPackageName,
            manualNote = manualNote
        )
        val requestBody = serialized.body
        val requestSubject = serialized.subject
        val recipientEmail = "r7735hsrtx4060@proton.me"
        val intent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("mailto:$recipientEmail")
            putExtra(Intent.EXTRA_EMAIL, arrayOf(recipientEmail))
            putExtra(Intent.EXTRA_SUBJECT, requestSubject)
            putExtra(Intent.EXTRA_TEXT, requestBody)
        }

        try {
            context.startActivity(Intent.createChooser(intent, "Send Icon Request via Email"))
        } catch (_: Exception) {
            try {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText(requestSubject, "$requestSubject\n\n$requestBody"))
                Toast.makeText(context, "No email client found. Request copied to clipboard.", Toast.LENGTH_LONG).show()
            } catch (_: Exception) {
                Toast.makeText(context, "Unable to open email or copy the request.", Toast.LENGTH_LONG).show()
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
        ) {
            ZinkPageHeader(
                title = "REQUESTS",
                subtitle = "SUBMIT UNTHEMED APPS ANYTIME"
            )
            Spacer(Modifier.height(4.dp))

            // Dynamic Summary Cards according to active segment
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val leftTitle = when (selectedMode) {
                    0 -> "MISSING"
                    1 -> "THEMED"
                    else -> "MANUAL"
                }
                val leftCount = when (selectedMode) {
                    0 -> "${installedUnthemedApps.size}"
                    1 -> "${themedAppList.size}"
                    else -> "1"
                }
                val rightCount = when (selectedMode) {
                    0 -> "${selectedPackageNames.size}"
                    1 -> "${selectedThemedAppIds.size}"
                    else -> "1"
                }

                SummaryCardBox(
                    title = leftTitle,
                    count = leftCount,
                    modifier = Modifier.weight(1f)
                )
                SummaryCardBox(
                    title = "SELECTED",
                    count = rightCount,
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(Modifier.height(20.dp))

            // Segmented Switch: 3 Equally Sized Options (Unthemed Apps | Themed Apps | Manual Entry)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .clip(RoundedCornerShape(23.dp))
                    .background(colors.cardBackground)
                    .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(23.dp))
                    .padding(3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf(
                    0 to "Unthemed Apps",
                    1 to "Themed Apps",
                    2 to "Manual Entry"
                ).forEach { (modeIndex, labelText) ->
                    val isSelected = selectedMode == modeIndex
                    val bgColor by animateColorAsState(
                        targetValue = if (isSelected) Color(0xFF282830) else Color.Transparent,
                        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
                        label = "mode_pill_bg"
                    )
                    val borderColor by animateColorAsState(
                        targetValue = if (isSelected) Color.White.copy(alpha = 0.35f) else Color.Transparent,
                        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
                        label = "mode_pill_border"
                    )
                    val textColor by animateColorAsState(
                        targetValue = if (isSelected) Color.White else Silver,
                        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
                        label = "mode_pill_text"
                    )

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(20.dp))
                            .background(bgColor)
                            .border(
                                width = 1.dp,
                                color = borderColor,
                                shape = RoundedCornerShape(20.dp)
                            )
                            .pressScale { RequestsSelectionManager.setMode(context, modeIndex) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = labelText,
                            color = textColor,
                            fontSize = 11.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            AnimatedContent(
                targetState = selectedMode,
                transitionSpec = {
                    (fadeIn(tween(220)) + slideInVertically(tween(220)) { height -> height / 10 })
                        .togetherWith(fadeOut(tween(180)) + slideOutVertically(tween(180)) { height -> -height / 10 })
                },
                label = "mode_view_transition"
            ) { activeMode ->
                when (activeMode) {
                    0 -> {
                        // Unthemed Apps View
                        Column(modifier = Modifier.fillMaxSize()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedTextField(
                                    value = searchQuery,
                                    onValueChange = { RequestsSelectionManager.setSearchQuery(context, it) },
                                    placeholder = { Text("Search installed apps...", color = Muted, fontSize = 13.sp) },
                                    leadingIcon = {
                                        Icon(Icons.Outlined.Search, contentDescription = null, tint = Silver)
                                    },
                                    singleLine = true,
                                    textStyle = TextStyle(
                                        fontSize = 13.sp,
                                        lineHeight = 18.sp,
                                        platformStyle = PlatformTextStyle(includeFontPadding = false)
                                    ),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedContainerColor = colors.cardBackground,
                                        unfocusedContainerColor = colors.cardBackground,
                                        focusedBorderColor = Color.White.copy(alpha = 0.4f),
                                        unfocusedBorderColor = Color.White.copy(alpha = 0.12f),
                                        focusedTextColor = Silver,
                                        unfocusedTextColor = Silver
                                    ),
                                    shape = RoundedCornerShape(18.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(52.dp)
                                )

                                val isAllSelected = selectedPackageNames.size == installedUnthemedApps.size
                                Box(
                                    modifier = Modifier
                                        .height(50.dp)
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(colors.cardBackground)
                                        .border(1.dp, Color.White.copy(alpha = 0.15f), RoundedCornerShape(18.dp))
                                        .pressScale {
                                            if (isAllSelected) {
                                                RequestsSelectionManager.deselectAllPackages(context)
                                            } else {
                                                RequestsSelectionManager.selectAllPackages(context, installedUnthemedApps.map { it.packageName })
                                            }
                                        }
                                        .padding(horizontal = 16.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (isAllSelected) "Clear" else "Select All",
                                        color = Silver,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }

                            Spacer(Modifier.height(14.dp))

                            if (isLoadingApps) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight(1f),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(color = Silver, strokeWidth = 2.dp)
                                }
                            } else if (filteredApps.size == 0) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight(1f),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "No un-themed apps found on device.",
                                        color = Muted,
                                        fontSize = 14.sp,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            } else {
                                val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                                LazyColumn(
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                    contentPadding = PaddingValues(bottom = navBarBottom + 160.dp),
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    items(
                                        items = filteredApps,
                                        key = { it.packageName },
                                        contentType = { "unthemed_app_card" }
                                    ) { app: UnthemedAppItem ->
                                        val isChecked = selectedPackageNames.contains(app.packageName)
                                        UnthemedAppCard(
                                            app = app,
                                            isChecked = isChecked,
                                            onToggle = {
                                                RequestsSelectionManager.togglePackageSelection(context, app.packageName)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                    1 -> {
                        // Themed Apps View
                        Column(modifier = Modifier.fillMaxSize()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedTextField(
                                    value = searchQuery,
                                    onValueChange = { RequestsSelectionManager.setSearchQuery(context, it) },
                                    placeholder = { Text("Search themed apps...", color = Muted, fontSize = 13.sp) },
                                    leadingIcon = {
                                        Icon(Icons.Outlined.Search, contentDescription = null, tint = Silver)
                                    },
                                    singleLine = true,
                                    textStyle = TextStyle(
                                        fontSize = 13.sp,
                                        lineHeight = 18.sp,
                                        platformStyle = PlatformTextStyle(includeFontPadding = false)
                                    ),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedContainerColor = colors.cardBackground,
                                        unfocusedContainerColor = colors.cardBackground,
                                        focusedBorderColor = Color.White.copy(alpha = 0.4f),
                                        unfocusedBorderColor = Color.White.copy(alpha = 0.12f),
                                        focusedTextColor = Silver,
                                        unfocusedTextColor = Silver
                                    ),
                                    shape = RoundedCornerShape(18.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(52.dp)
                                )

                                val isAllSelected = selectedThemedAppIds.size == themedAppList.size
                                Box(
                                    modifier = Modifier
                                        .height(50.dp)
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(colors.cardBackground)
                                        .border(1.dp, Color.White.copy(alpha = 0.15f), RoundedCornerShape(18.dp))
                                        .pressScale {
                                            if (isAllSelected) {
                                                RequestsSelectionManager.deselectAllThemedApps(context)
                                            } else {
                                                RequestsSelectionManager.selectAllThemedApps(context, themedAppList.map { it.id })
                                            }
                                        }
                                        .padding(horizontal = 16.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (isAllSelected) "Clear" else "Select All",
                                        color = Silver,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }

                            Spacer(Modifier.height(14.dp))

                            val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                            LazyColumn(
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                contentPadding = PaddingValues(bottom = navBarBottom + 160.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(
                                    items = filteredThemedApps,
                                    key = { it.id },
                                    contentType = { "themed_app_card" }
                                ) { item: AppIconItem ->
                                    val isSelected = selectedThemedAppIds.contains(item.id)
                                    ThemedAppCard(
                                        item = item,
                                        isSelected = isSelected,
                                        onToggle = {
                                            RequestsSelectionManager.toggleThemedAppSelection(context, item.id)
                                        }
                                    )
                                }
                            }
                        }
                    }
                    else -> {
                        // Manual Entry View
                        val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(bottom = navBarBottom + 104.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(colors.cardBackground)
                                    .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(20.dp))
                                    .padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Text(
                                    text = "Manual App Request",
                                    color = Silver,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold
                                )

                                OutlinedTextField(
                                    value = manualAppName,
                                    onValueChange = { RequestsSelectionManager.setManualAppName(context, it) },
                                    label = { Text("App Name", color = Muted) },
                                    placeholder = { Text("e.g. Spotify", color = Muted) },
                                    singleLine = true,
                                    textStyle = TextStyle(
                                        fontSize = 14.sp,
                                        lineHeight = 20.sp,
                                        platformStyle = PlatformTextStyle(includeFontPadding = false)
                                    ),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedTextColor = Silver,
                                        unfocusedTextColor = Silver,
                                        focusedBorderColor = Color.White.copy(alpha = 0.4f),
                                        unfocusedBorderColor = Color.White.copy(alpha = 0.15f)
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                )

                                OutlinedTextField(
                                    value = manualPackageName,
                                    onValueChange = { RequestsSelectionManager.setManualPackageName(context, it) },
                                    label = { Text("Package Name or Play Store Link", color = Muted) },
                                    placeholder = { Text("e.g. com.spotify.music", color = Muted) },
                                    singleLine = true,
                                    textStyle = TextStyle(
                                        fontSize = 14.sp,
                                        lineHeight = 20.sp,
                                        platformStyle = PlatformTextStyle(includeFontPadding = false)
                                    ),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedTextColor = Silver,
                                        unfocusedTextColor = Silver,
                                        focusedBorderColor = Color.White.copy(alpha = 0.4f),
                                        unfocusedBorderColor = Color.White.copy(alpha = 0.15f)
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                )

                                OutlinedTextField(
                                    value = manualNote,
                                    onValueChange = { RequestsSelectionManager.setManualNote(context, it) },
                                    label = { Text("Designer Note (Optional)", color = Muted) },
                                    placeholder = { Text("e.g. Minimal silver glass logo style", color = Muted) },
                                    maxLines = 3,
                                    textStyle = TextStyle(
                                        fontSize = 14.sp,
                                        lineHeight = 20.sp,
                                        platformStyle = PlatformTextStyle(includeFontPadding = false)
                                    ),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedTextColor = Silver,
                                        unfocusedTextColor = Silver,
                                        focusedBorderColor = Color.White.copy(alpha = 0.4f),
                                        unfocusedBorderColor = Color.White.copy(alpha = 0.15f)
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                )

                                Button(
                                    onClick = { submitRequest() },
                                    enabled = manualAppName.isNotBlank() || manualPackageName.isNotBlank(),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xDD222226),
                                        contentColor = Silver
                                    ),
                                    shape = RoundedCornerShape(20.dp),
                                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .pressScale()
                                ) {
                                    Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Submit Manual Request", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Floating submit bar for selected catalog apps with entrance/exit animation
        val selectedRequestCount = when (selectedMode) {
            0 -> selectedPackageNames.size
            1 -> selectedThemedAppIds.size
            else -> 0
        }

        AnimatedVisibility(
            visible = selectedMode in 0..1 && selectedRequestCount > 0,
            enter = fadeIn(tween(220)) + slideInVertically(tween(220)) { it / 2 } + scaleIn(tween(220), initialScale = 0.92f),
            exit = fadeOut(tween(180)) + slideOutVertically(tween(180)) { it / 2 } + scaleOut(tween(200), targetScale = 0.92f),
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 82.dp, start = 20.dp, end = 20.dp)
        ) {
            Button(
                onClick = { submitRequest() },
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xEE222226),
                    contentColor = Silver
                ),
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.35f)),
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .pressScale()
            ) {
                Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "Submit Request ($selectedRequestCount Apps)",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
fun SummaryCardBox(
    title: String,
    count: String,
    modifier: Modifier = Modifier
) {
    val colors = LocalZinkColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(colors.cardBackground)
            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(18.dp))
            .padding(vertical = 12.dp, horizontal = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        val titleFont = LocalTitleFont.current.fontFamily
        Text(
            text = title,
            color = Muted,
            fontFamily = titleFont,
            fontSize = 11.sp,
            letterSpacing = 2.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = count,
            color = Silver,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
fun UnthemedAppCard(
    app: UnthemedAppItem,
    isChecked: Boolean,
    onToggle: () -> Unit
) {
    val colors = LocalZinkColors.current

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(colors.cardBackground)
            .glowingBorderOnPress(RoundedCornerShape(18.dp))
            .pressScale(onClick = onToggle)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (app.icon != null) {
            Image(
                bitmap = app.icon.toBitmap().asImageBitmap(),
                contentDescription = app.appName,
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
            )
        } else {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(Color(0x22FFFFFF)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = app.appName.take(1).uppercase(),
                    color = Silver,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Spacer(Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = app.appName,
                color = Silver,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = app.packageName,
                color = Muted,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(Modifier.width(10.dp))

        val checkBgColor by animateColorAsState(
            targetValue = if (isChecked) Silver else Color.Transparent,
            animationSpec = tween(durationMillis = 180),
            label = "check_bg_color"
        )
        val checkBorderColor by animateColorAsState(
            targetValue = if (isChecked) Silver else Color.White.copy(alpha = 0.25f),
            animationSpec = tween(durationMillis = 180),
            label = "check_border_color"
        )

        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(checkBgColor)
                .border(1.5.dp, checkBorderColor, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (isChecked) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = "Selected",
                    tint = Color(0xFF141417),
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }
}

@Composable
fun ThemedAppCard(
    item: AppIconItem,
    isSelected: Boolean,
    onToggle: () -> Unit
) {
    val colors = LocalZinkColors.current

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(colors.cardBackground)
            .glowingBorderOnPress(RoundedCornerShape(18.dp))
            .pressScale(onClick = onToggle)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val imageModifier = Modifier
            .size(46.dp)
            .shadow(6.dp, CircleShape)

        AsyncImage(
            model = item.imageUrl,
            contentDescription = item.appName,
            contentScale = ContentScale.Fit,
            modifier = imageModifier
        )

        Spacer(Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.appName,
                color = Silver,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = item.packageName,
                color = Muted,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(Modifier.width(10.dp))

        val checkBgColor by animateColorAsState(
            targetValue = if (isSelected) Silver else Color.Transparent,
            animationSpec = tween(durationMillis = 180),
            label = "themed_check_bg"
        )
        val checkBorderColor by animateColorAsState(
            targetValue = if (isSelected) Silver else Color.White.copy(alpha = 0.25f),
            animationSpec = tween(durationMillis = 180),
            label = "themed_check_border"
        )

        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(checkBgColor)
                .border(1.5.dp, checkBorderColor, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (isSelected) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = "Selected",
                    tint = Color(0xFF141417),
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }
}
