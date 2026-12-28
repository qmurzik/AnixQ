package ru.qmods.anixq.tv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.remember
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import coil.Coil
import ru.qmods.anixq.tv.data.Api
import ru.qmods.anixq.tv.data.Images
import ru.qmods.anixq.tv.data.Store
import ru.qmods.anixq.tv.data.Sync
import ru.qmods.anixq.tv.data.Remote
import ru.qmods.anixq.tv.data.Updater
import ru.qmods.anixq.tv.ui.AnixTheme
import ru.qmods.anixq.tv.ui.App
import ru.qmods.anixq.tv.ui.Nav
import ru.qmods.anixq.tv.ui.LoginRoute
import ru.qmods.anixq.tv.ui.Tab
import ru.qmods.anixq.tv.data.Title

class MainActivity : ComponentActivity() {
    internal var playerBackHandler: (() -> Boolean)? = null
    private val playerBackPress = PlayerBackPress()
    private val remoteConfirmPress = RemoteConfirmPress()

    internal fun markConfirmLongClick() { remoteConfirmPress.markLongClick() }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if ((event.keyCode == android.view.KeyEvent.KEYCODE_DPAD_CENTER ||
            event.keyCode == android.view.KeyEvent.KEYCODE_ENTER ||
            event.keyCode == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER ||
            event.keyCode == android.view.KeyEvent.KEYCODE_BUTTON_A) &&
            (event.action == android.view.KeyEvent.ACTION_DOWN || event.action == android.view.KeyEvent.ACTION_UP) &&
            remoteConfirmPress.dispatch(event.deviceId, event.keyCode, event.downTime,
                event.action == android.view.KeyEvent.ACTION_DOWN, event.repeatCount)) return true
        if (event.keyCode == android.view.KeyEvent.KEYCODE_BACK &&
            (event.action == android.view.KeyEvent.ACTION_DOWN || event.action == android.view.KeyEvent.ACTION_UP) &&
            playerBackPress.dispatch(event.downTime, event.action == android.view.KeyEvent.ACTION_DOWN, event.repeatCount) { playerBackHandler?.invoke() == true }) return true
        return super.dispatchKeyEvent(event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Updater.versionCode = BuildConfig.VERSION_CODE
        Updater.initTv(applicationContext)
        ru.qmods.anixq.tv.ui.TvAppearance.init(applicationContext)
        ru.qmods.anixq.tv.ui.SaverFrames.init(applicationContext)
        Store.init(applicationContext)
        Api.diskDir = cacheDir
        ru.qmods.anixq.tv.data.Crashes.install(applicationContext, "AnixQ TV", BuildConfig.VERSION_NAME)
        ru.qmods.anixq.tv.data.WatchNext.init(applicationContext)
        Coil.setImageLoader(Images.loader(applicationContext))
        if (Store.libToken != null) lifecycleScope.launch { Api.loadProfile() }
        setContent {
            val nav = remember { Nav(Store.defaultCatalog).also { applyLaunchExtras(it); this.nav = it } }
            androidx.compose.runtime.DisposableEffect(nav) {
                Remote.navigator = { m -> nav.playFromPhone(m) }
                Remote.searchHandler = { q ->
                    ru.qmods.anixq.tv.ui.SearchRequest.pending = q
                    nav.stack.clear(); nav.tab = Tab.SEARCH
                }
                onDispose { Remote.navigator = null; Remote.searchHandler = null }
            }
            AnixTheme { App(nav) }
        }
    }

    private var nav: Nav? = null

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra("rc_play")?.let { runCatching { nav?.playFromPhone(org.json.JSONObject(it)) } }
        nav?.let { handleSearch(intent, it) }
    }

    private fun handleSearch(i: android.content.Intent, nav: Nav): Boolean {
        val q = i.getStringExtra(android.app.SearchManager.QUERY)?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        if (i.action != android.content.Intent.ACTION_SEARCH && i.action != "android.media.action.MEDIA_PLAY_FROM_SEARCH") return false
        ru.qmods.anixq.tv.ui.SearchRequest.pending = q
        ru.qmods.anixq.tv.ui.SearchRequest.playFirst = i.action == "android.media.action.MEDIA_PLAY_FROM_SEARCH"
        nav.stack.clear(); nav.tab = Tab.SEARCH
        return true
    }

    /** Used by CI screenshots: `-e tab 1`, `-e slug <slug>`, `--ez play true`. */
    private fun applyLaunchExtras(nav: Nav) {
        val i = intent ?: return
        i.getStringExtra("ui")?.let { value ->
            when (value.lowercase()) {
                "classic" -> ru.qmods.anixq.tv.ui.TvAppearance.select(ru.qmods.anixq.tv.ui.TvAppearance.Mode.CLASSIC)
                "panorama" -> ru.qmods.anixq.tv.ui.TvAppearance.select(ru.qmods.anixq.tv.ui.TvAppearance.Mode.PANORAMA)
                "neon" -> ru.qmods.anixq.tv.ui.TvAppearance.select(ru.qmods.anixq.tv.ui.TvAppearance.Mode.NEON)
                "glass", "crystal" -> ru.qmods.anixq.tv.ui.TvAppearance.select(ru.qmods.anixq.tv.ui.TvAppearance.Mode.GLASS)
            }
        }
        i.getStringExtra("motion")?.let { value ->
            runCatching { ru.qmods.anixq.tv.ui.TvAppearance.Motion.valueOf(value.uppercase()) }.getOrNull()
                ?.let(ru.qmods.anixq.tv.ui.TvAppearance::chooseMotion)
        }
        i.getStringExtra("glass")?.let { value ->
            runCatching { ru.qmods.anixq.tv.ui.TvAppearance.GlassQuality.valueOf(value.uppercase()) }.getOrNull()
                ?.let(ru.qmods.anixq.tv.ui.TvAppearance::chooseGlassQuality)
        }
        android.util.Log.i("AnixQ", "TV ui=${ru.qmods.anixq.tv.ui.TvAppearance.mode.value}; motion=${ru.qmods.anixq.tv.ui.TvAppearance.motion.value}; weakDevice=${Store.weakDevice}")
        i.getStringExtra("rc_play")?.let { runCatching { nav.playFromPhone(org.json.JSONObject(it)) }; return }
        if (handleSearch(i, nav)) return
        i.getStringExtra("tab")?.toIntOrNull()?.let { nav.tab = Tab.entries.getOrElse(it) { Tab.HOME } }
        if (i.getStringExtra("login") != null) { nav.push(LoginRoute); return }
        val slug = i.getStringExtra("slug") ?: return
        val t = Title(id = ru.qmods.anixq.tv.data.sources.SourceIds.localTitleId(slug), slug = slug)
        if (i.getBooleanExtra("play", false)) nav.play(t, null) else nav.open(t)
    }

    override fun onStart() {
        super.onStart()
        Sync.start()
        Sync.syncNow()
        ru.qmods.anixq.tv.data.Crashes.upload()
        Remote.start(applicationContext)
        RemoteService.start(applicationContext)
        ru.qmods.anixq.tv.data.Nearby.advertise(applicationContext)
        Updater.checkSometimes()
        // Google TV "Продолжить просмотр": also what was watched on the phone / iPhone.
        lifecycleScope.launch { kotlinx.coroutines.delay(15_000); ru.qmods.anixq.tv.data.WatchNext.refreshFromLibrary() }
    }

    override fun onStop() {
        super.onStop()
        Sync.flush()
    }
}

/** Keep one physical remote Back press together even when its target changes focus. */
internal class PlayerBackPress {
    private var consumedDownTime: Long? = null
    fun dispatch(downTime: Long, down: Boolean, repeats: Int, handle: () -> Boolean): Boolean {
        if (!down) return (consumedDownTime == downTime).also { consumedDownTime = null }
        if (consumedDownTime == downTime) return true
        consumedDownTime = null
        if (repeats != 0 || !handle()) return false
        consumedDownTime = downTime
        return true
    }
}

/** Carry a navigation-triggering long OK press across Compose's screen/focus replacement.
 * No debounce: only the captured physical event identity (device, key and downTime) is swallowed.
 */
internal class RemoteConfirmPress {
    private data class Press(val device: Int, val key: Int, val time: Long)
    private var held: Press? = null
    private var consumed: Press? = null

    fun markLongClick() { held?.let { consumed = it } }

    fun dispatch(device: Int, key: Int, downTime: Long, down: Boolean, repeats: Int): Boolean {
        val press = Press(device, key, downTime)
        if (down) {
            if (repeats == 0) held = press
            return press == consumed
        }
        if (held == press) held = null
        if (consumed != press) return false
        consumed = null
        return true
    }
}
