package ru.qmods.anixq.mobile

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.PictureInPictureUiState
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.graphics.Rect
import android.graphics.drawable.Icon as ActionIcon
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.ui.platform.LocalDensity
import ru.qmods.anixq.mobile.ui.liquid.*
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.HorizontalDivider
import ru.qmods.anixq.mobile.ui.icons.AnixIcon as Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import androidx.core.content.ContextCompat
import coil.Coil
import kotlinx.coroutines.launch
import ru.qmods.anixq.mobile.data.PlaybackHistory
import ru.qmods.anixq.mobile.ui.Looks
import ru.qmods.anixq.mobile.ui.AdvancedSettingsRoute
import ru.qmods.anixq.mobile.ui.cinema.*
import ru.qmods.anixq.mobile.ui.AnixTheme
import ru.qmods.anixq.mobile.ui.CatalogListScreen
import ru.qmods.anixq.mobile.ui.CatalogRoute
import ru.qmods.anixq.mobile.ui.CatalogScreen
import ru.qmods.anixq.mobile.ui.FolderRoute
import ru.qmods.anixq.mobile.ui.FolderScreen
import ru.qmods.anixq.mobile.ui.HistoryRoute
import ru.qmods.anixq.mobile.ui.HistoryScreen
import ru.qmods.anixq.mobile.ui.HomeScreen
import ru.qmods.anixq.mobile.ui.LibLoginRoute
import ru.qmods.anixq.mobile.ui.LibLoginScreen
import ru.qmods.anixq.mobile.ui.LibraryScreen
import ru.qmods.anixq.mobile.ui.Nav
import ru.qmods.anixq.mobile.ui.MiniPlayerHeight
import ru.qmods.anixq.mobile.ui.PairFlow
import ru.qmods.anixq.mobile.ui.Pal
import ru.qmods.anixq.mobile.ui.Pip
import ru.qmods.anixq.mobile.ui.PlayerRoute
import ru.qmods.anixq.mobile.ui.PlayerScreen
import ru.qmods.anixq.mobile.ui.RemoteRoute
import ru.qmods.anixq.mobile.ui.RemoteScreen
import ru.qmods.anixq.mobile.ui.SearchScreen
import ru.qmods.anixq.mobile.ui.SettingsRoute
import ru.qmods.anixq.mobile.ui.SettingsScreen
import ru.qmods.anixq.mobile.ui.SyncLoginScreen
import ru.qmods.anixq.mobile.ui.SyncRoute
import ru.qmods.anixq.mobile.ui.Tab
import ru.qmods.anixq.mobile.ui.TitleRoute
import ru.qmods.anixq.mobile.ui.TitleScreen
import ru.qmods.anixq.tv.data.Api
import ru.qmods.anixq.tv.data.Images
import ru.qmods.anixq.tv.data.Remote
import ru.qmods.anixq.tv.data.Store
import ru.qmods.anixq.tv.data.Sync
import ru.qmods.anixq.tv.data.Title
import ru.qmods.anixq.tv.data.sources.SourceIds
import ru.qmods.anixq.tv.data.Updater

class MainActivity : ComponentActivity() {
    private var nav: Nav? = null
    private var playerBounds: Rect? = null
    private val pipAction get() = "$packageName.PLAYBACK_IN_PIP"
    private val pipControls = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val model = Pip.model ?: return
            if (!isInPictureInPictureMode || intent.action != pipAction || !model.native || model.loading || model.failed) return
            when (intent.getIntExtra("control", -1)) {
                0 -> model.seekBy(-10.0)
                1 -> model.toggle()
                2 -> model.seekBy(10.0)
            }
            updatePlayerPip()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Phone identity on the shared channel (before the library loads).
        Store.devicePrefix = "and"
        Store.deviceName = "Android"
        Remote.isTv = false
        Updater.versionCode = BuildConfig.VERSION_CODE
        Updater.channel = "android"
        super.onCreate(savedInstanceState)
        Pip.inPip = Build.VERSION.SDK_INT >= 26 && isInPictureInPictureMode
        Pip.enteringPip = false
        if (supportsPlayerPip()) {
            ContextCompat.registerReceiver(this, pipControls, IntentFilter(pipAction), ContextCompat.RECEIVER_NOT_EXPORTED)
        }
        // A killed fullscreen task must never reopen the home screen in landscape.
        requestedOrientation = if (resources.configuration.smallestScreenWidthDp >= 600) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_USER else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
        enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        Store.init(applicationContext)
        ru.qmods.anixq.tv.ui.MediaBuffer.start(applicationContext)
        Api.diskDir = cacheDir
        PlaybackHistory.init(applicationContext)
        ContinueWidget.refresh(applicationContext)
        lifecycleScope.launch {
            Store.version.collect {
                PlaybackHistory.classifyHistory()
                ContinueWidget.refresh(applicationContext)
            }
        }
        ru.qmods.anixq.tv.data.Crashes.install(applicationContext, "AnixQ Android", BuildConfig.VERSION_NAME)
        ru.qmods.anixq.mobile.data.Downloads.init(applicationContext)
        ru.qmods.anixq.mobile.data.Downloads.restoreQueue()
        NewEpisodes.schedule(applicationContext)
        ru.qmods.anixq.mobile.data.Collections.init(applicationContext)
        ru.qmods.anixq.mobile.data.Notes.init(applicationContext)
        ru.qmods.anixq.mobile.ui.Looks.init(applicationContext)
        ru.qmods.anixq.tv.data.Room.myName = "Android (${Build.MODEL})"
        // Android 13+: ask once for notifications (new episodes).
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            val p = getSharedPreferences("app", MODE_PRIVATE)
            if (!p.getBoolean("askedNotifications", false)) {
                p.edit().putBoolean("askedNotifications", true).apply()
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
            }
        }
        Coil.setImageLoader(Images.loader(applicationContext))
        if (Store.libToken != null) lifecycleScope.launch { Api.loadProfile() }
        setContent {
            val n = remember { Nav(Store.defaultCatalog).also { nav = it; handle(intent, it) } }
            androidx.compose.runtime.DisposableEffect(n) {
                // Joined a friend's room: the first state says what they're watching — open it.
                ru.qmods.anixq.tv.data.Room.onStateWithoutPlayer = { m ->
                    val slug = m.optString("slug")
                    if (slug.isNotEmpty()) n.play(PlayerRoute(Title(id = SourceIds.localTitleId(slug), slug = slug,
                        rusName = m.optString("titleName").ifEmpty { null }), m.optInt("episodeId").takeIf { it != 0 },
                        m.optInt("teamId").takeIf { it != 0 }, startAt = m.optDouble("position", 0.0)))
                }
                onDispose { ru.qmods.anixq.tv.data.Room.onStateWithoutPlayer = null }
            }
            AnixTheme { androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
                // Status bar icons follow the theme (dark icons on the light look).
                val darkInterface = n.top is PlayerRoute
                androidx.compose.runtime.LaunchedEffect(Looks.light, darkInterface, n.top) {
                    androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = Looks.light && !darkInterface
                        isAppearanceLightNavigationBars = Looks.light && !darkInterface
                    }
                }
                var onboarded by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(getSharedPreferences("looks", MODE_PRIVATE).getBoolean("onboarded", false) || Sync.isOn || Store.libToken != null) }
                Root(n)
                ru.qmods.anixq.mobile.ui.PhoneSession()
                ru.qmods.anixq.mobile.ui.WindowsPairApproval()
                if (!onboarded) ru.qmods.anixq.mobile.ui.Onboarding(n) { onboarded = true; getSharedPreferences("looks", MODE_PRIVATE).edit().putBoolean("onboarded", true).apply() }
                // App lock: the content stays composed (player state), the lock screen covers it.
                if (ru.qmods.anixq.mobile.ui.AppLock.appLocked(this@MainActivity) && !ru.qmods.anixq.mobile.ui.AppLock.unlocked) ru.qmods.anixq.mobile.ui.LockScreen()
            } }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_LAUNCHER) && nav?.top !is PlayerRoute)
            requestedOrientation = if (resources.configuration.smallestScreenWidthDp >= 600) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_USER else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
        nav?.let { handle(intent, it) }
    }

    /** anixq://pair/… (QR on the TV) and anixq://title/<slug>. */
    private fun handle(i: Intent?, nav: Nav) {
        if (i?.action == Intent.ACTION_SEND && i.type?.startsWith("image/") == true) {
            val frame = androidx.core.content.IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, android.net.Uri::class.java)
            if (frame?.scheme == "content") {
                nav.minimizePlayer()
                nav.sharedFrame = frame
                nav.push(ru.qmods.anixq.mobile.ui.TraceRoute)
            }
            return
        }
        val u = i?.data ?: return
        when (u.host) {
            "pair", "pair-id", "id-pair" -> { nav.closePlayer(); nav.push(SettingsRoute); PairFlow.run(u.toString(), lifecycleScope) }
            "title" -> u.pathSegments.firstOrNull()?.let { slug -> nav.open(Title(id = SourceIds.localTitleId(slug), slug = slug)) }
            "continue" -> PlaybackHistory.continueEntries().firstOrNull()?.let { e -> nav.play(PlayerRoute(e.title, resume = true)) }
            "home" -> { nav.stack.clear(); nav.tab = Tab.HOME }
            "search" -> { nav.stack.clear(); nav.tab = Tab.SEARCH }
            "remote" -> nav.push(ru.qmods.anixq.mobile.ui.RemoteRoute)
            "schedule" -> nav.push(ru.qmods.anixq.mobile.ui.ScheduleRoute)
            // "Досмотреть на ТВ?" notification: start the episode on the TV and show the remote.
            "tv-continue" -> PlaybackHistory.continueEntries().firstOrNull()?.let { e ->
                androidx.core.app.NotificationManagerCompat.from(this).cancel(NearTv.NOTE_ID)
                Remote.playOnTv(e.title, e.episodeId, e.teamId, e.pos)
                nav.push(ru.qmods.anixq.mobile.ui.RemoteRoute)
            }
            "room" -> u.pathSegments.firstOrNull()?.let { id ->
                ru.qmods.anixq.tv.data.Room.join(id)
                android.widget.Toast.makeText(this, "Заходим в комнату — серия включится сама", android.widget.Toast.LENGTH_LONG).show()
            }
            "list" -> u.pathSegments.firstOrNull()?.let { token ->
                ru.qmods.anixq.mobile.data.Collections.import(token)?.let { c -> nav.push(ru.qmods.anixq.mobile.ui.CollectionRoute(c.id)) }
            }
        }
        i.data = null
    }

    override fun onStart() {
        super.onStart()
        ru.qmods.anixq.mobile.ui.AppLock.onStart(this)
        ru.qmods.anixq.mobile.ui.Shortcuts.publish(applicationContext)
        lifecycleScope.launch { ru.qmods.anixq.mobile.ui.CalendarSync.sync(applicationContext) }
        Sync.start()
        Sync.syncNow()
        ru.qmods.anixq.tv.data.Crashes.upload()
        Remote.start(applicationContext)
        NearTv.sync(applicationContext)
        if (!BuildConfig.APPLICATION_ID.endsWith(".liquidpreview")) Updater.checkSometimes()
    }

    override fun onResume() {
        super.onResume()
        if (nav?.top !is PlayerRoute && !Pip.inPip)
            requestedOrientation = if (resources.configuration.smallestScreenWidthDp >= 600) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_USER else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
        // Back from the browser after authorising on GitHub: finish the sign-in at once.
        Sync.wakeLogin()
    }

    override fun onStop() {
        super.onStop()
        ru.qmods.anixq.mobile.ui.AppLock.onStop()
        Sync.flush()
        ContinueWidget.refresh(applicationContext)
        if (!Pip.inPip) Remote.stop()
    }

    private fun supportsPlayerPip(): Boolean = Build.VERSION.SDK_INT >= 26 &&
        packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)

    private fun pipReady() = Pip.model?.let { it.native && it.exo != null && !it.loading && !it.failed } == true

    private fun pipPlaying() = pipReady() && Pip.model?.playRequested == true

    fun setPlayerPipBounds(bounds: Rect) {
        if (bounds.isEmpty || playerBounds == bounds) return
        playerBounds = bounds
        updatePlayerPip()
    }

    fun clearPlayerPip() {
        playerBounds = null
        updatePlayerPip()
    }

    private fun playerPipParams(): PictureInPictureParams {
        val playing = pipPlaying()
        val params = PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9))
        playerBounds?.let(params::setSourceRectHint)
        if (pipReady()) {
            val seekable = Pip.model?.exo?.exo?.isCurrentMediaItemSeekable == true
            val transport = pipButton(1, if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (playing) "Пауза" else "Воспроизвести")
            params.setActions(if (seekable && maxNumPictureInPictureActions >= 3) listOf(
                pipButton(0, android.R.drawable.ic_media_rew, "Назад на 10 секунд"),
                transport,
                pipButton(2, android.R.drawable.ic_media_ff, "Вперёд на 10 секунд"),
            ) else listOf(transport))
        } else {
            params.setActions(emptyList())
        }
        if (Build.VERSION.SDK_INT >= 31) params.setAutoEnterEnabled(playing).setSeamlessResizeEnabled(true)
        return params.build()
    }

    private fun pipButton(command: Int, icon: Int, label: String): RemoteAction {
        val intent = Intent(pipAction).setPackage(packageName).putExtra("control", command)
        val pending = PendingIntent.getBroadcast(this, command, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return RemoteAction(ActionIcon.createWithResource(this, icon), label, label, pending)
    }

    fun updatePlayerPip() {
        if (supportsPlayerPip()) runCatching { setPictureInPictureParams(playerPipParams()) }
    }

    fun enterPlayerPip(): Boolean {
        if (!supportsPlayerPip() || isFinishing || !pipReady()) return false
        if (isInPictureInPictureMode) return true
        return runCatching { enterPictureInPictureMode(playerPipParams()) }.getOrDefault(false)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT in 26..30 && pipPlaying()) enterPlayerPip()
    }

    override fun onDestroy() {
        if (supportsPlayerPip()) unregisterReceiver(pipControls)
        super.onDestroy()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        Pip.inPip = isInPictureInPictureMode
        Pip.enteringPip = false
    }

    override fun onPictureInPictureUiStateChanged(pipState: PictureInPictureUiState) {
        super.onPictureInPictureUiStateChanged(pipState)
        if (Build.VERSION.SDK_INT >= 35 && !Pip.inPip) Pip.enteringPip = pipState.isTransitioningToPip
    }
}

private val TabBarHeight = 54.dp

private fun cinemaRoute(route: ru.qmods.anixq.mobile.ui.Route?): Boolean = when (route) {
    null, is TitleRoute, is CatalogRoute, is FolderRoute, SettingsRoute, HistoryRoute,
    ru.qmods.anixq.mobile.ui.DownloadsRoute, ru.qmods.anixq.mobile.ui.ScheduleRoute -> true
    else -> false
}

@OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)
@Composable
fun Root(nav: Nav) {
    val holder = rememberSaveableStateHolder()
    val savedCatalogKeys = remember { mutableSetOf<String>() }
    val catalogKeys = nav.stack.filterIsInstance<CatalogRoute>().map { it.stateKey }.toSet()
    androidx.compose.runtime.SideEffect {
        (savedCatalogKeys - catalogKeys).forEach(holder::removeState)
        savedCatalogKeys.clear()
        savedCatalogKeys.addAll(catalogKeys)
    }
    BackHandler(enabled = nav.top != null || nav.tab != Tab.HOME) {
        if (nav.top != null) nav.pop()
        else if (nav.tab == Tab.SEARCH && Looks.interfaceMode == Looks.Interface.CINEMA) nav.closeSearch()
        else nav.tab = Tab.HOME
    }
    val minimized = nav.playerRoute != null && nav.top !is PlayerRoute && !Pip.videoOnly
    val cinema = Looks.interfaceMode == Looks.Interface.CINEMA
    val keyboardOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val dockVisible = cinema && nav.top == null && !keyboardOpen
    val systemBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val tabBarHeight = if (cinema) (if (dockVisible) LiquidDockHeight else 0.dp) else TabBarHeight
    val rootBottom = systemBottom + tabBarHeight + (if (minimized) MiniPlayerHeight else 0.dp)
    Box(Modifier.fillMaxSize()) {
        // Leave the scrolling content underneath the dock. The glass receives the live
        // content layer, not a blank spacer or a static copy of the wallpaper.
        val routeContent: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit = {
        // Screens cross-fade; a tapped poster grows into the title page (shared bounds).
        androidx.compose.animation.SharedTransitionLayout(Modifier.fillMaxSize().background(Pal.bg)) {
          androidx.compose.animation.AnimatedContent(nav.top, label = "route",
            transitionSpec = {
                val incoming = fadeIn(tween(260))
                val outgoing = fadeOut(tween(200))
                if (cinema) (incoming + slideInVertically(tween(300)) { it / 32 }) togetherWith outgoing
                else incoming togetherWith outgoing
            }) { top ->
          androidx.compose.runtime.CompositionLocalProvider(
              ru.qmods.anixq.mobile.ui.LocalSharedScope provides this@SharedTransitionLayout,
              ru.qmods.anixq.mobile.ui.LocalRouteScope provides this@AnimatedContent) {
          Box(Modifier.fillMaxSize().background(Pal.bg).then(
              if (minimized && top != null && top !is PlayerRoute) Modifier.navigationBarsPadding().padding(bottom = MiniPlayerHeight)
              else Modifier
          )) {
            when (top) {
                is PlayerRoute -> Unit
                is TitleRoute -> holder.SaveableStateProvider("title-${top.title.id}-${nav.stack.size}-$cinema") {
                    if (cinema) CinemaTitle(nav, top) else TitleScreen(nav, top)
                }
                is CatalogRoute -> holder.SaveableStateProvider(top.stateKey) {
                    if (cinema) CinemaCatalog(nav, top) else CatalogListScreen(nav, top)
                }
                is FolderRoute -> if (cinema) CinemaFolder(nav, top.status) else FolderScreen(nav, top.status)
                ru.qmods.anixq.mobile.ui.DownloadsRoute -> ru.qmods.anixq.mobile.ui.DownloadsScreen(nav)
                ru.qmods.anixq.mobile.ui.CollectionsRoute -> ru.qmods.anixq.mobile.ui.CollectionsScreen(nav)
                is ru.qmods.anixq.mobile.ui.CollectionRoute -> ru.qmods.anixq.mobile.ui.CollectionScreen(nav, top.id)
                ru.qmods.anixq.mobile.ui.ShikiLoginRoute -> ru.qmods.anixq.mobile.ui.ShikiLoginScreen(nav)
                ru.qmods.anixq.mobile.ui.ScheduleRoute -> ru.qmods.anixq.mobile.ui.ScheduleScreen(nav)
                HistoryRoute -> if (cinema) CinemaHistory(nav) else HistoryScreen(nav)
                RemoteRoute -> RemoteScreen(nav)
                SettingsRoute -> SettingsScreen(nav)
                AdvancedSettingsRoute -> SettingsScreen(nav)
                SyncRoute -> SyncLoginScreen(nav)
                LibLoginRoute -> LibLoginScreen(nav)
                is ru.qmods.anixq.mobile.ui.PersonRoute -> ru.qmods.anixq.mobile.ui.PersonScreen(nav, top)
                ru.qmods.anixq.mobile.ui.TraceRoute -> ru.qmods.anixq.mobile.ui.TraceScreen(nav)
                is ru.qmods.anixq.mobile.ui.FranchiseMapRoute -> ru.qmods.anixq.mobile.ui.FranchiseMapScreen(nav, top)
                ru.qmods.anixq.mobile.ui.StatsRoute -> ru.qmods.anixq.mobile.ui.StatsScreen(nav)
                ru.qmods.anixq.mobile.ui.DiagnosticsRoute -> ru.qmods.anixq.mobile.ui.DiagnosticsScreen(nav)
                ru.qmods.anixq.mobile.ui.ReportRoute -> ru.qmods.anixq.mobile.ui.ReportScreen(nav)
                ru.qmods.anixq.mobile.ui.AchievementsRoute -> ru.qmods.anixq.mobile.ui.AchievementsScreen(nav)
                ru.qmods.anixq.mobile.ui.YearCardRoute -> ru.qmods.anixq.mobile.ui.YearCardScreen(nav)
                ru.qmods.anixq.mobile.ui.FriendsRoute -> ru.qmods.anixq.mobile.ui.FriendsScreen(nav)
                ru.qmods.anixq.mobile.ui.ForYouRoute -> ru.qmods.anixq.mobile.ui.ForYouScreen(nav)
                ru.qmods.anixq.mobile.ui.ListTransferRoute -> ru.qmods.anixq.mobile.ui.ListTransferScreen(nav)
                ru.qmods.anixq.mobile.ui.BackupRoute -> ru.qmods.anixq.mobile.ui.BackupScreen(nav)
                ru.qmods.anixq.mobile.ui.LockRoute -> ru.qmods.anixq.mobile.ui.LockSettingsScreen(nav)
                ru.qmods.anixq.mobile.ui.RandomRoute -> ru.qmods.anixq.mobile.ui.RandomScreen(nav)
                ru.qmods.anixq.mobile.ui.SeasonRoute -> ru.qmods.anixq.mobile.ui.SeasonScreen(nav)
                is ru.qmods.anixq.mobile.ui.CommentsRoute -> ru.qmods.anixq.mobile.ui.CommentsScreen(nav, top)
                null -> if (cinema) {
                    androidx.compose.runtime.CompositionLocalProvider(LocalLiquidDockInset provides rootBottom) {
                        holder.SaveableStateProvider("cinema-${nav.tab.name}") {
                            when (nav.tab) {
                                Tab.HOME -> CinemaHome(nav)
                                Tab.NEWS -> ru.qmods.anixq.mobile.ui.NewsScreen(nav)
                                Tab.CATALOG -> CinemaCatalog(nav)
                                Tab.LIBRARY -> ru.qmods.anixq.mobile.ui.LiquidLibrary(nav)
                                Tab.SEARCH -> CinemaSearch(nav)
                            }
                        }
                    }
                } else Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f)) {
                        holder.SaveableStateProvider(nav.tab.name) {
                            when (nav.tab) {
                                Tab.HOME -> HomeScreen(nav)
                                Tab.NEWS -> ru.qmods.anixq.mobile.ui.NewsScreen(nav)
                                Tab.CATALOG -> CatalogScreen(nav)
                                Tab.LIBRARY -> LibraryScreen(nav)
                                Tab.SEARCH -> SearchScreen(nav)
                            }
                        }
                    }
                    if (minimized) Spacer(Modifier.height(MiniPlayerHeight))
                    TabBar(nav)
                }
            }
          }
          }
          }
        }
        }
        if (cinema) {
            GlassBackdrop(
                modifier = Modifier.fillMaxSize(),
                active = dockVisible,
                content = routeContent,
                overlay = {
                    if (dockVisible) Box(Modifier.fillMaxSize()) {
                        LiquidNavigation(nav, Modifier.align(Alignment.BottomCenter))
                    }
                },
            )
        } else routeContent()
        nav.playerRoute?.let { route ->
            val playerModifier = if (minimized) {
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
                    .padding(bottom = if (nav.top == null) tabBarHeight else 0.dp)
                    .fillMaxWidth().height(MiniPlayerHeight)
            } else Modifier.fillMaxSize()
            key(route) { PlayerScreen(nav, route, minimized, playerModifier) }
        }
    }
}

/** iOS-style tab bar: icon over a small label, accent for the selected tab. */
@Composable
private fun TabBar(nav: Nav) {
    Column(Modifier.fillMaxWidth().background(Color(0xF2121214)).navigationBarsPadding()) {
        HorizontalDivider(thickness = 0.5.dp, color = Color.White.copy(alpha = 0.12f))
        Row(Modifier.fillMaxWidth().height(TabBarHeight)) {
            Tab.entries.forEach { t ->
                val sel = nav.tab == t
                val c = if (sel) Pal.pink else Pal.muted
                Column(Modifier.weight(1f).fillMaxSize().clickable(remember { MutableInteractionSource() }, null) { nav.tab = t }.padding(top = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(when (t) { Tab.HOME -> Icons.Default.Subscriptions; Tab.CATALOG -> Icons.Default.GridView
                        Tab.NEWS -> Icons.Default.NewReleases; Tab.LIBRARY -> Icons.Default.VideoLibrary; Tab.SEARCH -> Icons.Default.Search }, t.label, Modifier.size(25.dp), tint = c)
                    Text(t.label, fontSize = 10.sp, fontWeight = FontWeight.Medium, color = c)
                }
            }
        }
    }
}
