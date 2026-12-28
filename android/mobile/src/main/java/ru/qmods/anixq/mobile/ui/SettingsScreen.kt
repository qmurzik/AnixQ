package ru.qmods.anixq.mobile.ui

import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.automirrored.filled.Comment
import androidx.compose.material.icons.filled.Swipe
import androidx.compose.material.icons.filled.SwipeVertical
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SettingsRemote
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.CircularProgressIndicator
import ru.qmods.anixq.mobile.ui.icons.AnixIcon as Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import ru.qmods.anixq.mobile.BuildConfig
import ru.qmods.anixq.mobile.data.PairSender
import ru.qmods.anixq.tv.data.AnixqId
import ru.qmods.anixq.tv.data.Api
import ru.qmods.anixq.tv.data.LibAuth
import ru.qmods.anixq.tv.data.Remote
import ru.qmods.anixq.tv.data.Store
import ru.qmods.anixq.tv.data.Sync
import ru.qmods.anixq.tv.data.UpdateState
import ru.qmods.anixq.tv.data.Updater

/** QR pairing with a TV (scanner in the app or an opened anixq://pair link). */
object PairFlow {
    var message by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
    var windowsApproval by mutableStateOf<PairSender.Target?>(null)
        private set

    fun approveWindows(scope: CoroutineScope, approved: Boolean) {
        val target = windowsApproval ?: return
        windowsApproval = null
        if (approved) start(target, scope)
    }

    fun scan(context: Context, scope: CoroutineScope) {
        val opts = com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions.Builder()
            .setBarcodeFormats(com.google.mlkit.vision.barcode.common.Barcode.FORMAT_QR_CODE).build()
        com.google.mlkit.vision.codescanner.GmsBarcodeScanning.getClient(context, opts).startScan()
            .addOnSuccessListener { b -> b.rawValue?.let { run(it, scope) } }
            .addOnFailureListener { message = "Сканер недоступен (${it.message}). Наведите обычную камеру телефона на QR — ссылка откроет AnixQ." }
    }

    fun run(text: String, scope: CoroutineScope) {
        if (busy) return
        val uri=runCatching { Uri.parse(text) }.getOrNull()
        if (uri?.scheme=="anixq" && uri.host in setOf("pair-id","id-pair")) {
            val code=uri.lastPathSegment ?: return
            IdPairFlow.inspect(code,scope); return
        }
        if(AnixqId.bound) { message="Для AnixQ ID используйте новый код подключения устройства"; return }
        val t = PairSender.parse(text) ?: run { message = "Это не QR-код AnixQ"; return }
        if (t.windows) { windowsApproval = t; return }
        start(t, scope)
    }

    private fun start(t: PairSender.Target, scope: CoroutineScope) {
        busy = true
        message = if (t.windows) "Связываемся с AnixQ на ПК…" else "Связываемся с телевизором…"
        scope.launch {
            message = try {
                when (val r = PairSender.exchange(t, includeYummy = t.windows) {
                    message = if (t.windows) "Ждём подтверждение от ПК…" else "На телевизоре нажмите «Разрешить»"
                }) {
                    PairSender.Outcome.Sent -> "Готово: телевизор получил ваши входы"
                    is PairSender.Outcome.WindowsReceived -> when {
                        r.yummyRejected -> "ПК не подтвердил сессию YummyAnime. Проверьте вход на телефоне."
                        r.what.isEmpty() -> "ПК подключён. Войдите в аккаунты в AnixQ на телефоне и отсканируйте новый QR."
                        else -> "ПК получил входы: ${r.what.joinToString(", ")}"
                    }
                    is PairSender.Outcome.Received -> if (r.what.isEmpty()) "Готово: телевизор подключён" else "Готово: получено с ТВ — ${r.what.joinToString(", ")}"
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                "Не получилось: ${e.message}"
            } finally {
                busy = false
            }
        }
    }
}

@Composable
internal fun WindowsPairApproval() {
    IdPairApproval()
    val scope = rememberCoroutineScope()
    if (PairFlow.windowsApproval == null) return
    androidx.compose.material3.AlertDialog(
        onDismissRequest = { PairFlow.approveWindows(scope, false) },
        title = { Text("Подключить AnixQ на ПК?") },
        text = { Text("Подключённые аккаунты, включая YummyAnime, будут переданы на компьютер с этого QR. Подтверждайте только код на своём ПК.") },
        confirmButton = { androidx.compose.material3.TextButton({ PairFlow.approveWindows(scope, true) }) { Text("Подключить") } },
        dismissButton = { androidx.compose.material3.TextButton({ PairFlow.approveWindows(scope, false) }) { Text("Отмена") } },
    )
}

@Composable
fun SettingsScreen(nav: Nav) {
    var pickCatalog by remember { mutableStateOf(false) }
    if (pickCatalog) androidx.compose.material3.AlertDialog(
        onDismissRequest = { pickCatalog = false },
        title = { Text("Каталог по умолчанию") },
        text = { Column {
            MobileCatalogSources.forEach { (source, label) ->
                androidx.compose.material3.TextButton(onClick = {
                    Store.defaultCatalog = source
                    nav.updateDefaultCatalog(source)
                    pickCatalog = false
                }) { Text(if (nav.defaultCatalog == source) "✓ $label" else label) }
            }
        } },
        confirmButton = { androidx.compose.material3.TextButton({ pickCatalog = false }) { Text("Закрыть") } },
    )
    val authScope = rememberCoroutineScope()
    var authEmail by remember { mutableStateOf("") }
    var authPassword by remember { mutableStateOf("") }
    var personalToken by remember { mutableStateOf("") }
    var authOpen by remember { mutableStateOf(false) }
    var tokenLogin by remember { mutableStateOf(false) }
    var yummyAdvanced by remember { mutableStateOf(false) }
    var authBusy by remember { mutableStateOf(false) }
    var authJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var authMessage by remember { mutableStateOf<String?>(null) }
    fun auth(block: suspend () -> Unit) { if (!authBusy) authJob = authScope.launch {
        authBusy = true
        try { block(); authOpen = false; authMessage = "Готово"; Store.accountChanged() }
        catch(e: kotlinx.coroutines.CancellationException) { throw e }
        catch(e: Exception) { authMessage = e.message ?: "Не удалось войти" }
        finally { authBusy = false; authPassword = ""; personalToken = "" }
    } }
    if (authOpen) androidx.compose.material3.AlertDialog(onDismissRequest = { authJob?.cancel(); authOpen = false; authPassword = ""; personalToken = "" },
        title = { Text("Вход в YummyAnime") }, text = { Column {
            Text("AnixQ настроит доступ API вашего аккаунта автоматически.")
            if (!tokenLogin) {
                androidx.compose.material3.OutlinedTextField(authEmail, { authEmail = it.take(254) }, singleLine = true, label = { Text("Email") })
                androidx.compose.material3.OutlinedTextField(authPassword, { authPassword = it.take(1024) }, singleLine = true, label = { Text("Пароль") }, visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
            } else androidx.compose.material3.OutlinedTextField(personalToken, { personalToken = it.take(4096) }, singleLine = true, label = { Text("Личный токен") }, visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
            androidx.compose.material3.TextButton({ tokenLogin = !tokenLogin; authPassword = ""; personalToken = "" }) { Text(if (tokenLogin) "Войти по email" else "Войти по личному токену") }
            authMessage?.let { Text(it, color = Pal.muted) }
        } }, confirmButton = { androidx.compose.material3.TextButton(enabled = !authBusy, onClick = {
            auth { if (tokenLogin) ru.qmods.anixq.tv.data.sources.YummyAccount.usePersonalToken(personalToken) else ru.qmods.anixq.tv.data.sources.YummyAccount.login(authEmail, authPassword) }
        }) { Text(if (authBusy) "Подключаем аккаунт…" else "Войти") } }, dismissButton = { androidx.compose.material3.TextButton(onClick = { authJob?.cancel(); authOpen = false; authPassword = ""; personalToken = "" }) { Text("Отмена") } })
    var idPairCode by remember { mutableStateOf("") }
    var idPairDialog by remember { mutableStateOf(false) }
    if (idPairDialog) androidx.compose.material3.AlertDialog(onDismissRequest={idPairDialog=false},
        title={Text("Подключить устройство")},text={ androidx.compose.material3.OutlinedTextField(idPairCode,{idPairCode=it.take(32)},singleLine=true,label={Text("Код с ТВ или ПК")}) },
        confirmButton={androidx.compose.material3.TextButton(onClick={idPairDialog=false;IdPairFlow.inspect(idPairCode,authScope);idPairCode=""}) {Text("Проверить код")}},
        dismissButton={androidx.compose.material3.TextButton(onClick={idPairDialog=false}){Text("Отмена")}})
    var yummyConfig by remember { mutableStateOf(false) }
    var yummyToken by remember { mutableStateOf(Store.yummyApplicationToken.orEmpty()) }
    if (yummyConfig) androidx.compose.material3.AlertDialog(onDismissRequest = { yummyConfig = false },
        title = { Text("YummyAnime") }, text = { Column {
            Text("Создайте своё приложение на yummyani.me/dev/applications и введите X-Application.")
            androidx.compose.material3.OutlinedTextField(yummyToken, { yummyToken = it.take(1024) }, singleLine = true, label = { Text("X-Application") })
        } }, confirmButton = { androidx.compose.material3.TextButton({ Store.yummyApplicationToken = yummyToken; yummyConfig = false }) { Text("Сохранить") } },
        dismissButton = { androidx.compose.material3.TextButton({ yummyConfig = false }) { Text("Отмена") } })
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val version by Store.version.collectAsState()
    val status by Sync.status.collectAsState()
    val online by Remote.online.collectAsState()
    val linkedProviders by AnixqId.providers.collectAsState()
    val update by Updater.state.collectAsState()
    val liquid = Looks.interfaceMode == Looks.Interface.CINEMA
    var section by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(if (nav.top == AdvancedSettingsRoute) PrefSection.DEVICES else PrefSection.APPEARANCE)
    }
    fun shows(value: PrefSection) = !liquid || value == section
    // Settings mirror account/provider changes even when the connection is updated externally.
    @Suppress("UNUSED_VARIABLE") val accountRevision = version
    PreferenceFrame(liquid, section, { section = it }, nav::pop) {
        if (shows(PrefSection.APPEARANCE)) AppearanceChoices()
        if (liquid && section == PrefSection.APPEARANCE) PlayerConstructorGroup()
        if (liquid && section == PrefSection.APPEARANCE) GlassQualityGroup()
        if (shows(PrefSection.DEVICES)) Group("YummyAnime", "Войдите в аккаунт — доступ к каталогу и видео настроится автоматически.") {
            GroupRow(if (ru.qmods.anixq.tv.data.sources.YummyAccount.signedIn) "Выйти из YummyAnime" else "Войти в YummyAnime", icon = Icons.Default.AccountCircle, iconColor = Pal.pink) {
                if (ru.qmods.anixq.tv.data.sources.YummyAccount.signedIn) auth { ru.qmods.anixq.tv.data.sources.YummyAccount.logout() } else { tokenLogin = false; authMessage = null; authOpen = true }
            }
            GroupRow("Дополнительно", if (yummyAdvanced) "Скрыть ручные настройки" else "Ручная настройка доступа", Icons.Default.SettingsRemote, Pal.muted) { yummyAdvanced = !yummyAdvanced }
            if (yummyAdvanced) GroupRow("Ключ приложения", "Только если автоматическое подключение недоступно", Icons.Default.Language, Pal.teal) { yummyConfig = true }
            authMessage?.let { Text(it, color = Pal.muted, modifier = Modifier.padding(16.dp)) }
        }

        if (shows(PrefSection.DEVICES) && (AnixqId.configured || AnixqId.bound)) Group("AnixQ ID",
            "Личный аккаунт: история, закладки и пульт. Доступы к внешним сервисам настраиваются отдельно.") {
            if(AnixqId.active) {
                GroupRow(AnixqId.session?.username ?: "", status, Icons.Default.AccountCircle, Pal.purple)
                GroupRow("Синхронизировать сейчас",icon=Icons.Default.Refresh,iconColor=Pal.green){Sync.syncNow()}
                linkedProviders.forEach { provider ->
                    val name=when(provider.provider) { "yummy"->"YummyAnime"; "shikimori"->"Shikimori"; else->"AnimeLib" }
                    GroupRow(name,when {
                        provider.localConnected -> "Подключено на этом устройстве"
                        provider.reauthRequired -> "Войдите в сервис на этом устройстве (ниже)"
                        else -> "Не подключено"
                    },Icons.Default.AccountCircle,Pal.muted)
                }
                GroupRow("Подключить по коду", "Введите код с ТВ или ПК", Icons.Default.QrCodeScanner, Pal.blue){idPairDialog=true}
                GroupRow("Выйти из AnixQ ID","Локальная история сохранится",Icons.AutoMirrored.Filled.Logout,Pal.red) {
                    auth { AnixqId.logout() }
                }
                authMessage?.let { Text(it,color=Pal.muted,modifier=Modifier.padding(14.dp)) }
            } else GroupRow(if(AnixqId.bound) "Войти в AnixQ ID снова" else "Войти или создать аккаунт",
                "Перенести текущую медиатеку",Icons.Default.CloudSync,Pal.blue,chevron=true){nav.push(SyncRoute)}
        }
        if(shows(PrefSection.DEVICES)) IdPairFlow.error?.let { Text(it,color=Pal.muted,modifier=Modifier.padding(12.dp)) }
        if (shows(PrefSection.DEVICES) && !AnixqId.bound) Group("Синхронизация", if (Sync.isOn) null else "Прогресс, закладки и озвучки — общие для телефона, телевизора и iPhone. Хранятся в вашем приватном GitHub Gist.") {
            if (Sync.isOn) {
                GroupRow("GitHub · ${Store.githubLogin ?: "подключено"}", status, Icons.Default.CloudSync, Pal.blue)
                GroupRow("Синхронизировать сейчас", icon = Icons.Default.Refresh, iconColor = Pal.green) { Sync.syncNow() }
                GroupRow("Выйти из GitHub", icon = Icons.AutoMirrored.Filled.Logout, iconColor = Pal.red, titleColor = Pal.red, divider = false) { Sync.signOut(); Remote.stop() }
            } else {
                if (!AnixqId.configured) GroupRow("Войти через GitHub", "Тот же аккаунт, что на ТВ и iPhone", Icons.Default.CloudSync, Pal.blue, chevron = true) { nav.push(SyncRoute) }
                GroupRow("Взять вход с телевизора", "Отсканируйте QR на ТВ: Настройки → «Связать с телефоном»", Icons.Default.QrCodeScanner, Pal.purple, divider = false) {
                    PairFlow.scan(context, scope)
                }
            }
        }
        if (shows(PrefSection.DEVICES)) PairFlow.message?.let { Text(it, color = Pal.gold, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 32.dp, vertical = 6.dp)) }

        if (shows(PrefSection.APPEARANCE)) PersonalSettings(nav)
        if (shows(PrefSection.DEVICES)) Group("Телевизор и компьютер", if(AnixqId.bound) "Войдите на ТВ или ПК в тот же AnixQ ID либо подтвердите новый код." else "На ТВ: Настройки → «Связать с телефоном» и отсканируйте QR. Телефон передаст свои входы или попросит вход с ТВ.") {
            GroupRow("Пульт ТВ", when { !Remote.available -> "Появится после синхронизации"; online -> "На связи"; else -> "Подключаемся…" },
                Icons.Default.SettingsRemote, Pal.pink, chevron = Remote.available) { if (Remote.available) nav.push(RemoteRoute) }
            GroupRow("Подключить ТВ или ПК по QR", icon = Icons.Default.Tv, iconColor = Pal.indigo,
                trailing = { if (PairFlow.busy) CircularProgressIndicator(Modifier.size(18.dp), color = Pal.pink, strokeWidth = 2.dp) }) { PairFlow.scan(context, scope) }
            if (!AnixqId.bound) GroupRow("Пульт Windows", "На ПК включите пульт через интернет и отсканируйте QR",
                Icons.Default.SettingsRemote, Pal.blue) { scanWindowsRemote(context) }
            NearTvRows()
        }

        if (shows(PrefSection.DEVICES)) Group("AnimeLib", if (Store.libToken == null) "Вход нужен для части серий и сохранения отметок на сайте." else null) {
            if (Store.libToken != null) {
                GroupRow(Store.libUser ?: "Вы вошли", "Аккаунт AnimeLib", Icons.Default.AccountCircle, Pal.orange)
                GroupRow("Выйти", icon = Icons.AutoMirrored.Filled.Logout, iconColor = Pal.red, titleColor = Pal.red, divider = false) { Store.setLib(null, null, null, null) }
            } else GroupRow("Войти в AnimeLib", icon = Icons.Default.AccountCircle, iconColor = Pal.orange, chevron = true, divider = false) { nav.push(LibLoginRoute) }
        }

        if (shows(PrefSection.DEVICES)) Group("Shikimori", if (Store.shikiJson == null) "Просмотренные серии отмечаются в вашем профиле Shikimori — на телефоне, ТВ и iPhone." else null) {
            if (Store.shikiJson != null) {
                GroupRow(Store.shikiNickname ?: "Вы вошли", "Аккаунт Shikimori", Icons.Default.AccountCircle, Pal.blue)
                GroupRow("Выйти", icon = Icons.AutoMirrored.Filled.Logout, iconColor = Pal.red, titleColor = Pal.red, divider = false) { Store.setShiki(null) }
            } else GroupRow("Войти в Shikimori", icon = Icons.Default.AccountCircle, iconColor = Pal.blue, chevron = true, divider = false) { nav.push(ShikiLoginRoute) }
        }

        if (shows(PrefSection.PLAY)) Group("Каталог") {
            GroupRow("Каталог по умолчанию", icon = Icons.Default.GridView, iconColor = Pal.blue,
                value = MobileCatalogSources.firstOrNull { it.first == nav.defaultCatalog }?.second, chevron = true) {
                pickCatalog = true
            }
        }
        if (shows(PrefSection.PLAY)) Group("Плеер") {
            ToggleRow("Синхронизировать автопереход, опенинг, автокачество и жест двойного касания", Icons.Default.Swipe, Pal.blue, Store.syncPlayer) { Store.syncPlayer = it }
            ToggleRow("Уведомлять после выхода выбранной озвучки", Icons.Default.Headphones, Pal.teal, Store.waitDub) { Store.waitDub = it }
            ToggleRow("Ждать подтверждённое 1080p для уведомлений", Icons.Default.HighQuality, Pal.blue, Store.waitHD) { Store.waitHD = it }
        }
        if (shows(PrefSection.PLAY)) Group("Воспроизведение") {
            ToggleRow("Пропускать опенинги", Icons.Default.FastForward, Pal.purple, Store.autoSkipOpening) { Store.autoSkipOpening = it }
            ToggleRow("Следующая серия сама", Icons.Default.SkipNext, Pal.green, Store.autoNext) { Store.autoNext = it }
            ToggleRow("Понижать качество при плохой сети", Icons.Default.HighQuality, Pal.blue, Store.automaticQuality) { Store.automaticQuality = it }
            ToggleRow("Субтитры, где есть", Icons.Default.Subtitles, Pal.teal, Store.subtitles) { Store.subtitles = it }
            ToggleRow("Режим марафона", Icons.Default.LocalFireDepartment, Pal.orange, Store.marathon) { Store.marathon = it }
        }
        if (shows(PrefSection.PLAY)) Group("Управление") {
            ToggleRow("Открывать плеер во весь экран", Icons.Default.Fullscreen, Pal.blue, Store.playerFullscreen) { Store.playerFullscreen = it }
            ToggleRow("Пропускать эндинг", Icons.Default.FastForward, Pal.indigo, Store.autoSkipEnding) { Store.autoSkipEnding = it }
            ToggleRow("Жесты яркости и громкости", Icons.Default.SwipeVertical, Pal.blue, Store.gestureLevels) { Store.gestureLevels = it }
            ToggleRow("Перемотка свайпом", Icons.Default.Swipe, Pal.teal, Store.gestureSeek) { Store.gestureSeek = it }
            ToggleRow("Комментарии на видео", Icons.AutoMirrored.Filled.Comment, Pal.purple, Store.danmaku) { Store.danmaku = it }
            ToggleRow("Звук в фоне (экран выключен)", Icons.Default.Headphones, Pal.purple, Store.backgroundAudio) { Store.backgroundAudio = it }
            if (!Store.weakDevice) ToggleRow("Превью скачанных MP4 в истории", Icons.Default.HighQuality, Pal.blue, Store.hoverPreview) { Store.hoverPreview = it }
            ToggleRow("Без спойлеров", Icons.Default.VisibilityOff, Pal.indigo, Store.noSpoilers) { Store.noSpoilers = it }
        }
        if (shows(PrefSection.PLAY)) Group("Сеть и загрузки") {
            ToggleRow("AniLibria — с их сервера", Icons.Default.Language, Pal.teal, Store.libriaDirect) { Store.libriaDirect = it }
            ToggleRow("Скачивать 3 следующие серии без лимита трафика и удалять просмотренные автозагрузки",
                Icons.Default.Download, Pal.green, ru.qmods.anixq.mobile.data.Downloads.smart) {
                ru.qmods.anixq.mobile.data.Downloads.smart = it
            }
            ToggleRow("Готовить серии к вечеру при включённой автозагрузке", Icons.Default.Download, Pal.blue,
                mediaPrefs(context).getBoolean("evening",false)) { mediaPrefs(context).edit().putBoolean("evening",it).apply() }
            ToggleRow("Загрузки без мобильного трафика", Icons.Default.Download, Pal.indigo,
                ru.qmods.anixq.mobile.data.Downloads.unmeteredOnly) { ru.qmods.anixq.mobile.data.Downloads.unmeteredOnly = it }
            GroupRow("Качество загрузок", icon = Icons.Default.Download, iconColor = Pal.indigo, trailing = {
                var dq by remember { mutableStateOf(ru.qmods.anixq.mobile.data.Downloads.quality) }
                Row(Modifier.clip(RoundedCornerShape(9.dp)).background(Pal.cardHi).padding(2.dp)) {
                    listOf(480, 720, 1080).forEach { q ->
                        Text("$q", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (dq == q) Color.Black else Pal.text,
                            modifier = Modifier.clip(RoundedCornerShape(7.dp)).background(if (dq == q) Color.White else Color.Transparent)
                                .clickable { dq = q; ru.qmods.anixq.mobile.data.Downloads.quality = q }.padding(horizontal = 10.dp, vertical = 5.dp))
                    }
                }
            })
            GroupRow("Качество", icon = Icons.Default.HighQuality, iconColor = Pal.blue, divider = false, trailing = {
                Row(Modifier.clip(RoundedCornerShape(9.dp)).background(Pal.cardHi).padding(2.dp)) {
                    listOf(480, 720, 1080).forEach { q ->
                        val sel = Store.preferredQuality == q
                        Text("$q", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (sel) Color.Black else Pal.text,
                            modifier = Modifier.clip(RoundedCornerShape(7.dp)).background(if (sel) Color.White else Color.Transparent)
                                .clickable { Store.preferredQuality = q }.padding(horizontal = 10.dp, vertical = 5.dp))
                    }
                }
            })
        }

        if (shows(PrefSection.APPEARANCE)) Group("Оформление") {
            Column(Modifier.padding(14.dp)) {
                Text("Тема", fontSize = 13.sp, color = Pal.muted)
                Row(Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Looks.Mode.entries.forEach { m -> Capsule(m.title, selected = Looks.mode == m) { Looks.set(m) } }
                }
                Text("Акцент", fontSize = 13.sp, color = Pal.muted, modifier = Modifier.padding(top = 14.dp))
                Row(Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Looks.Accent.entries.filter { it != Looks.Accent.YOU || android.os.Build.VERSION.SDK_INT >= 31 }.forEach { a ->
                        val c = when (a) { Looks.Accent.YOU -> Looks.dynamic ?: a.color; Looks.Accent.DESIGN -> Pal.designAccent; else -> a.color }
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable { Looks.set(a) }) {
                            Box(Modifier.size(34.dp).clip(CircleShape).background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(c, if (a == Looks.Accent.DESIGN) c.copy(alpha=.75f) else a.second)))
                                .border(if (Looks.accent == a) 3.dp else 0.dp, Pal.text, CircleShape))
                            Text(a.title, fontSize = 11.sp, color = Pal.muted, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
            }
        }
        if (shows(PrefSection.APP)) Group("Уведомления и календарь") { CalendarRow() }
        if (shows(PrefSection.APP)) Group("Данные и защита") {
            GroupRow("Блокировка и закрытые папки", icon = Icons.Default.Lock, iconColor = Pal.indigo, chevron = true) { nav.push(LockRoute) }
            GroupRow("Резервная копия", icon = Icons.Default.Backup, iconColor = Pal.blue, chevron = true) { nav.push(BackupRoute) }
            GroupRow("Экспорт и импорт списка (MAL)", icon = Icons.Default.SwapVert, iconColor = Pal.green, chevron = true, divider = false) { nav.push(ListTransferRoute) }
        }
        if (shows(PrefSection.APP)) Group("Помощь") {
            GroupRow("Проверка связи", "Какие серверы доступны из вашей сети", Icons.Default.NetworkCheck, Pal.teal, chevron = true) { nav.push(DiagnosticsRoute) }
            GroupRow("Сообщить о проблеме", icon = Icons.Default.BugReport, iconColor = Pal.red, chevron = true, divider = false) { nav.push(ReportRoute) }
        }
        if (shows(PrefSection.APP)) Group("О приложении") {
            GroupRow("Версия", icon = Icons.Default.Info, iconColor = Pal.faint, value = BuildConfig.VERSION_NAME)
            if (BuildConfig.APPLICATION_ID.endsWith(".liquidpreview")) {
                GroupRow("Тестовая сборка Liquid", "Автообновление выключено; основная версия не затронута", icon = Icons.Default.Info, iconColor = Pal.pink)
            } else GroupRow(when (val u = update) {
                is UpdateState.Available -> "Обновить до ${u.release.name}"
                is UpdateState.Downloading -> "Загрузка ${(u.progress * 100).toInt()}%"
                is UpdateState.Installing -> "Установка…"
                is UpdateState.Checking -> "Проверяем…"
                is UpdateState.UpToDate -> "Последняя версия"
                else -> "Проверить обновления"
            }, (update as? UpdateState.Failed)?.message, Icons.Default.SystemUpdate, Pal.green, titleColor = if (Updater.available != null) Pal.pink else Pal.text) {
                if (Updater.available != null) Updater.install(context) else Updater.check()
            }
            GroupRow("Сайт AnixQ", icon = Icons.Default.Language, iconColor = Pal.blue, chevron = true, divider = false) {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://qmurzik.github.io/AnixQ/"))) }
            }
        }
    }
}

@Composable
private fun ToggleRow(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector, color: Color, value: Boolean, set: (Boolean) -> Unit) {
    var v by remember { mutableStateOf(value) }
    GroupRow(title, icon = icon, iconColor = color, onClick = { v = !v; set(v) }, trailing = {
        Switch(v, { v = it; set(it) }, colors = SwitchDefaults.colors(checkedTrackColor = Pal.green, checkedThumbColor = Color.White,
            uncheckedTrackColor = Pal.cardHi, uncheckedBorderColor = Pal.cardHi, uncheckedThumbColor = Color.White))
    })
}

/** Opens a page in the browser (a Custom Tab), never in another app that claims the link. */
fun openInBrowser(context: Context, url: String) {
    runCatching { CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(context, Uri.parse(url)) }
        .onFailure { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } }
}

/** GitHub sign-in by code (device flow): same account as on the TV and iPhone → one library everywhere. */
@Composable
fun SyncLoginScreen(nav: Nav) {
    if(AnixqId.configured || AnixqId.bound) { AccountIdLoginScreen(nav); return }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val login by Sync.deviceLogin.collectAsState()
    val status by Sync.status.collectAsState()
    val version by Store.version.collectAsState()
    LaunchedEffect(Unit) { if (Sync.deviceLogin.value == null && !Sync.isOn) Sync.signInOnTv() }
    LaunchedEffect(version) { if (Sync.isOn) nav.pop() }
    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        TopBar("Синхронизация", { nav.pop() })
        Box(Modifier.padding(top = 18.dp).size(76.dp).clip(RoundedCornerShape(20.dp)).background(Brush.linearGradient(listOf(Pal.blue, Pal.teal))),
            contentAlignment = Alignment.Center) { Icon(Icons.Default.CloudSync, null, Modifier.size(42.dp), tint = Color.White) }
        Text("Одна библиотека везде", fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp))
        Text("Войдите в тот же GitHub, что на телевизоре и iPhone — прогресс, закладки и озвучки станут общими, а пульт ТВ заработает сам.",
            fontSize = 15.sp, color = Pal.muted, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 28.dp, vertical = 8.dp))

        val l = login
        Column(Modifier.padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Pal.card).padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (l == null) {
                CircularProgressIndicator(color = Pal.pink)
                Text(status, color = Pal.muted, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp))
                if (status.startsWith("Ошибка") || status == "Вход отменён") Text("Попробовать снова", color = Pal.pink, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 10.dp).clickable { Sync.signInOnTv() })
            } else {
                Text("Код для GitHub", fontSize = 13.sp, color = Pal.muted)
                Text(l.first, fontSize = 38.sp, fontWeight = FontWeight.Black, fontFamily = FontFamily.Monospace, letterSpacing = 2.sp,
                    modifier = Modifier.padding(vertical = 10.dp).clip(RoundedCornerShape(12.dp)).background(Pal.cardHi).padding(horizontal = 16.dp, vertical = 6.dp))
                PrimaryButton(Modifier.fillMaxWidth(), onClick = {
                    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("GitHub code", l.first))
                    Toast.makeText(context, "Код скопирован — вставьте его на странице GitHub", Toast.LENGTH_LONG).show()
                    openInBrowser(context, l.second)
                }) { Text("Скопировать код и открыть GitHub", color = Color.White, fontWeight = FontWeight.SemiBold) }
                Column(Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Step("1", "На странице GitHub войдите и вставьте код")
                    Step("2", "Нажмите «Continue», затем «Authorize»")
                    Step("3", "Вернитесь сюда — вход завершится сам")
                }
                Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(14.dp), color = Pal.muted, strokeWidth = 2.dp)
                    Text("  Ждём подтверждения на GitHub…", fontSize = 13.sp, color = Pal.muted)
                }
            }
        }
        Text("или", color = Pal.muted, fontSize = 13.sp)
        Row(Modifier.padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Pal.card).border(0.5.dp, Pal.stroke, RoundedCornerShape(14.dp))
            .pressable { PairFlow.scan(context, scope) }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            ColoredIcon(Icons.Default.QrCodeScanner, Pal.purple, 36.dp)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text("Взять вход с телевизора", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text("На ТВ: Настройки → «Связать с телефоном», отсканируйте QR и разрешите на ТВ", fontSize = 12.5.sp, color = Pal.muted)
            }
        }
        PairFlow.message?.let { Text(it, color = Pal.gold, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp)) }
        Text("Нужен только доступ к приватным заметкам (gist), где хранится ваша библиотека.", fontSize = 12.sp, color = Pal.faint,
            textAlign = TextAlign.Center, modifier = Modifier.padding(24.dp))
    }
}

@Composable
private fun Step(n: String, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(22.dp).clip(CircleShape).background(Pal.pink), contentAlignment = Alignment.Center) {
            Text(n, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }
        Text(text, fontSize = 14.sp, modifier = Modifier.padding(start = 10.dp))
    }
}

/** AnimeLib's own sign-in page; the person presses "Я не робот" and "Войти" themselves. */
@Composable
fun LibLoginScreen(nav: Nav) {
    val scope = rememberCoroutineScope()
    val auth = remember { LibAuth() }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar("Вход в AnimeLib", { nav.pop() }) {
            if (busy) CircularProgressIndicator(Modifier.padding(end = 14.dp).size(18.dp), color = Pal.pink, strokeWidth = 2.dp)
        }
        error?.let { Text(it, color = Pal.gold, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
        AndroidView(factory = { ctx ->
            android.webkit.WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.userAgentString = settings.userAgentString.replace("; wv", "")
                android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                webViewClient = object : android.webkit.WebViewClient() {
                    private fun intercept(view: android.webkit.WebView, url: String): Boolean {
                        val code = auth.codeFrom(url) ?: return false
                        if (busy) return true
                        busy = true; error = null
                        scope.launch {
                            val ok = runCatching { auth.finish(code) }.getOrDefault(false)
                            if (ok) { Api.loadProfile(); nav.pop() }
                            else { busy = false; error = "AnimeLib не принял вход — попробуйте ещё раз"; view.loadUrl(auth.url) }
                        }
                        return true
                    }
                    override fun shouldOverrideUrlLoading(view: android.webkit.WebView, request: android.webkit.WebResourceRequest) =
                        intercept(view, request.url.toString())
                    override fun onPageStarted(view: android.webkit.WebView, url: String, favicon: android.graphics.Bitmap?) {
                        // Some redirects don't go through shouldOverrideUrlLoading.
                        if (auth.codeFrom(url) != null) { view.stopLoading(); intercept(view, url) }
                    }
                }
                loadUrl(auth.url)
            }
        }, modifier = Modifier.fillMaxSize())
    }
}

/** "Досмотреть на ТВ" by Bluetooth and pausing the TV during calls — each asks for its permission when switched on. */
@Composable
private fun NearTvRows() {
    val context = LocalContext.current
    var near by remember { mutableStateOf(Store.nearbyTv) }
    var call by remember { mutableStateOf(Store.callPause) }
    val nearPerms = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()) { r ->
        val ok = r.values.all { it }
        near = ok; Store.nearbyTv = ok; ru.qmods.anixq.mobile.NearTv.sync(context)
        if (!ok) Toast.makeText(context, "Без разрешения «Устройства поблизости» телефон не услышит приставку", Toast.LENGTH_LONG).show()
    }
    val callPerm = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok ->
        call = ok; Store.callPause = ok
        if (!ok) Toast.makeText(context, "Без разрешения телефон не узнает о звонке", Toast.LENGTH_LONG).show()
    }
    fun has(p: String) = context.checkSelfPermission(p) == android.content.pm.PackageManager.PERMISSION_GRANTED

    if (ru.qmods.anixq.tv.data.Nearby.canScan) {
        GroupRow("Досмотреть на ТВ", "Телефон рядом с приставкой — предложит включить серию на телевизоре. По Bluetooth, Wi-Fi не нужен",
            Icons.Default.Bluetooth, Pal.blue, onClick = null, trailing = {
                Switch(near, { on ->
                    if (!on) { near = false; Store.nearbyTv = false; ru.qmods.anixq.mobile.NearTv.sync(context) }
                    else {
                        val need = ru.qmods.anixq.tv.data.Nearby.scanPermissions().toList() +
                            (if (android.os.Build.VERSION.SDK_INT >= 33) listOf(android.Manifest.permission.POST_NOTIFICATIONS) else emptyList())
                        val missing = need.filterNot(::has)
                        if (missing.isEmpty()) { near = true; Store.nearbyTv = true; ru.qmods.anixq.mobile.NearTv.sync(context) }
                        else nearPerms.launch(missing.toTypedArray())
                    }
                }, colors = SwitchDefaults.colors(checkedTrackColor = Pal.green, checkedThumbColor = Color.White,
                    uncheckedTrackColor = Pal.cardHi, uncheckedBorderColor = Pal.cardHi, uncheckedThumbColor = Color.White))
            })
    }
    GroupRow("Пауза на ТВ при звонке", "Серия на телевизоре встанет на паузу, пока вы говорите, и продолжится после",
        Icons.Default.Call, Pal.green, divider = false, onClick = null, trailing = {
            Switch(call, { on ->
                if (!on) { call = false; Store.callPause = false }
                else if (has(android.Manifest.permission.READ_PHONE_STATE)) { call = true; Store.callPause = true }
                else callPerm.launch(android.Manifest.permission.READ_PHONE_STATE)
            }, colors = SwitchDefaults.colors(checkedTrackColor = Pal.green, checkedThumbColor = Color.White,
                uncheckedTrackColor = Pal.cardHi, uncheckedBorderColor = Pal.cardHi, uncheckedThumbColor = Color.White))
        })
}
