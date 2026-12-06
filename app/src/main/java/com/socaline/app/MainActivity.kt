package com.socaline.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.media3.common.util.UnstableApi
import coil.compose.AsyncImage
import com.socaline.app.core.locale.LocaleHelper
import com.socaline.app.core.logging.AppLogger
import com.socaline.app.core.logging.CrashShareActivity
import com.socaline.app.core.lyrics.LyricsEngine
import com.socaline.app.core.player.PlayerController
import com.socaline.app.core.soundcloud.SoundCloudClient
import com.socaline.app.core.soundcloud.models.Track
import com.socaline.app.core.storage.SettingsRepository
import com.socaline.app.ui.artist.ArtistBioScreen
import com.socaline.app.ui.artist.ArtistTracksScreen
import com.socaline.app.ui.components.DeepScanDialog
import com.socaline.app.ui.components.glass.glassPanel
import com.socaline.app.ui.home.HomeScreen
import com.socaline.app.ui.lyrics.KaraokeScreen
import com.socaline.app.ui.player.PlayerScreen
import com.socaline.app.ui.playlist.PlaylistScreen
import com.socaline.app.ui.search.SearchScreen
import com.socaline.app.ui.settings.SettingsScreen
import com.socaline.app.ui.theme.ImageTier
import com.socaline.app.ui.theme.LocalImageQuality
import com.socaline.app.ui.theme.SocalineTheme
import com.socaline.app.ui.theme.withImageQuality
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed class Screen : java.io.Serializable {
    object HOME : Screen()
    object SEARCH : Screen()
    object SETTINGS : Screen()
    object KARAOKE : Screen()
    data class ARTIST_BIO(val artistId: Long) : Screen()
    data class ARTIST_TRACKS(val artistId: Long, val artistName: String) : Screen()
    data class PLAYLIST(val playlistId: Long?, val urn: String?, val title: String) : Screen()
}

private val MiniPlayerShape = RoundedCornerShape(28.dp)
private val BottomBarShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        val settings = SettingsRepository(newBase)
        val languageTag = LocaleHelper.resolveLanguageTag(newBase, settings.appLanguage)
        super.attachBaseContext(LocaleHelper.wrapContext(newBase, languageTag))
    }

    @UnstableApi
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.Transparent.toArgb()),
            navigationBarStyle = SystemBarStyle.dark(Color.Transparent.toArgb()),
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001)
        }
        setContent {
            var languageTag by remember {
                mutableStateOf(LocaleHelper.resolveLanguageTag(this, SettingsRepository(this).appLanguage))
            }
            val localizedContext = remember(languageTag) { LocaleHelper.wrapContext(this, languageTag) }
            val fontScaleRepo = remember { SettingsRepository(this) }
            var fontScale by remember { mutableFloatStateOf(fontScaleRepo.fontScale) }
            var imageQuality by remember { mutableStateOf(fontScaleRepo.imageQuality) }
            CompositionLocalProvider(LocalContext provides localizedContext) {
                SocalineTheme(
                    fontScale = fontScale,
                    imageQualityOverride = imageQuality
                ) {
                    MainAppHost(
                        playerController = SocalineApp.playerController,
                        scClient = SocalineApp.scClient,
                        lyricsEngine = SocalineApp.lyricsEngine,
                        onLanguageChanged = { languageTag = it },
                        onAudioSettingsChanged = { SocalineApp.playerController.applyAudioSettings() },
                        onFontScaleChanged = { fontScale = it },
                        onUiSettingsChanged = {
                            imageQuality = fontScaleRepo.imageQuality
                        }
                    )
                }
            }
        }
    }
}

@UnstableApi
@Suppress("UnusedMaterial3ScaffoldPaddingParameter")
@Composable
fun MainAppHost(
    playerController: PlayerController,
    scClient: SoundCloudClient,
    lyricsEngine: LyricsEngine,
    onLanguageChanged: (String) -> Unit,
    onAudioSettingsChanged: () -> Unit,
    onFontScaleChanged: (Float) -> Unit,
    onUiSettingsChanged: () -> Unit
) {
    var currentScreen by rememberSaveable { mutableStateOf<Screen>(Screen.HOME) }
    var screenHistory by rememberSaveable { mutableStateOf(listOf<Screen>(Screen.HOME)) }
    var navForward by remember { mutableStateOf(true) }
    var showDeepScanDialog by remember { mutableStateOf(false) }
    var isDeepScanning by remember { mutableStateOf(false) }
    var deepScanSuccessToken by remember { mutableIntStateOf(0) }
    var pendingCrashFile by remember { mutableStateOf<File?>(null) }
    val dialogScope = rememberCoroutineScope()
    val context = LocalContext.current
    val keyFoundText = stringResource(R.string.toast_key_found)
    val deepScanFailedText = stringResource(R.string.toast_deep_scan_failed)

    LaunchedEffect(Unit) {
        pendingCrashFile = withContext(Dispatchers.IO) { AppLogger.pendingCrashLog() }
    }

    LaunchedEffect(scClient) {
        scClient.deepScanRequests.collect { showDeepScanDialog = true }
    }

    LaunchedEffect(playerController) {
        playerController.playbackError.collect { msgRes ->
            Toast.makeText(context, context.getString(msgRes), Toast.LENGTH_SHORT).show()
        }
    }

    var savedPlayerExpanded by rememberSaveable { mutableStateOf(false) }
    val playerExpandProgress = remember { Animatable(if (savedPlayerExpanded) 1f else 0f) }
    val isPlayerVisible by remember { derivedStateOf { playerExpandProgress.value > 0f } }
    val isPlayerExpandedForBack by remember { derivedStateOf { playerExpandProgress.value > 0.01f } }
    var playerAnimJob by remember { mutableStateOf<Job?>(null) }
    val currentTrack by playerController.currentTrack.collectAsState()

    fun animatePlayerTo(expanded: Boolean) {
        savedPlayerExpanded = expanded
        playerAnimJob?.cancel()
        playerAnimJob = dialogScope.launch {
            playerExpandProgress.animateTo(
                targetValue = if (expanded) 1f else 0f,
                animationSpec = spring(dampingRatio = 0.85f, stiffness = 320f)
            )
        }
    }

    fun onPlayerDragDelta(dragY: Float, fullHeightPx: Float) {
        if (fullHeightPx <= 0f) return
        playerAnimJob?.cancel()
        playerAnimJob = dialogScope.launch {
            playerExpandProgress.snapTo(
                (playerExpandProgress.value - dragY / fullHeightPx).coerceIn(0f, 1f)
            )
        }
    }

    fun onPlayerDragEnd(velocityY: Float) {
        val shouldExpand = when {
            velocityY < -500f -> true
            velocityY > 500f -> false
            else -> playerExpandProgress.value > 0.35f
        }
        animatePlayerTo(shouldExpand)
    }

    LaunchedEffect(currentTrack) {
        if (currentTrack == null && playerExpandProgress.value > 0f) {
            animatePlayerTo(false)
        }
    }

    fun navigateTo(screen: Screen) {
        navForward = true
        screenHistory = screenHistory + screen
        currentScreen = screen
    }

    fun navigateBack() {
        if (screenHistory.size > 1) {
            navForward = false
            val updated = screenHistory.dropLast(1)
            screenHistory = updated
            currentScreen = updated.last()
        }
    }

    fun openTab(screen: Screen) {
        if (playerExpandProgress.value > 0f) {
            animatePlayerTo(false)
        }
        navForward = true
        screenHistory = listOf(screen)
        currentScreen = screen
    }

    BackHandler(enabled = screenHistory.size > 1) {
        navigateBack()
    }

    BackHandler(enabled = isPlayerExpandedForBack && currentScreen !is Screen.KARAOKE) {
        animatePlayerTo(false)
    }

    val crashLog = pendingCrashFile
    if (crashLog != null) {
        AlertDialog(
            onDismissRequest = {
                AppLogger.clearPendingCrash()
                pendingCrashFile = null
            },
            title = { Text(stringResource(R.string.crash_dialog_title)) },
            text = { Text(stringResource(R.string.crash_dialog_text)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        AppLogger.clearPendingCrash()
                        pendingCrashFile = null
                        runCatching {
                            val intent = Intent(context, CrashShareActivity::class.java).apply {
                                putExtra(CrashShareActivity.EXTRA_LOG_PATH, crashLog.absolutePath)
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(intent)
                        }
                    }
                ) { Text(stringResource(R.string.crash_share)) }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        AppLogger.clearPendingCrash()
                        pendingCrashFile = null
                    }
                ) { Text(stringResource(R.string.search_cancel)) }
            }
        )
    }

    if (showDeepScanDialog && !isDeepScanning) {
        DeepScanDialog(
            onConfirm = {
                if (!isDeepScanning) {
                    isDeepScanning = true
                    dialogScope.launch {
                        val success = scClient.runDeepScan()
                        isDeepScanning = false
                        showDeepScanDialog = false
                        if (success) {
                            deepScanSuccessToken++
                            Toast.makeText(context, keyFoundText, Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(context, deepScanFailedText, Toast.LENGTH_LONG).show()
                        }
                    }
                }
            },
            onDismiss = { showDeepScanDialog = false },
        )
    }

    if (isDeepScanning) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.search_scanning_title)) },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp))
                    Spacer(modifier = Modifier.width(16.dp))
                    Text(stringResource(R.string.search_scanning_text), style = MaterialTheme.typography.bodyMedium)
                }
            },
            confirmButton = {}
        )
    }

    val showBottomBar = currentScreen is Screen.HOME ||
        currentScreen is Screen.SEARCH ||
        currentScreen is Screen.SETTINGS ||
        currentScreen is Screen.ARTIST_BIO ||
        currentScreen is Screen.ARTIST_TRACKS ||
        currentScreen is Screen.PLAYLIST

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
            val fullHeightPx = constraints.maxHeight.toFloat()

            Scaffold(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val p = if (currentScreen is Screen.KARAOKE) {
                            0f
                        } else {
                            playerExpandProgress.value.coerceIn(0f, 1f)
                        }
                        val s = 1f - 0.03f * p
                        scaleX = s
                        scaleY = s
                    },
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                bottomBar = {
                    AnimatedVisibility(
                        visible = showBottomBar,
                        enter = slideInVertically(tween(280, easing = FastOutSlowInEasing)) { it } + fadeIn(tween(200)),
                        exit = slideOutVertically(tween(240, easing = FastOutSlowInEasing)) { it } + fadeOut(tween(150)),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer {
                                    alpha = (1f - playerExpandProgress.value * 2.5f).coerceIn(0f, 1f)
                                }
                                .glassPanel(shape = BottomBarShape)
                        ) {
                            MiniPlayerHost(
                                playerController = playerController,
                                onExpand = { animatePlayerTo(true) },
                                onDragDelta = { dragY -> onPlayerDragDelta(dragY, fullHeightPx) },
                                onDragEnd = { velocityY -> onPlayerDragEnd(velocityY) },
                            )
                            NavigationBar(
                                containerColor = Color.Transparent,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                tonalElevation = 0.dp,
                            ) {
                                NavigationBarItem(
                                    selected = currentScreen is Screen.HOME,
                                    onClick = { openTab(Screen.HOME) },
                                    icon = { Icon(Icons.Default.Home, contentDescription = stringResource(R.string.nav_home)) },
                                    label = { Text(stringResource(R.string.nav_home)) }
                                )
                                NavigationBarItem(
                                    selected = currentScreen is Screen.SEARCH,
                                    onClick = { openTab(Screen.SEARCH) },
                                    icon = { Icon(Icons.Default.Search, contentDescription = stringResource(R.string.nav_search)) },
                                    label = { Text(stringResource(R.string.nav_search)) }
                                )
                                NavigationBarItem(
                                    selected = currentScreen is Screen.SETTINGS,
                                    onClick = { openTab(Screen.SETTINGS) },
                                    icon = { Icon(Icons.Default.Settings, contentDescription = stringResource(R.string.nav_settings)) },
                                    label = { Text(stringResource(R.string.nav_settings)) }
                                )
                            }
                        }
                    }
                }
            ) { _ ->
                Box(
                    modifier = Modifier.fillMaxSize()
                ) {
                    val saveableStateHolder = rememberSaveableStateHolder()
                    AnimatedContent(
                        targetState = currentScreen,
                        transitionSpec = {
                            val targetOverlay = targetState is Screen.KARAOKE
                            val initialOverlay = initialState is Screen.KARAOKE
                            val enter = when {
                                targetOverlay -> slideInVertically(
                                    spring(dampingRatio = 0.8f, stiffness = 160f)
                                ) { it } + scaleIn(
                                    initialScale = 0.94f,
                                    animationSpec = spring(dampingRatio = 0.8f, stiffness = 220f)
                                ) + fadeIn(tween(150))
                                navForward -> slideInHorizontally(tween(320, easing = FastOutSlowInEasing)) { it / 3 } + fadeIn(tween(200))
                                else -> slideInHorizontally(tween(320, easing = FastOutSlowInEasing)) { -it / 3 } + fadeIn(tween(200))
                            }
                            val exit = when {
                                targetOverlay -> fadeOut(tween(120))
                                initialOverlay -> slideOutVertically(tween(280, easing = FastOutSlowInEasing)) { it } + fadeOut(tween(180))
                                navForward -> slideOutHorizontally(tween(280, easing = FastOutSlowInEasing)) { -it / 4 } + fadeOut(tween(150))
                                else -> slideOutHorizontally(tween(280, easing = FastOutSlowInEasing)) { it / 4 } + fadeOut(tween(150))
                            }
                            enter togetherWith exit
                        },
                        label = "screens",
                    ) { screen ->
                        saveableStateHolder.SaveableStateProvider(screen) {
                            when (screen) {
                                is Screen.HOME -> HomeScreen(
                                    scClient = scClient,
                                    onPlaylistClick = { id, urn, title -> navigateTo(Screen.PLAYLIST(id, urn, title)) }
                                )
                                is Screen.SEARCH -> SearchScreen(
                                    scClient = scClient,
                                    playerController = playerController,
                                    deepScanSuccessToken = deepScanSuccessToken,
                                    onArtistClick = { artistId -> navigateTo(Screen.ARTIST_BIO(artistId)) },
                                    onPlaylistClick = { id, title -> navigateTo(Screen.PLAYLIST(id, null, title)) },
                                    onOpenTrack = { track ->
                                        playerController.playTrack(track)
                                        animatePlayerTo(true)
                                    },
                                    onOpenArtist = { artist -> navigateTo(Screen.ARTIST_BIO(artist.id)) }
                                )
                                is Screen.SETTINGS -> SettingsScreen(
                                    onBackClick = { navigateBack() },
                                    onLanguageChanged = onLanguageChanged,
                                    onAudioSettingsChanged = onAudioSettingsChanged,
                                    onFontScaleChanged = onFontScaleChanged,
                                    onUiSettingsChanged = onUiSettingsChanged
                                )
                                is Screen.KARAOKE -> KaraokeScreen(
                                    playerController = playerController,
                                    lyricsEngine = lyricsEngine,
                                    onBackClick = { navigateBack() }
                                )
                                is Screen.ARTIST_BIO -> ArtistBioScreen(
                                    artistId = screen.artistId,
                                    scClient = scClient,
                                    playerController = playerController,
                                    onOpenPlaylist = { id, title -> navigateTo(Screen.PLAYLIST(id, null, title)) },
                                    onSeeAllTracks = { id, name -> navigateTo(Screen.ARTIST_TRACKS(id, name)) },
                                    onBackClick = { navigateBack() }
                                )
                                is Screen.ARTIST_TRACKS -> ArtistTracksScreen(
                                    artistId = screen.artistId,
                                    artistName = screen.artistName,
                                    scClient = scClient,
                                    playerController = playerController,
                                    onBackClick = { navigateBack() }
                                )
                                is Screen.PLAYLIST -> PlaylistScreen(
                                    scClient = scClient,
                                    playerController = playerController,
                                    playlistId = screen.playlistId,
                                    urn = screen.urn,
                                    title = screen.title,
                                    deepScanSuccessToken = deepScanSuccessToken,
                                    onBackClick = { navigateBack() }
                                )
                            }
                        }
                    }
                }
            }

            if (isPlayerVisible && currentScreen !is Screen.KARAOKE) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val p = playerExpandProgress.value.coerceIn(0f, 1f)
                            translationY = (1f - p) * fullHeightPx
                            alpha = (p / 0.12f).coerceIn(0f, 1f)
                            shape = RoundedCornerShape(((1f - p) * 28f).dp)
                            clip = p < 0.995f
                        }
                ) {
                    PlayerScreen(
                        playerController = playerController,
                        onKaraokeClick = { navigateTo(Screen.KARAOKE) },
                        onArtistClick = { artistId ->
                            animatePlayerTo(false)
                            navigateTo(Screen.ARTIST_BIO(artistId))
                        },
                        onBackClick = { animatePlayerTo(false) },
                        onDragDown = { dragY -> onPlayerDragDelta(dragY, fullHeightPx) },
                        onDragDownEnd = { velocityY -> onPlayerDragEnd(velocityY) },
                    )
                }
            }
        }
    }

@Composable
fun MiniPlayerHost(
    playerController: PlayerController,
    onExpand: () -> Unit,
    onDragDelta: (Float) -> Unit,
    onDragEnd: (Float) -> Unit,
) {
    val track by playerController.currentTrack.collectAsState()
    val isPlaying by playerController.isPlaying.collectAsState()

    val lastTrack = remember { mutableStateOf<Track?>(null) }
    LaunchedEffect(track) {
        if (track != null) lastTrack.value = track
    }
    val shown = track ?: lastTrack.value

    AnimatedVisibility(
        visible = track != null,
        enter = slideInVertically(tween(280, easing = FastOutSlowInEasing)) { it } + fadeIn(tween(200)),
        exit = slideOutVertically(tween(220, easing = FastOutSlowInEasing)) { it } + fadeOut(tween(150)),
    ) {
        if (shown != null) {
            MiniPlayerBar(
                track = shown,
                isPlaying = isPlaying,
                onTogglePlay = { playerController.togglePlayPause() },
                onPrevious = { playerController.playPrevious() },
                onNext = { playerController.playNext() },
                onBarClick = onExpand,
                onDragDelta = onDragDelta,
                onDragEnd = onDragEnd,
            )
        }
    }
}

@Composable
fun MiniPlayerBar(
    track: Track,
    isPlaying: Boolean,
    onTogglePlay: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onBarClick: () -> Unit,
    onDragDelta: (Float) -> Unit,
    onDragEnd: (Float) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(MiniPlayerShape)
            .glassPanel(shape = MiniPlayerShape)
            .clickable(onClick = onBarClick)
            .pointerInput(Unit) {
                var totalDrag = 0f
                val velocityTracker = VelocityTracker()
                detectVerticalDragGestures(
                    onDragStart = {
                        totalDrag = 0f
                        velocityTracker.resetTracking()
                    },
                    onVerticalDrag = { change, dragAmount ->
                        totalDrag += dragAmount
                        velocityTracker.addPosition(change.uptimeMillis, Offset(0f, totalDrag))
                        onDragDelta(dragAmount)
                        change.consume()
                    },
                    onDragEnd = {
                        onDragEnd(velocityTracker.calculateVelocity().y)
                    },
                    onDragCancel = {
                        onDragEnd(0f)
                    },
                )
            },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AsyncImage(
                model = track.artworkUrl?.withImageQuality(LocalImageQuality.current, ImageTier.ROW),
                contentDescription = track.title,
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp)),
                contentScale = ContentScale.Crop
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    color = scheme.onSurface,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
                Text(
                    text = track.artist,
                    color = scheme.onSurfaceVariant,
                    fontSize = 11.sp,
                    maxLines = 1
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onPrevious) {
                    Icon(
                        Icons.Default.SkipPrevious,
                        contentDescription = stringResource(R.string.cd_previous),
                        tint = scheme.onSurface,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(onClick = onTogglePlay) {
                    Icon(
                        if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = stringResource(R.string.cd_play_pause),
                        tint = scheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                }
                IconButton(onClick = onNext) {
                    Icon(
                        Icons.Default.SkipNext,
                        contentDescription = stringResource(R.string.cd_next),
                        tint = scheme.onSurface,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}
