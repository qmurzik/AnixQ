package ru.qmods.anixq.tv.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Alignment
import ru.qmods.anixq.tv.ui.glass.TvGlassMaterial
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.qmods.anixq.tv.data.LibAuth
import ru.qmods.anixq.tv.data.Pairing
import ru.qmods.anixq.tv.data.Store

/**
 * Sign-in without an iPhone. Left: the real AnimeLib sign-in page (remote + on-screen keyboard,
 * or VK / Yandex). Right: a QR for any phone or computer — type the login there and this TV signs
 * itself in; AnixQ on iPhone can also hand over everything (incl. sync) from the same page.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun LoginScreen(nav: Nav) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val auth = remember { LibAuth() }
    var status by remember { mutableStateOf("Войдите любым удобным способом") }
    var done by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<Pair<String, String>?>(null) }
    var submitted by remember { mutableStateOf(false) }

    fun success(text: String) {
        if (done) return
        done = true
        status = text
        scope.launch { delay(1800); nav.pop() }
    }

    val web = remember {
        WebView(context).apply {
            setBackgroundColor(android.graphics.Color.WHITE)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.textZoom = 115
            settings.userAgentString = settings.userAgentString.replace("; wv", "")
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            isFocusable = true
            isFocusableInTouchMode = true
        }
    }

    fun inject(view: WebView) {
        val c = pending ?: return
        view.evaluateJavascript(LibAuth.fillScript(c.first, c.second)) { r ->
            if (r?.contains("ok") == true) { pending = null; submitted = true; status = "Данные подставлены. Отметьте «Я не робот» и нажмите «Войти» пультом" }
            else if (!view.url.orEmpty().contains("/auth/login")) view.loadUrl(auth.url)
        }
    }

    fun handle(view: WebView, url: String): Boolean {
        val code = auth.codeFrom(url) ?: return false
        status = "Проверяем аккаунт…"
        view.stopLoading()
        scope.launch {
            val ok = runCatching { auth.finish(code) }.getOrDefault(false)
            if (ok) success("Готово! Вы вошли${Store.libUser?.let { " как $it" } ?: ""}")
            else { status = "Не получилось завершить вход, попробуйте ещё раз"; view.loadUrl(auth.url) }
        }
        return true
    }

    DisposableEffect(web) {
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = handle(view, request.url.toString())
            @Deprecated("API < 24")
            override fun shouldOverrideUrlLoading(view: WebView, url: String) = handle(view, url)
            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) { handle(view, url) }
            override fun onPageFinished(view: WebView, url: String) {
                if (url.contains("/oauth/authorize") && !done) status = "Почти всё: подтвердите доступ кнопкой на странице"
                if (pending != null) inject(view)
                else if (submitted && url.contains("/auth/login")) {
                    submitted = false
                    status = "Сайт не принял вход — проверьте логин и пароль"
                }
            }
        }
        web.loadUrl(auth.url)
        onDispose { web.stopLoading(); web.destroy() }
    }

    val pairing = remember {
        Pairing(
            onDone = { from -> success("Готово — данные получены с $from") },
            onError = { status = it },
            onCredentials = { l, p -> pending = l to p; status = "Получили данные с телефона…"; inject(web); web.requestFocus() },
        )
    }
    val legacyPair = !ru.qmods.anixq.tv.data.AnixqId.bound
    DisposableEffect(pairing,legacyPair) { if(legacyPair) pairing.start(); onDispose { pairing.stop() } }
    LaunchedEffect(Unit) { delay(400); web.requestFocus() }

    BackHandler { if (web.canGoBack() && !done) web.goBack() else nav.pop() }

    if (apertureSystemActive()) {
        ApertureLoginLayout(web, if(legacyPair) pairing.webUrl else "", status, done) {
            if (web.canGoBack() && !done) web.goBack() else nav.pop()
        }
        return
    }

    Row(Modifier.fillMaxSize().background(C.bg).padding(32.dp), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Text("Вход в AnimeLib", fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Text("Пультом прямо здесь — или через VK / Яндекс", fontSize = 15.sp, color = C.muted)
            Spacer(Modifier.height(14.dp))
            Box(Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).background(Color.White)) {
                AndroidView(factory = { web }, modifier = Modifier.fillMaxSize())
            }
        }
        if(legacyPair) Column(Modifier.width(400.dp).fillMaxHeight().padding(top = 8.dp)) {
            Text("Удобнее с телефона", fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(16.dp))
            QrCode(pairing.webUrl, Modifier.size(230.dp))
            Spacer(Modifier.height(18.dp))
            Step2("1", "Наведите камеру любого телефона на код")
            Step2("2", "Введите email и пароль AnimeLib на открывшейся странице")
            Step2("3", "На ТВ отметьте «Я не робот» и нажмите «Войти»")
            Spacer(Modifier.height(10.dp))
            Text("Есть AnixQ на iPhone — на той же странице кнопка «Открыть в AnixQ»: перенесёт ещё и синхронизацию.",
                fontSize = 13.sp, color = C.muted)
            Text("Пароль шифруется ключом из этого QR и расшифровывается только на ТВ.", fontSize = 13.sp, color = C.muted,
                modifier = Modifier.padding(top = 6.dp))
            Spacer(Modifier.weight(1f))
            Text(status, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = if (done) Color(0xFF5BE08F) else C.text)
        }
    }
}

/** Leave the real login WebView completely outside any optical source or capture layer. */
@Composable
private fun ApertureLoginLayout(web: WebView, qrUrl: String, status: String, done: Boolean, onBack: () -> Unit) {
    ApertureSystemBackdrop(Modifier.fillMaxSize()) {
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 54.dp, vertical = 34.dp)) {
        val compact = maxHeight < 580.dp
        val qrSize = if (compact) 156.dp else 206.dp
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(30.dp)) {
            Column(Modifier.weight(1.35f).fillMaxHeight()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    ApertureSystemControl(onClick = onBack, radius = 30.dp) {
                        Text("Назад", fontSize = 17.sp, modifier = Modifier.padding(horizontal = 18.dp, vertical = 11.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text("Вход в AnimeLib", fontSize = 30.sp, fontWeight = FontWeight.SemiBold)
                        Text("Пультом прямо здесь или через VK / Яндекс", fontSize = 16.sp, color = ApertureMuted)
                    }
                }
                Spacer(Modifier.height(14.dp))
                Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Color.White)) {
                    AndroidView(factory = { web }, modifier = Modifier.fillMaxSize())
                }
            }
            if(qrUrl.isNotEmpty()) ApertureTextPanel(Modifier.weight(1f).fillMaxHeight(), radius = 26.dp) {
                Column(Modifier.padding(if (compact) 18.dp else 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Вход с телефона", fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(if (compact) 8.dp else 14.dp))
                    // White quiet zone remains part of the actual QR image.
                    Box(Modifier.background(Color.White, RoundedCornerShape(16.dp)).padding(8.dp)) {
                        QrCode(qrUrl, Modifier.size(qrSize))
                    }
                    Spacer(Modifier.height(if (compact) 8.dp else 16.dp))
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp)) {
                        ApertureLoginStep("1", "Наведите камеру телефона на код", compact)
                        ApertureLoginStep("2", "Введите email и пароль AnimeLib на открывшейся странице", compact)
                        ApertureLoginStep("3", "На ТВ отметьте «Я не робот» и нажмите «Войти»", compact)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("Есть AnixQ на iPhone — кнопка «Открыть в AnixQ» перенесёт ещё и синхронизацию.",
                        fontSize = if (compact) 13.sp else 15.sp, color = ApertureMuted)
                    Text("Пароль шифруется ключом из QR и расшифровывается только на ТВ.",
                        fontSize = if (compact) 13.sp else 15.sp, color = ApertureMuted, modifier = Modifier.padding(top = 5.dp))
                    Spacer(Modifier.weight(1f))
                    Text(status, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                        color = if (done) Color(0xFF76E1AE) else Color.White)
                }
            }
        }
    }
    }
}

@Composable
private fun ApertureLoginStep(n: String, text: String, compact: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
        Text(n, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = ApertureInk,
            modifier = Modifier.background(ApertureSilver, RoundedCornerShape(50)).padding(horizontal = 9.dp, vertical = 3.dp))
        Text(text, fontSize = if (compact) 15.sp else 17.sp, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun Step2(n: String, text: String) {
    Row(Modifier.padding(vertical = 4.dp)) {
        Text(n, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White,
            modifier = Modifier.background(C.pink, RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 1.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, fontSize = 16.sp)
    }
}
