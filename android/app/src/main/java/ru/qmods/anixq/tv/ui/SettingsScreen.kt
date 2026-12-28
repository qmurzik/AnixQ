package ru.qmods.anixq.tv.ui
import ru.qmods.anixq.tv.data.Remote

import ru.qmods.anixq.tv.data.playbackSourceLabel
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhoneIphone
import androidx.compose.material.icons.rounded.Sync
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.Dp
import ru.qmods.anixq.tv.ui.glass.TvGlassMaterial
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Text
import ru.qmods.anixq.tv.BuildConfig
import ru.qmods.anixq.tv.data.AnixqId
import ru.qmods.anixq.tv.data.Pairing
import ru.qmods.anixq.tv.data.Store
import ru.qmods.anixq.tv.data.Sync
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SettingsScreen(nav: Nav) {
    val glass = apertureSystemActive()
    val authScope = rememberCoroutineScope()
    var authEmail by remember { mutableStateOf("") }
    var authMessage by remember { mutableStateOf<String?>(null) }
    var authBusy by remember { mutableStateOf(false) }
    var authJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun auth(block: suspend () -> Unit) { if (!authBusy) authJob = authScope.launch {
        authBusy = true
        try { block(); authMessage = "Готово"; Store.accountChanged() }
        catch(e: kotlinx.coroutines.CancellationException) { throw e }
        catch(e: Exception) { authMessage = e.message ?: "Не удалось войти" }
        finally { authBusy = false }
    } }
    val version by Store.version.collectAsState()
    val status by Sync.status.collectAsState()
    val last by Sync.lastSync.collectAsState()
    val linkedProviders by AnixqId.providers.collectAsState()
    val device by Sync.deviceLogin.collectAsState()
    var pairing by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<String?>(null) }
    remember(version) { 0 }

    val page: @Composable () -> Unit = {
    LazyColumn(Modifier.fillMaxSize().testTag("tv-settings-list"), contentPadding = PaddingValues(start = 56.dp, end = 56.dp, bottom = 72.dp), verticalArrangement = Arrangement.spacedBy(if (glass) 24.dp else 14.dp)) {
        item {
            ScreenTitle("Настройки")
            if (glass) Text("Всё для вашего домашнего кинотеатра", color = ApertureMuted, fontSize = 17.sp,
                modifier = Modifier.padding(bottom = 2.dp))
        }
        item { TvInterfaceSettings() }
        item { Section("Каталог") {
            PillButton("По умолчанию · ${playbackSourceLabel(nav.defaultCatalog)}",
                modifier = Modifier.memo("settings", "default-catalog")) { dialog = "defaultCatalog" }
        } }

        item { Section("YummyAnime") {
            Text("Войдите в аккаунт — AnixQ автоматически настроит доступ к каталогу и видео.", color = C.muted)
            if (ru.qmods.anixq.tv.data.sources.YummyAccount.signedIn) PillButton("Выйти из YummyAnime", modifier = Modifier.testTag("tv-settings-yummy-auth")) { auth { ru.qmods.anixq.tv.data.sources.YummyAccount.logout() } }
            else PillButton("Войти в YummyAnime", primary = true, modifier = Modifier.testTag("tv-settings-yummy-auth")) { if (!authBusy) dialog = "yummyEmail" }
            PillButton("Дополнительно", modifier = Modifier.testTag("tv-settings-yummy-advanced")) { if (!authBusy) dialog = "yummyAdvanced" }
            authMessage?.let { Text(it, color = C.muted) }
            if (authBusy) { Text("Подключаем аккаунт…", color = C.muted); PillButton("Отмена") { authJob?.cancel() } }
        } }

        item {
            Section("AnimeLib") {
                Text(Store.libUser?.let { "Аккаунт: $it — плеер без рекламы, отметки серий на сайте" }
                    ?: "Без входа доступен только плеер Kodik (с рекламой). Войти можно пультом или с любого телефона по QR — iPhone не нужен.",
                    fontSize = 18.sp, color = C.muted)
                Spacer(Modifier.height(12.dp))
                if (Store.libToken != null) PillButton("Выйти из AnimeLib") { Store.setLib(null, null, null, null) }
                else PillButton("Войти в AnimeLib", primary = true, modifier = Modifier.memo("settings", "login", initial = true)) { nav.push(LoginRoute) }
            }
        }

        if (AnixqId.configured || AnixqId.bound) item {
            Section("AnixQ ID") {
                Text(if(AnixqId.active) "${AnixqId.session?.username} · $status" else "Единый аккаунт для ваших устройств. История этого профиля объединится с облаком; старые данные не удаляются.",fontSize=18.sp,color=C.muted)
                Spacer(Modifier.height(12.dp))
                linkedProviders.forEach { provider ->
                    val name=when(provider.provider) { "yummy"->"YummyAnime"; "shikimori"->"Shikimori"; else->"AnimeLib" }
                    Text("$name · "+when { provider.localConnected->"подключено";provider.reauthRequired->"войдите на ТВ";else->"не подключено" },fontSize=16.sp,color=C.muted)
                }
                SettingsActions {
                    if(AnixqId.active) {
                        PillButton("Синхронизировать",Icons.Rounded.Sync){Sync.syncNow()}
                        PillButton("Выйти из AnixQ ID"){dialog="idSignout"}
                    } else PillButton("Подключить AnixQ ID",Icons.Rounded.PhoneIphone,primary=true){dialog="idPair"}
                }
            }
        }
        if(!AnixqId.bound) item {
            Section("Синхронизация между устройствами") {
                Text(
                    if (Store.githubToken != null) "Подключено${Store.githubLogin?.let { " · GitHub $it" } ?: ""} · $status" +
                        (if (last > 0) " · ${SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(last))}" else "")
                    else "Нужна, если смотрите ещё на телефоне (iPhone или Android) или втором ТВ: прогресс, история и закладки в вашем приватном GitHub Gist.",
                    fontSize = 18.sp, color = C.muted,
                )
                Spacer(Modifier.height(12.dp))
                SettingsActions {
                    PillButton("Связать с телефоном (AnixQ)", Icons.Rounded.PhoneIphone, primary = Store.githubToken == null && Store.libToken != null,
                        modifier = Modifier.memo("settings", "pair")) { pairing = true }
                    if (Store.githubToken == null && !AnixqId.configured) PillButton("Войти через GitHub на ТВ") { Sync.signInOnTv(); dialog = "device" }
                    else if(Store.githubToken!=null) {
                        PillButton("Синхронизировать", Icons.Rounded.Sync) { Sync.syncNow() }
                        PillButton("Выйти") { dialog = "signout" }
                    }
                }
                if (Remote.available) BeaconRow()
            }
        }

        item {
            Section("Плеер") {
                if (glass) {
                    ApertureSystemControl(onClick = { dialog = "playerConstructor" },
                        modifier = Modifier.fillMaxWidth().memo("settings", "player-constructor")
                            .testTag("tv-player-constructor"), radius = 22.dp) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Конструктор плеера", color = Color.White, fontSize = 21.sp,
                                    fontWeight = FontWeight.SemiBold)
                                Text("Выберите быстрые действия и их порядок", color = ApertureMuted,
                                    fontSize = 16.sp, modifier = Modifier.padding(top = 5.dp))
                            }
                            Text("Настроить ›", color = ApertureSilver, fontSize = 17.sp,
                                fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
                Toggle("Автоматически пропускать опенинг", Store.autoSkipOpening) { Store.autoSkipOpening = it }
                Toggle("Сразу включать следующую серию", Store.autoNext) { Store.autoNext = it }
                Toggle("Понижать качество при длительно нестабильной сети", Store.automaticQuality) { Store.automaticQuality = it }
                Toggle("Режим марафона: без опенингов и эндингов, серии подряд", Store.marathon) { Store.marathon = it }
                Toggle("Без спойлеров: скрывать названия новых серий", Store.noSpoilers) { Store.noSpoilers = it }
                Toggle("Озвучка AniLibria — с их собственного сервера (если серия там есть)", Store.libriaDirect) { Store.libriaDirect = it }
                Toggle("Звуки навигации пультом", Store.navSounds) { Store.navSounds = it }
                Toggle("Видео-превью, когда задерживаешься на тайтле", Store.hoverPreview) { Store.hoverPreview = it }
                Toggle("Заставка через 3 минуты без нажатий", Store.screensaver) { Store.screensaver = it }
                if (version >= 0 && Store.screensaver) Toggle("Видео без звука (первая серия; если нет видео — обложка)", Store.screensaverVideo) { Store.screensaverVideo = it }
                if (glass) AmbientPresetSettings()
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Качество", fontSize = 20.sp, modifier = Modifier.width(260.dp))
                    listOf(1080, 720, 480).forEach { q -> Chip("${q}p", Store.preferredQuality == q) { Store.preferredQuality = q } }
                }
            }
        }

        item {
            Section("Профили") {
                val profiles by ru.qmods.anixq.tv.data.Profiles.list.collectAsState()
                val me by ru.qmods.anixq.tv.data.Profiles.current.collectAsState()
                Text("У каждого своя история, закладки и синхронизация. Сейчас: ${me?.name ?: ""}", fontSize = 18.sp, color = C.muted)
                Spacer(Modifier.height(12.dp))
                SettingsActions {
                    if (profiles.size > 1) PillButton("Сменить профиль") { nav.picking = true }
                    if (profiles.size < 6) PillButton("Добавить профиль") { dialog = "addProfile" }
                    me?.let { PillButton("Переименовать") { dialog = "renameProfile" } }
                    if (me?.id != "main") me?.let { p -> PillButton("Удалить «${p.name}»") { ru.qmods.anixq.tv.data.Profiles.remove(p) } }
                }
            }
        }

        item {
            Section("Пульт с телефона") {
                val online by ru.qmods.anixq.tv.data.Remote.online.collectAsState()
                Text(when {
                    !Sync.isOn -> "Включите синхронизацию выше — и телефон сможет включать серии на этом ТВ и управлять ими из любого места."
                    online -> "Готово: на телефоне откройте серию → «На ТВ» — она включится здесь."
                    else -> "Подключаемся… (нужна синхронизация и интернет)"
                }, fontSize = 18.sp, color = if (online) Color(0xFF5BE08F) else C.muted)
                val ctx = androidx.compose.ui.platform.LocalContext.current
                if (android.os.Build.VERSION.SDK_INT >= 29 && !android.provider.Settings.canDrawOverlays(ctx)) {
                    Spacer(Modifier.height(12.dp))
                    PillButton("Разрешить включать серии, когда AnixQ свёрнут") {
                        runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            android.net.Uri.parse("package:${ctx.packageName}")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    }
                }
            }
        }

        item { Section("Обновления") { UpdateSection() } }

        item {
            Section("Пульт") {
                listOf(
                    "OK" to "пауза · пропустить опенинг · следующая серия (когда показана карточка)",
                    "← →" to "перемотка на 10 с (удерживайте — быстрее)",
                    "↑" to "панель управления",
                    "↓" to "список серий",
                    "Назад" to "скрыть панель, потом выйти",
                    "Долгое OK на «Продолжить»" to "меню: открыть или убрать тайтл",
                ).forEachIndexed { index, (k, v) ->
                    Row(Modifier.fillMaxWidth().testTag("tv-settings-help-$index")
                        .settingsInfoFocus().padding(horizontal = 10.dp, vertical = 8.dp)) {
                        Text(k, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(300.dp))
                        Text(v, fontSize = 18.sp, color = C.muted)
                    }
                }
            }
        }

        item {
            Box(Modifier.fillMaxWidth().testTag("tv-settings-bottom").settingsInfoFocus().padding(10.dp)) {
                Hint("AnixQ TV ${BuildConfig.VERSION_NAME}")
            }
        }
    }
    }
    if (glass) CompositionLocalProvider(LocalSettingsGlass provides true) {
        ApertureSystemBackdrop(Modifier.fillMaxSize()) { page() }
    } else page()

    if(dialog=="idPair") AccountIdDialog(onClose={dialog=null})
    if(dialog=="idSignout") ChoiceDialog("Выйти из AnixQ ID? Локальная история сохранится.",listOf(Choice("Выйти"),Choice("Отмена")),{dialog=null}) {
        if(it==0) auth { AnixqId.logout() }
        dialog=null
    }
    if (glass && dialog == "playerConstructor") PlayerConstructorDialog(onClose = { dialog = null })
    if (pairing) PairDialog { pairing = false }
    if (dialog == "defaultCatalog") ChoiceDialog("Каталог по умолчанию",
        tvCatalogSources.map { Choice(playbackSourceLabel(it), it == nav.defaultCatalog) },
        { dialog = null }) { index ->
        val source = tvCatalogSources[index]
        Store.defaultCatalog = source
        nav.updateDefaultCatalog(source)
        dialog = null
    }
    if (dialog == "yummyAdvanced") ChoiceDialog("Подключение YummyAnime", listOf(Choice("Личный токен", hint = "Вместо входа по паролю"), Choice("Ключ приложения", hint = "Ручная настройка, если автоматическая недоступна")), { dialog = null }) { i ->
        dialog = if (i == 0) "yummyPersonalToken" else "yummyToken"
    }
    if (dialog == "yummyEmail") NameDialog("Email YummyAnime", authEmail, maxLength = 254) { email ->
        if (email == null) dialog = null else { authEmail = email; dialog = "yummyPassword" }
    }
    if (dialog == "yummyPassword") NameDialog("Пароль YummyAnime", "", maxLength = 1024, secret = true) { password ->
        dialog = null; if (password != null) auth { ru.qmods.anixq.tv.data.sources.YummyAccount.login(authEmail, password) }
    }
    if (dialog == "yummyPersonalToken") NameDialog("Ваш токен аккаунта YummyAnime", "", maxLength = 4096, secret = true) { token ->
        dialog = null; if (token != null) auth { ru.qmods.anixq.tv.data.sources.YummyAccount.usePersonalToken(token) }
    }
    if (dialog == "yummyToken") NameDialog("YummyAnime: X-Application", Store.yummyApplicationToken.orEmpty(), maxLength = 1024) { token ->
        dialog = null; if (token != null) Store.yummyApplicationToken = token
    }
    if (dialog == "device") {
        Dialog(onDismissRequest = { dialog = null }) {
            ApertureDialogColumn(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Вход через GitHub", fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(16.dp))
                val d = device
                if (d == null) {
                    Text(if (Store.githubToken != null) "Готово! Синхронизация включена." else "Получаем код…", fontSize = 20.sp, color = C.muted)
                    Spacer(Modifier.height(16.dp))
                    PillButton("Закрыть", modifier = Modifier.memo("device", "close", initial = true)) { dialog = null }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                        QrCode(d.second, Modifier.size(200.dp))
                        Column {
                            Text("1. Откройте ${d.second.removePrefix("https://")}", fontSize = 19.sp)
                            Text("    (или отсканируйте QR)", fontSize = 17.sp, color = C.muted)
                            Spacer(Modifier.height(10.dp))
                            Text("2. Введите код:", fontSize = 19.sp)
                            Text(d.first, fontSize = 40.sp, fontWeight = FontWeight.Black, color = if (glass) ApertureSilver else C.pink, letterSpacing = 4.sp)
                            Spacer(Modifier.height(10.dp))
                            Text("Ждём подтверждения…", fontSize = 17.sp, color = C.muted)
                        }
                    }
                }
            }
        }
    }
    if (dialog == "addProfile") NameDialog("Новый профиль", "") { n -> dialog = null; if (n != null) ru.qmods.anixq.tv.data.Profiles.switchTo(ru.qmods.anixq.tv.data.Profiles.add(n)) }
    if (dialog == "renameProfile") ru.qmods.anixq.tv.data.Profiles.current.value?.let { p ->
        NameDialog("Имя профиля", p.name) { n -> dialog = null; if (!n.isNullOrBlank()) { ru.qmods.anixq.tv.data.Profiles.rename(p, n); ru.qmods.anixq.tv.data.Profiles.current.value = p.copy(name = n) } }
    }
    if (dialog == "signout") ChoiceDialog("Отключить синхронизацию на этом ТВ?", listOf(Choice("Отключить"), Choice("Отмена")), { dialog = null }) {
        if (it == 0) Sync.signOut()
        dialog = null
    }
}

@Composable
private fun PairDialog(onClose: () -> Unit) {
    var state by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var request by remember { mutableStateOf<Pair<String, (Boolean) -> Unit>?>(null) }
    val pairing = remember { Pairing(onDone = { state = it }, onError = { error = it }, onRequest = { from, approve -> request = from to approve }) }
    DisposableEffect(pairing) { pairing.start(); onDispose { pairing.stop() } }
    Dialog(onDismissRequest = onClose) {
        ApertureDialogColumn(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Подключить телефон", fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(18.dp))
            val req = request
            if (req != null && state == null) {
                Text("${req.first} просит вход с этого ТВ", fontSize = 21.sp)
                Text("Телефон получит синхронизацию (GitHub), AnimeLib и Shikimori этого телевизора", fontSize = 17.sp, color = C.muted)
                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    PillButton("Разрешить", primary = true, modifier = Modifier.memo("pairreq", "ok", initial = true)) { request = null; req.second(true) }
                    PillButton("Отклонить", modifier = Modifier.memo("pairreq", "no")) { request = null; req.second(false); onClose() }
                }
            } else if (state != null) {
                Text("Готово — связь с $state установлена", fontSize = 21.sp)
                Text("Синхронизация включится через пару секунд", fontSize = 17.sp, color = C.muted)
                Spacer(Modifier.height(18.dp))
                PillButton("Отлично", primary = true, modifier = Modifier.memo("pairdone", "ok", initial = true)) { onClose() }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                    QrCode(pairing.qrText, Modifier.size(240.dp))
                    Column(Modifier.width(320.dp)) {
                        Step("1", "Наведите камеру телефона на код (iPhone или Android с AnixQ)")
                        Step("2", "Нажмите «Открыть в AnixQ»")
                        Step("3", "Телефон передаст свои входы или попросит вход с этого ТВ")
                        Spacer(Modifier.height(8.dp))
                        Text("Данные шифруются ключом из этого QR — никто, кроме ТВ, их не прочитает.", fontSize = 16.sp, color = C.muted)
                        error?.let { Text(it, fontSize = 17.sp, color = C.pink, modifier = Modifier.padding(top = 8.dp)) }
                    }
                }
                Spacer(Modifier.height(18.dp))
                PillButton("Отмена", modifier = Modifier.memo("pair", "cancel", initial = true)) { onClose() }
            }
        }
    }
}

@Composable
private fun Step(n: String, text: String) {
    val glass = apertureSystemActive()
    Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(n, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White,
            modifier = Modifier.background(if (glass) Color(0xFF536B8F) else C.pink, RoundedCornerShape(50)).padding(horizontal = 9.dp, vertical = 2.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, fontSize = 19.sp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsActions(content: @Composable () -> Unit) {
    if (apertureSystemActive()) FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) { content() }
    else Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { content() }
}

/** Use one quiet, translucent panel material for the whole settings list. Large groups
 * previously crossed the live-sampling size cutoff while their smaller neighbours
 * did not, causing stark jumps in brightness. Interactive lenses still use live optics. */
@Composable
internal fun SettingsGlassPanel(
    modifier: Modifier = Modifier,
    radius: Dp = 26.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    TvGlassMaterial(modifier, radius = radius, optical = false, strong = true, clear = true, chrome = false) {
        Column(Modifier.fillMaxWidth().background(
            Brush.linearGradient(listOf(Color(0x38536C98), Color(0x225C7FAF), Color(0x25C0A08C))),
            RoundedCornerShape(radius)), content = content)
    }
}

/** Focusable, non-clickable informational rows let a D-pad reach the final settings. */
@Composable
private fun Modifier.settingsInfoFocus(): Modifier {
    var focused by remember { mutableStateOf(false) }
    val duration = if (apertureSystemActive()) apertureMotionMillis() else 0
    val rim by animateColorAsState(
        if (focused) ApertureSilver else Color.Transparent,
        tween(duration), label = "settingsInfoFocus",
    )
    return this.onFocusChanged { focused = it.isFocused }
        .border(1.dp, rim, RoundedCornerShape(12.dp)).focusable()
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    if (!apertureSystemActive()) {
        Column(Modifier.fillMaxWidth().background(Color.White.copy(alpha = 0.05f), RoundedCornerShape(18.dp)).padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            content()
        }
        return
    }
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = .14f)))
        Spacer(Modifier.height(20.dp))
        // An open two-column settings index instead of a stack of anonymous cards.
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth >= 900.dp) {
                Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                    Text(title, fontSize = 23.sp, fontWeight = FontWeight.SemiBold, color = Color.White,
                        modifier = Modifier.width(226.dp).padding(top = 5.dp))
                    SettingsGlassPanel(Modifier.weight(1f)) {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
                    }
                }
            } else {
                Column {
                    Text(title, fontSize = 23.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                    Spacer(Modifier.height(12.dp))
                    SettingsGlassPanel { Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() } }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun Toggle(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    // Own state: settings live in SharedPreferences, which Compose doesn't observe.
    var on by remember(label) { mutableStateOf(value) }
    LaunchedEffect(value) { on = value }
    if (apertureSystemActive()) {
        val duration = apertureMotionMillis()
        val travel by animateFloatAsState(if (on) 24f else 0f, tween(duration), label = "settingTogglePosition")
        val track by animateColorAsState(if (on) ApertureSilver else Color(0xFF303A50), tween(duration), label = "settingToggleColor")
        ApertureSystemControl(onClick = { on = !on; onChange(on) }, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
            .semantics { stateDescription = if (on) "Включено" else "Выключено" }, radius = 16.dp) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(label, fontSize = 19.sp, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(20.dp))
                Box(Modifier.width(56.dp).height(32.dp).background(track, CircleShape).padding(4.dp)) {
                    Box(Modifier.offset(x = travel.dp).size(24.dp).background(if (on) ApertureInk else Color.White, CircleShape))
                }
            }
        }
        return
    }
    Focusable(onClick = { on = !on; onChange(on) }, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp), radius = 12.dp, scale = 1.01f,
        container = Color.Transparent) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, fontSize = 20.sp, modifier = Modifier.weight(1f))
            Row(Modifier.width(52.dp).height(30.dp).background(if (on) C.pink else Color.White.copy(alpha = 0.2f), RoundedCornerShape(50)).padding(4.dp),
                horizontalArrangement = if (on) Arrangement.End else Arrangement.Start) {
                androidx.compose.foundation.layout.Box(Modifier.size(22.dp).background(Color.White, RoundedCornerShape(50)))
            }
        }
    }
}

/** Bluetooth beacon status: lets the phone notice it is next to this TV ("Досмотреть на ТВ?"). */
@Composable
private fun BeaconRow() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val state by ru.qmods.anixq.tv.data.Nearby.beacon.collectAsState()
    LaunchedEffect(Unit) { ru.qmods.anixq.tv.data.Nearby.advertise(ctx.applicationContext) }
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ru.qmods.anixq.tv.data.Nearby.advertise(ctx.applicationContext) }
    Spacer(Modifier.height(12.dp))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Bluetooth-метка для телефона: ${state.text}", fontSize = 18.sp,
            color = if (state == ru.qmods.anixq.tv.data.Nearby.Beacon.ON) C.pink else C.muted, modifier = Modifier.weight(1f, fill = false))
        val perm = ru.qmods.anixq.tv.data.Nearby.advertisePermission()
        if (state == ru.qmods.anixq.tv.data.Nearby.Beacon.NO_PERMISSION && perm != null) PillButton("Разрешить") { ask.launch(perm) }
        else if (state == ru.qmods.anixq.tv.data.Nearby.Beacon.BT_OFF || state == ru.qmods.anixq.tv.data.Nearby.Beacon.FAILED)
            PillButton("Повторить") { ru.qmods.anixq.tv.data.Nearby.advertise(ctx.applicationContext) }
    }
}
