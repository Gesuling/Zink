package com.gesuling.zink

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.gesuling.zink.update.UpdateUiEvent
import com.gesuling.zink.update.ZinkUpdateManager
import com.gesuling.zink.update.ZinkUpdateViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import kotlinx.coroutines.launch
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import com.gesuling.zink.ui.anim.glowingBorderOnPress
import com.gesuling.zink.ui.anim.pressScale
import com.gesuling.zink.ui.icons.IconsScreen
import com.gesuling.zink.ui.icons.RemoteIconRepository
import com.gesuling.zink.ui.requests.RequestsScreen
import com.gesuling.zink.ui.requests.RequestsSelectionManager
import com.gesuling.zink.ui.settings.SettingsScreen
import com.gesuling.zink.ui.theme.*
import com.gesuling.zink.ui.apply.ApplyScreen
import com.gesuling.zink.ui.apply.ApplyStateManager
import com.gesuling.zink.ui.icons.IconsStateManager
import com.gesuling.zink.ui.wallpapers.FavouritesManager
import com.gesuling.zink.ui.wallpapers.WallpapersScreen
import com.gesuling.zink.ui.wallpapers.WallpapersStateManager
import com.gesuling.zink.ui.wallpapers.sampleWallpapers

private val Silver = Color(0xFFE0E0E0)
private val Muted = Color(0xFF888888)

class MainActivity : ComponentActivity() {
    private val updateViewModel: ZinkUpdateViewModel by viewModels()

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationIntent(intent)
    }

    fun handleNotificationIntent(intent: Intent?) {
        val action = intent?.action ?: return
        if (action == ZinkUpdateManager.ACTION_LATER || action == ZinkUpdateManager.ACTION_UPDATE) {
            val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.cancel(ZinkUpdateManager.NOTIFICATION_ID)

            val version = intent.getStringExtra("version") ?: ""

            if (action == ZinkUpdateManager.ACTION_LATER) {
                if (!version.isNullOrBlank()) {
                    ZinkUpdateManager.suppressVersion(this, version)
                }
            } else if (action == ZinkUpdateManager.ACTION_UPDATE) {
                val urlString = intent.getStringExtra("apk_url") ?: ""
                updateViewModel.startUpdateDownload(applicationContext, urlString, version)
            }

            intent.action = null
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                updateViewModel.updateEvent.collect { event ->
                    when (event) {
                        is UpdateUiEvent.ReadyToInstall -> {
                            ZinkUpdateManager.installApk(this@MainActivity, event.file) { error ->
                                Toast.makeText(this@MainActivity, "Install error: $error", Toast.LENGTH_LONG).show()
                            }
                            updateViewModel.clearEvent()
                        }
                        is UpdateUiEvent.Error -> {
                            Toast.makeText(this@MainActivity, "Update failed: ${event.message}", Toast.LENGTH_LONG).show()
                            updateViewModel.clearEvent()
                        }
                        null -> {}
                    }
                }
            }
        }

        handleNotificationIntent(intent)

        FavouritesManager.restore(this)
        RequestsSelectionManager.restore(this)
        ApplyStateManager.restore(this)
        IconsStateManager.restore(this)
        WallpapersStateManager.restore(this)

        ZinkUpdateManager.createNotificationChannel(this)
        ZinkUpdateManager.schedulePeriodicCheck(this)
        lifecycleScope.launch(Dispatchers.IO) {
            val release = ZinkUpdateManager.fetchLatestRelease()
            if (release != null && !release.draft && !release.prerelease) {
                if (ZinkUpdateManager.isNewVersionAvailable(applicationContext, release.tagName)) {
                    if (!ZinkUpdateManager.isSuppressed(applicationContext, release.tagName)) {
                        withContext(Dispatchers.Main) {
                            ZinkUpdateManager.showUpdateNotification(applicationContext, release)
                        }
                    }
                }
            }
        }

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }

        setContent {
            val context = LocalContext.current
            var isPureAmoled by remember {
                mutableStateOf(ZinkPreferences.getPureAmoled(context))
            }
            var titleFontOption by remember {
                mutableStateOf(ZinkPreferences.getTitleFont(context))
            }
            val zinkColors = if (isPureAmoled) AmoledBlackColors else GraphiteDarkColors

            CompositionLocalProvider(
                LocalZinkColors provides zinkColors,
                LocalPureAmoled provides isPureAmoled,
                LocalTitleFont provides titleFontOption
            ) {
                ZinkTheme {
                    ZinkHomeScreen(
                        isPureAmoled = isPureAmoled,
                        onPureAmoledChange = { newVal ->
                            isPureAmoled = newVal
                            ZinkPreferences.setPureAmoled(context, newVal)
                        },
                        titleFontOption = titleFontOption,
                        onTitleFontChange = { newFont ->
                            titleFontOption = newFont
                            ZinkPreferences.setTitleFont(context, newFont)
                        }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun ZinkHomeScreen(
    isPureAmoled: Boolean,
    onPureAmoledChange: (Boolean) -> Unit,
    titleFontOption: TitleFontOption,
    onTitleFontChange: (TitleFontOption) -> Unit
) {
    val context = LocalContext.current
    var allIconCount by remember {
        mutableIntStateOf(RemoteIconRepository.readAll(context).size)
    }

    LaunchedEffect(context) {
        runCatching { RemoteIconRepository.sync(context) }
            .onSuccess { allIconCount = it.size }
            .onFailure {
                android.util.Log.w("ZinkHomeScreen", "Icon catalogue sync failed; using cached count", it)
            }
    }
    val activity = context as? android.app.Activity
    val initialTab = activity?.intent?.getIntExtra("target_tab", 0)?.coerceIn(0, 4) ?: 0
    var selectedTab by remember { mutableIntStateOf(initialTab) }
    var isSettingsOpen by remember { mutableStateOf(false) }
    var isWallpaperPreviewOpen by remember { mutableStateOf(false) }
    var headerArtwork by remember { mutableStateOf(ZinkPreferences.getHeaderArtwork(context)) }
    var launcherRefreshVersion by remember { mutableIntStateOf(0) }

    LaunchedEffect(selectedTab) {
        if (selectedTab != 2) {
            isWallpaperPreviewOpen = false
        }
    }

    val lifecycleOwner = context as? LifecycleOwner
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                launcherRefreshVersion++
                activity?.intent?.getIntExtra("target_tab", -1)?.let { tab ->
                    if (tab in 0..4) {
                        selectedTab = tab
                        activity.intent.removeExtra("target_tab")
                    }
                }
            }
        }
        lifecycleOwner?.lifecycle?.addObserver(observer)
        onDispose { lifecycleOwner?.lifecycle?.removeObserver(observer) }
    }

    BackHandler(enabled = isSettingsOpen || selectedTab != 0) {
        if (isSettingsOpen) {
            isSettingsOpen = false
        } else if (selectedTab != 0) {
            selectedTab = 0
        }
    }

    val colors = LocalZinkColors.current

    val tabs = listOf("Home", "Icons", "Wallpapers", "Apply", "Requests")
    val tabIcons = listOf(
        Icons.Outlined.Home,
        Icons.Outlined.Apps,
        Icons.Outlined.Image,
        Icons.Outlined.Layers,
        Icons.AutoMirrored.Outlined.Send
    )
    val density = LocalDensity.current
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    SharedTransitionLayout {
        val sharedTransitionScope = this
        Box(modifier = Modifier.fillMaxSize().background(colors.background)) {
            AnimatedVisibility(
                visible = !isSettingsOpen,
                enter = fadeIn(animationSpec = tween(300)),
                exit = fadeOut(animationSpec = tween(200))
            ) {
                val animatedVisibilityScope = this
                Scaffold(
                    containerColor = colors.background,
                    contentWindowInsets = WindowInsets(0)
                ) { padding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(colors.background)
                            .padding(padding)
                    ) {
                        AnimatedContent(
                            targetState = selectedTab,
                            transitionSpec = {
                                val direction = if (targetState > initialState) 1 else -1
                                val offsetPx = with(density) { 12.dp.roundToPx() }
                                (slideInVertically(
                                    animationSpec = tween(300, easing = FastOutSlowInEasing),
                                    initialOffsetY = { offsetPx * direction }
                                ) + fadeIn(animationSpec = tween(300, easing = FastOutSlowInEasing)))
                                .togetherWith(
                                    slideOutVertically(
                                        animationSpec = tween(250, easing = FastOutSlowInEasing),
                                        targetOffsetY = { -offsetPx * direction }
                                    ) + fadeOut(animationSpec = tween(200))
                                )
                            },
                            label = "screen_transition"
                        ) { tab ->
                            when (tab) {
                                1 -> {
                                    IconsScreen()
                                }
                                2 -> {
                                    WallpapersScreen(
                                        onPreviewStateChange = { isPreviewOpen ->
                                            isWallpaperPreviewOpen = isPreviewOpen
                                        }
                                    )
                                }
                                3 -> {
                                    ApplyScreen(launcherRefreshVersion)
                                }
                                4 -> {
                                    RequestsScreen()
                                }
                                0 -> {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .verticalScroll(rememberScrollState())
                                            .padding(bottom = navBarBottom + 104.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(230.dp)
                                        ) {
                                            val headerDrawable = when (headerArtwork) {
                                                "Obsidian" -> R.drawable.obsidian_header
                                                "Nocturne" -> R.drawable.nocturne_header
                                                else -> R.drawable.zink_header
                                            }
                                            val headerAlignment = when (headerArtwork) {
                                                "Obsidian" -> Alignment.Center
                                                "Nocturne" -> Alignment.Center
                                                else -> Alignment.Center
                                            }
                                            Image(
                                                painter = painterResource(headerDrawable),
                                                contentDescription = "Zink header artwork",
                                                modifier = Modifier.fillMaxSize(),
                                                contentScale = ContentScale.Crop,
                                                alignment = headerAlignment
                                            )
                                        }

                                        Spacer(Modifier.height(24.dp))

                                        val titleFont = LocalTitleFont.current.fontFamily
                                        Text(
                                            text = "Z I N K",
                                            color = Silver,
                                            fontFamily = titleFont,
                                            fontSize = 30.sp,
                                            fontWeight = FontWeight.Light,
                                            modifier = Modifier.align(Alignment.CenterHorizontally)
                                        )

                                        Spacer(Modifier.height(8.dp))

                                        Text(
                                            text = "DARKNESS, REFINED.",
                                            color = Muted,
                                            fontFamily = com.gesuling.zink.ui.theme.GeistFontFamily,
                                            fontSize = 10.sp,
                                            letterSpacing = 3.sp,
                                            modifier = Modifier.align(Alignment.CenterHorizontally)
                                        )

                                        Spacer(Modifier.height(32.dp))

                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 20.dp),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            SummaryCard(
                                                "ICONS",
                                                "${allIconCount}",
                                                Modifier
                                                    .weight(1f)
                                                    .pressScale { selectedTab = 1 }
                                            )
                                            SummaryCard(
                                                "WALLPAPERS",
                                                "${sampleWallpapers.size}",
                                                Modifier
                                                    .weight(1f)
                                                    .pressScale { selectedTab = 2 }
                                            )
                                            SummaryCard(
                                                "FAVOURITES",
                                                "${FavouritesManager.favoritedIds.size}",
                                                Modifier
                                                    .weight(1f)
                                                    .pressScale {
                                                        WallpapersStateManager.setShowFavoritesOnly(context, true)
                                                        selectedTab = 2
                                                    }
                                            )
                                        }

                                        Spacer(Modifier.height(32.dp))

                                        Text(
                                            text = "EXPLORE",
                                            color = Silver,
                                            fontFamily = com.gesuling.zink.ui.theme.GeistFontFamily,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp,
                                            letterSpacing = 2.sp,
                                            modifier = Modifier.padding(horizontal = 22.dp)
                                        )

                                        Spacer(Modifier.height(14.dp))

                                        // Entry Point 2: Settings & Preferences row below Your Favourites in Explore section
                                        listOf(
                                            Triple("Icon Collection", "Explore ${allIconCount} silver-dark icons", 1),
                                            Triple("Wallpapers", "Explore ${sampleWallpapers.size} dark visual experiences", 2),
                                            Triple("Apply Icon Pack", "Launcher compatibility & setup guide", 3),
                                            Triple("Settings & Preferences", "Configure pack system, theme & launcher", 99)
                                        ).forEach { (title, subtitle, targetTab) ->
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 20.dp, vertical = 5.dp)
                                                    .clip(RoundedCornerShape(16.dp))
                                                    .background(colors.cardBackground)
                                                    .glowingBorderOnPress(RoundedCornerShape(16.dp))
                                                    .pressScale {
                                                        if (targetTab == 99) {
                                                            isSettingsOpen = true
                                                        } else {
                                                            selectedTab = targetTab
                                                        }
                                                    }
                                                    .padding(18.dp)
                                            ) {
                                                Text(title, color = Silver, fontSize = 15.sp, fontFamily = com.gesuling.zink.ui.theme.GeistFontFamily, fontWeight = FontWeight.Bold)
                                                Spacer(Modifier.height(5.dp))
                                                Text(subtitle, color = Muted, fontSize = 12.sp, fontFamily = com.gesuling.zink.ui.theme.GeistFontFamily, fontWeight = FontWeight.Normal)
                                            }
                                        }
                                    }
                                }
                                else -> {
                                    Box(
                                        modifier = Modifier.fillMaxSize(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = tabs[tab].uppercase(),
                                            color = Silver,
                                            fontSize = 20.sp,
                                            fontWeight = FontWeight.Light,
                                            letterSpacing = 3.sp
                                        )
                                    }
                                }
                            }
                        }

                        if (!isWallpaperPreviewOpen) {
                            // Subtle Silver Settings Gear Icon over banner artwork with SharedElement transition
                            Box(
                                modifier = Modifier
                                    .statusBarsPadding()
                                    .padding(top = 8.dp, end = 16.dp)
                                    .align(Alignment.TopEnd)
                                    .size(48.dp)
                                    .let { modifier ->
                                        with(sharedTransitionScope) {
                                            modifier.sharedElement(
                                                sharedContentState = rememberSharedContentState(key = "settings_gear_button"),
                                                animatedVisibilityScope = animatedVisibilityScope
                                            )
                                        }
                                    }
                                    .clip(CircleShape)
                                    .background(Color(0x22FFFFFF))
                                    .border(1.dp, Color.White.copy(alpha = 0.15f), CircleShape)
                                    .pressScale { isSettingsOpen = true },
                                contentAlignment = Alignment.Center
                            ) {
                                AnimatedContent(
                                    targetState = isSettingsOpen,
                                    transitionSpec = {
                                        fadeIn(animationSpec = tween(150)) togetherWith fadeOut(animationSpec = tween(150))
                                    },
                                    label = "gear_icon_anim"
                                ) { isOpen ->
                                    val rotation by animateFloatAsState(
                                        targetValue = if (isOpen) 0f else -180f,
                                        animationSpec = tween(300),
                                        label = "icon_rotation"
                                    )
                                    Icon(
                                        imageVector = if (isOpen) Icons.AutoMirrored.Filled.ArrowBack else Icons.Outlined.Settings,
                                        contentDescription = if (isOpen) "Back" else "Settings",
                                        tint = Silver,
                                        modifier = Modifier
                                            .size(22.dp)
                                            .rotate(rotation)
                                    )
                                }
                            }

                            GlassmorphicBottomNavigation(
                                tabs = tabs,
                                tabIcons = tabIcons,
                                selectedIndex = selectedTab,
                                onTabSelected = { selectedTab = it },
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .navigationBarsPadding()
                                    .padding(horizontal = 24.dp, vertical = 12.dp)
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = isSettingsOpen,
                enter = slideInHorizontally(animationSpec = tween(300)) { it / 3 } + fadeIn(animationSpec = tween(300)),
                exit = slideOutHorizontally(animationSpec = tween(300)) { it / 3 } + fadeOut(animationSpec = tween(200))
            ) {
                val animatedVisibilityScope = this
                Box(modifier = Modifier.fillMaxSize()) {
                    SettingsScreen(
                        headerArtwork = headerArtwork,
                        onHeaderArtworkChange = { artworkId ->
                            headerArtwork = ZinkPreferences.setHeaderArtwork(context, artworkId)
                        },
                        isPureAmoled = isPureAmoled,
                        onPureAmoledChange = onPureAmoledChange,
                        titleFontOption = titleFontOption,
                        onTitleFontChange = onTitleFontChange,
                        onBackClick = { isSettingsOpen = false },
                        launcherRefreshVersion = launcherRefreshVersion,
                        onApplyToLauncherClick = {
                            selectedTab = 3
                            isSettingsOpen = false
                        },
                        sharedTransitionScope = sharedTransitionScope,
                        animatedVisibilityScope = animatedVisibilityScope,
                        isSettingsOpen = isSettingsOpen
                    )
                    GlassmorphicBottomNavigation(
                        tabs = tabs,
                        tabIcons = tabIcons,
                        selectedIndex = selectedTab,
                        onTabSelected = {
                            selectedTab = it
                            isSettingsOpen = false
                        },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 24.dp, vertical = 12.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun GlassmorphicBottomNavigation(
    tabs: List<String>,
    tabIcons: List<ImageVector>,
    selectedIndex: Int,
    onTabSelected: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()
    val tapScales = remember { List(tabs.size) { Animatable(1.0f) } }

    BoxWithConstraints(
        modifier = modifier
            .shadow(
                elevation = 16.dp,
                shape = CircleShape,
                ambientColor = Color.Black.copy(alpha = 0.5f),
                spotColor = Color.Black.copy(alpha = 0.5f)
            )
            .clip(CircleShape)
            .background(LocalZinkColors.current.glass)
            .border(
                border = BorderStroke(
                    width = 1.dp,
                    color = Color.White.copy(alpha = 0.12f)
                ),
                shape = CircleShape
            )
            .padding(4.dp)
    ) {
        val totalWidth = maxWidth
        val tabCount = tabs.size
        val tabWidth = totalWidth / tabCount

        val animatedOffsetX by animateDpAsState(
            targetValue = tabWidth * selectedIndex,
            animationSpec = spring(
                stiffness = Spring.StiffnessMediumLow,
                dampingRatio = Spring.DampingRatioLowBouncy
            ),
            label = "pill_offset"
        )

        // Sliding Active Selection Pill
        Box(
            modifier = Modifier
                .offset(x = animatedOffsetX)
                .width(tabWidth)
                .height(48.dp)
                .clip(CircleShape)
                .background(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.22f),
                            Color.White.copy(alpha = 0.11f)
                        )
                    )
                )
                .border(
                    border = BorderStroke(
                        width = 1.dp,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.40f),
                                Color.White.copy(alpha = 0.10f)
                            )
                        )
                    ),
                    shape = CircleShape
                )
        )

        // Icons-Only Row (No Text Labels)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEachIndexed { index, tab ->
                val selected = index == selectedIndex
                val currentScale = tapScales[index].value

                Box(
                    modifier = Modifier
                        .width(tabWidth)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            coroutineScope.launch {
                                val scale = tapScales[index]
                                scale.snapTo(1.0f)
                                scale.animateTo(
                                    targetValue = 1.12f,
                                    animationSpec = spring(
                                        stiffness = Spring.StiffnessHigh,
                                        dampingRatio = Spring.DampingRatioMediumBouncy
                                    )
                                )
                                scale.animateTo(
                                    targetValue = 1.0f,
                                    animationSpec = spring(
                                        stiffness = Spring.StiffnessMediumLow,
                                        dampingRatio = Spring.DampingRatioNoBouncy
                                    )
                                )
                            }
                            if (!selected) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onTabSelected(index)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = tabIcons[index],
                        contentDescription = tab,
                        tint = if (selected) Color.White else Color(0xFF8E8E93),
                        modifier = Modifier
                            .size(22.dp)
                            .then(
                                if (index == 4) {
                                    Modifier
                                        .offset(y = (-1).dp)
                                        .rotate(-45f)
                                } else Modifier
                            )
                            .graphicsLayer {
                                scaleX = currentScale
                                scaleY = currentScale
                            }
                    )
                }
            }
        }
    }
}

@Composable
fun SummaryCard(title: String, count: String, modifier: Modifier = Modifier) {
    val colors = LocalZinkColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(colors.cardBackground)
            .glowingBorderOnPress(RoundedCornerShape(14.dp))
            .pressScale()
            .padding(vertical = 17.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AnimatedContent(
            targetState = count,
            transitionSpec = {
                (slideInVertically(animationSpec = tween(250)) { height -> height } + fadeIn())
                    .togetherWith(slideOutVertically(animationSpec = tween(250)) { height -> -height } + fadeOut())
            },
            label = "card_count_anim"
        ) { targetCount ->
            Text(targetCount, color = Silver, fontSize = 23.sp, fontFamily = com.gesuling.zink.ui.theme.GeistFontFamily, fontWeight = FontWeight.Normal)
        }
        Spacer(Modifier.height(6.dp))
        Text(title, color = Muted, fontSize = 9.sp, letterSpacing = 1.sp, fontFamily = com.gesuling.zink.ui.theme.GeistFontFamily, fontWeight = FontWeight.Bold)
    }
}

@Preview
@Composable
fun ZinkHomeScreenPreview() {
    ZinkTheme {
        ZinkHomeScreen(
            isPureAmoled = false,
            onPureAmoledChange = {},
            titleFontOption = com.gesuling.zink.ui.theme.TitleFontOption.DEFAULT,
            onTitleFontChange = {}
        )
    }
}

@Preview
@Composable
fun GlassmorphicBottomNavigationPreview() {
    ZinkTheme {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF101010))
                .padding(16.dp)
        ) {
            GlassmorphicBottomNavigation(
                tabs = listOf("Home", "Icons", "Wallpapers", "Apply", "Requests"),
                tabIcons = listOf(
                    Icons.Outlined.Home,
                    Icons.Outlined.Apps,
                    Icons.Outlined.Image,
                    Icons.Outlined.Layers,
                    Icons.AutoMirrored.Outlined.Send
                ),
                selectedIndex = 0,
                onTabSelected = {}
            )
        }
    }
}
