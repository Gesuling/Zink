package com.gesuling.zink.ui.icons

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import java.io.File
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.disk.DiskCache
import coil.request.ImageRequest
import com.gesuling.zink.ui.components.ZinkImageLoader
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.gesuling.zink.R
import com.gesuling.zink.ui.anim.NaturalOrderComparator
import com.gesuling.zink.ui.anim.glowingBorderOnPress
import com.gesuling.zink.ui.anim.pressScale

import com.gesuling.zink.ui.theme.LocalZinkColors
import com.gesuling.zink.ui.components.ZinkPageHeader

private val Silver = Color(0xFFE0E0E0)
private val Muted = Color(0xFF888888)

data class AppIconItem(
    val id: Int,
    val appName: String,
    val packageName: String,
    val activityName: String = "",
    val category: String,
    val imageUrl: String,
    val remoteVersion: String? = null,
    val remoteDocumentId: String? = null
) {
    val identityKey: String
        get() = if (activityName.isNotEmpty()) "$packageName/$activityName" else packageName
}

object IconsStateManager {
    private const val PREFS_NAME = "zink_icons_prefs"
    private const val KEY_SEARCH_QUERY = "search_query"
    private const val KEY_SELECTED_CATEGORY = "selected_category"

    var searchQuery by mutableStateOf("")
    var selectedCategory by mutableStateOf("All")

    fun restore(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        searchQuery = prefs.getString(KEY_SEARCH_QUERY, "") ?: ""
        selectedCategory = prefs.getString(KEY_SELECTED_CATEGORY, "All") ?: "All"
    }

    fun setSearchQuery(context: Context, query: String) {
        searchQuery = query
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SEARCH_QUERY, query)
            .apply()
    }

    fun setSelectedCategory(context: Context, category: String) {
        selectedCategory = category
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SELECTED_CATEGORY, category)
            .apply()
    }

    fun resetForTesting() {
        searchQuery = ""
        selectedCategory = "All"
    }
}

@Composable
fun IconsScreen() {
    val context = LocalContext.current
    val colors = LocalZinkColors.current
    val searchQuery = IconsStateManager.searchQuery
    val selectedCategory = IconsStateManager.selectedCategory
    var selectedIcon by remember { mutableStateOf<AppIconItem?>(null) }
    var allIcons by remember { mutableStateOf(RemoteIconRepository.readAll(context)) }
    val iconImageLoader = remember(context) {
        ZinkImageLoader.get(context)
    }

    LaunchedEffect(context) {
        runCatching { RemoteIconRepository.sync(context) }
            .onSuccess { allIcons = it }
            .onFailure { android.util.Log.w("IconsScreen", "Icon sync failed; showing cached and bundled icons", it) }
    }

    val categories = remember(allIcons) {
        listOf("All") + allIcons.map { it.category }.distinct().sorted()
    }

    val filteredIcons = remember(searchQuery, selectedCategory, allIcons) {
        allIcons.filter { item ->
            (selectedCategory == "All" || item.category == selectedCategory) &&
                    (searchQuery.isBlank() ||
                            item.appName.contains(searchQuery, ignoreCase = true) ||
                            item.packageName.contains(searchQuery, ignoreCase = true) ||
                            item.category.contains(searchQuery, ignoreCase = true))
        }.sortedWith(compareBy(NaturalOrderComparator) { it.appName })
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
                title = "ICON CATALOGUE",
                subtitleContent = {
                    val subtitleText = if (searchQuery.isBlank() && selectedCategory == "All") {
                        "${allIcons.size} SILVER-GLASS ICONS"
                    } else {
                        "${filteredIcons.size} OF ${allIcons.size} SILVER-GLASS ICONS"
                    }
                    AnimatedContent(
                        targetState = subtitleText,
                        transitionSpec = {
                            (slideInVertically { h -> h } + fadeIn()).togetherWith(slideOutVertically { h -> -h } + fadeOut())
                        },
                        label = "icon_count_anim"
                    ) { text ->
                        Text(
                            text = text,
                            color = Muted,
                            fontSize = 10.sp,
                            letterSpacing = 2.sp
                        )
                    }
                }
            )
            Spacer(Modifier.height(4.dp))

            // Search Bar
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { IconsStateManager.setSearchQuery(context, it) },
                placeholder = { Text("Search icons...", color = Muted, fontSize = 14.sp) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.Search,
                        contentDescription = "Search",
                        tint = Silver
                    )
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { IconsStateManager.setSearchQuery(context, "") }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear", tint = Silver)
                        }
                    }
                },
                singleLine = true,
                textStyle = TextStyle(
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    platformStyle = PlatformTextStyle(includeFontPadding = false)
                ),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = colors.cardBackground,
                    unfocusedContainerColor = colors.cardBackground,
                    focusedBorderColor = Color.White.copy(alpha = 0.5f),
                    unfocusedBorderColor = Color.White.copy(alpha = 0.12f),
                    focusedTextColor = Silver,
                    unfocusedTextColor = Silver
                ),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
            )

            Spacer(Modifier.height(14.dp))

            // Category Filter Chips
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(categories) { cat ->
                    CategoryChip(
                        category = cat,
                        isSelected = selectedCategory == cat,
                        onClick = { IconsStateManager.setSelectedCategory(context, cat) }
                    )
                }
            }

            Spacer(Modifier.height(18.dp))

            // Icons Grid
            if (filteredIcons.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No icons found for \"$searchQuery\"",
                        color = Muted,
                        fontSize = 14.sp
                    )
                }
            } else {
                val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    contentPadding = PaddingValues(bottom = navBarBottom + 104.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(
                        items = filteredIcons,
                        key = { it.id },
                        contentType = { "app_icon_card" }
                    ) { iconItem ->
                        IconGridCard(
                            iconItem = iconItem,
                            imageLoader = iconImageLoader,
                            onClick = { selectedIcon = iconItem }
                        )
                    }
                }
            }
        }

        selectedIcon?.let { iconItem ->
            IconDetailDialog(
                iconItem = iconItem,
                imageLoader = iconImageLoader,
                onDismiss = { selectedIcon = null }
            )
        }
    }
}

@Composable
private fun CategoryChip(
    category: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val backgroundColor by animateColorAsState(
        targetValue = if (isSelected) Silver else Color(0x22141417),
        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
        label = "cat_chip_bg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (isSelected) Color.White.copy(alpha = 0.8f) else Color.White.copy(alpha = 0.15f),
        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
        label = "cat_chip_border"
    )
    val textColor by animateColorAsState(
        targetValue = if (isSelected) Color(0xFF141417) else Silver,
        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
        label = "cat_chip_text"
    )

    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(backgroundColor)
            .border(
                width = 1.dp,
                color = borderColor,
                shape = CircleShape
            )
            .pressScale(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Text(
            text = category,
            color = textColor,
            fontSize = 12.sp,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

@Composable
private fun IconArtwork(
    iconItem: AppIconItem,
    imageLoader: ImageLoader,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val imageUrl = iconItem.imageUrl
    val cacheKey = iconItem.id.toString() + "-" + (iconItem.remoteVersion ?: "1")
    val request = remember(imageUrl, cacheKey) {
        ImageRequest.Builder(context)
            .data(imageUrl)
            .memoryCacheKey(cacheKey)
            .diskCacheKey(cacheKey)
            .crossfade(true)
            .build()
    }
    AsyncImage(
        model = request,
        imageLoader = imageLoader,
        contentDescription = iconItem.appName,
        contentScale = ContentScale.Fit,
        modifier = modifier
    )
}
@Composable
fun IconGridCard(
    iconItem: AppIconItem,
    imageLoader: ImageLoader,
    onClick: () -> Unit
) {
    var isVisible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { isVisible = true }

    val cardScale by animateFloatAsState(
        targetValue = if (isVisible) 1.0f else 0.90f,
        animationSpec = tween(durationMillis = 250, easing = FastOutSlowInEasing),
        label = "icon_entry_scale"
    )

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = cardScale
                scaleY = cardScale
            }
            .pressScale(onClick = onClick)
    ) {
        IconArtwork(
            iconItem = iconItem,
            imageLoader = imageLoader,
            modifier = Modifier.size(72.dp).shadow(8.dp, CircleShape)
        )

        Spacer(Modifier.height(6.dp))

        Text(
            text = iconItem.appName,
            color = Silver,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
fun IconDetailDialog(
    iconItem: AppIconItem,
    imageLoader: ImageLoader,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val colors = LocalZinkColors.current

    fun copyPackageName() {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText("Package Name", iconItem.packageName)
        clipboard.setPrimaryClip(clip)
        Toast.makeText(context, "Copied: ${iconItem.packageName}", Toast.LENGTH_SHORT).show()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.75f))
                .clickable { onDismiss() },
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .width(320.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(colors.cardBackground)
                    .border(1.dp, Color.White.copy(alpha = 0.20f), RoundedCornerShape(24.dp))
                    .clickable(enabled = false) {}
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = Silver)
                    }
                }

                IconArtwork(
                    iconItem = iconItem,
                    imageLoader = imageLoader,
                    modifier = Modifier.size(110.dp).shadow(16.dp, CircleShape)
                )

                Spacer(Modifier.height(16.dp))

                Text(
                    text = iconItem.appName,
                    color = Silver,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center
                )

                Spacer(Modifier.height(4.dp))

                Text(
                    text = iconItem.category.uppercase(),
                    color = Muted,
                    fontSize = 10.sp,
                    letterSpacing = 2.sp
                )

                Spacer(Modifier.height(12.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.cardBackground)
                        .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = iconItem.packageName,
                        color = Muted,
                        fontSize = 11.sp,
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Spacer(Modifier.height(20.dp))

                Button(
                    onClick = { copyPackageName() },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xDD222226),
                        contentColor = Silver
                    ),
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .pressScale()
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Copy Package Name", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

@Preview
@Composable
fun IconsScreenPreview() {
    IconsScreen()
}
