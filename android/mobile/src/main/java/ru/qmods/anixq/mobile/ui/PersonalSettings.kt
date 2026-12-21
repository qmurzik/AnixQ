package ru.qmods.anixq.mobile.ui

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.input.pointer.pointerInput
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import ru.qmods.anixq.tv.data.Profiles
import ru.qmods.anixq.tv.data.CatalogQuery
import ru.qmods.anixq.tv.data.Store

internal val shelfLabels = linkedMapOf("updated" to "Новые серии", "ongoing" to "Онгоинги",
    "popular" to "Популярное", "top" to "Высокий рейтинг", "newest" to "Новинки")

@Composable
internal fun homeOrder(): List<String> {
    val context = LocalContext.current
    val current by Profiles.current.collectAsState()
    return remember(current) {
        val saved = context.getSharedPreferences("shelves", 0).getString(current?.id, "").orEmpty()
        (saved.split(',').filter { it in shelfLabels } + shelfLabels.keys).distinct()
    }
}

@Composable
internal fun RecentTitles(nav: Nav) {
    PulseBar(nav)
    if (nav.recentTitles.isEmpty()) return
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(nav.recentTitles, key = { it.slug }) { title ->
            SuggestionChip(onClick = { nav.open(title) }, label = {
                Text(title.title, Modifier.widthIn(max = 200.dp), maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, color = Pal.text)
            })
        }
    }
}

@Composable
internal fun PersonalSettings(nav: Nav) {
    val context = LocalContext.current
    val current by Profiles.current.collectAsState()
    val profiles by Profiles.list.collectAsState()
    var profileDialog by remember { mutableStateOf(false) }
    var orderDialog by remember { mutableStateOf(false) }
    val initial = homeOrder()
    var order by remember(current) { mutableStateOf(initial) }
    val revision by Store.version.collectAsState()
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        TextButton({ profileDialog = true }, enabled = nav.playerRoute == null) {
            Text("Профиль · ${current?.name.orEmpty()}")
        }
        TextButton({ orderDialog = true }) { Text("Порядок разделов главной") }
        if (remember(revision) { Store.canUndoRemoval }) {
            TextButton({ Store.undoRemoval() }) { Text("Отменить последнее удаление из истории") }
        }
    }
    if (orderDialog) AlertDialog(
        onDismissRequest = { orderDialog = false },
        title = { Text("Разделы главной") },
        text = {
            Column {
                order.forEachIndexed { index, key ->
                    androidx.compose.runtime.key(key) {
                    Row(Modifier.height(52.dp).pointerInput(key) {
                        var dy = 0f
                        val step = 52.dp.toPx()
                        detectDragGesturesAfterLongPress(onDragStart = { dy = 0f }) { change, delta ->
                            change.consume()
                            dy += delta.y
                            if (kotlin.math.abs(dy) >= step) {
                                val from = order.indexOf(key)
                                val to = (from + if (dy > 0) 1 else -1).coerceIn(order.indices)
                                dy = 0f
                                if (from != to) {
                                    order = order.toMutableList().apply { add(to, removeAt(from)) }
                                    context.getSharedPreferences("shelves", 0).edit().putString(current?.id, order.joinToString(",")).apply()
                                }
                            }
                        }
                    }, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text(shelfLabels.getValue(key), Modifier.weight(1f))
                        TextButton(enabled = index > 0, onClick = {
                            order = order.toMutableList().apply { add(index - 1, removeAt(index)) }
                            context.getSharedPreferences("shelves", 0).edit().putString(current?.id, order.joinToString(",")).apply()
                        }) { Text("Выше") }
                    }
                    }
                }
            }
        },
        confirmButton = { TextButton({ orderDialog = false }) { Text("Готово") } }
    )
    if (profileDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { profileDialog = false },
            title = { Text("Профили") },
            text = {
                Column {
                    Text("История, аккаунты и закладки у каждого свои. Загруженные файлы общие.")
                    profiles.forEach { profile ->
                        TextButton(enabled = current != profile, onClick = {
                            profileDialog = false
                            nav.recentTitles.clear()
                            nav.stack.clear()
                            nav.searchText = ""
                            nav.searchResult = null
                            nav.sharedFrame = null
                            Profiles.switchTo(profile)
                            nav.updateDefaultCatalog(Store.defaultCatalog)
                            nav.catalogQuery = CatalogQuery(source = Store.defaultCatalog)
                            nav.searchSource = Store.defaultCatalog
                            ru.qmods.anixq.tv.ui.SoundMode.load()
                            nav.tab = Tab.HOME
                            ru.qmods.anixq.mobile.ContinueWidget.refresh(context)
                        }) { Text(profile.name) }
                    }
                    if (profiles.size < 6) OutlinedTextField(name, { name = it.take(24) },
                        singleLine = true, label = { Text("Новый профиль") })
                }
            },
            confirmButton = {
                TextButton(enabled = profiles.size < 6 && name.isNotBlank() && profiles.none { it.name == name.trim() },
                    onClick = { Profiles.add(name); name = "" }) { Text("Добавить") }
            },
            dismissButton = { TextButton({ profileDialog = false }) { Text("Закрыть") } })
    }
}

internal fun scanWindowsRemote(context: Context) {
    val scanner = com.google.mlkit.vision.codescanner.GmsBarcodeScanning.getClient(context)
    scanner.startScan().addOnSuccessListener { barcode ->
        val address = barcode.rawValue.orEmpty()
        val pattern = Regex("https://qmurzik[.]github[.]io/AnixQ/remote/#c=[0-9a-f]{32}&k=[A-Za-z0-9_-]{43}")
        if (pattern.matches(address)) {
            val view = android.webkit.WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                webViewClient = object : android.webkit.WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: android.webkit.WebView, request: android.webkit.WebResourceRequest) = true
                }
                loadUrl(address)
            }
            android.app.AlertDialog.Builder(context).setView(view).setNegativeButton("Закрыть", null)
                .setOnDismissListener { view.stopLoading(); view.destroy() }.show()
        } else Toast.makeText(context, "Откройте QR интернет-пульта в AnixQ на ПК", Toast.LENGTH_LONG).show()
    }.addOnFailureListener { Toast.makeText(context, "Не удалось открыть сканер", Toast.LENGTH_SHORT).show() }
}

@Composable
internal fun posterTone(url: String?, strength:Float=.22f): androidx.compose.ui.graphics.Color {
    val context = LocalContext.current
    val fallback = Pal.bg
    return produceState(fallback, url, fallback) {
        value = fallback
        if (!url.isNullOrBlank()) {
            val request = coil.request.ImageRequest.Builder(context).data(url).size(32,32).allowHardware(false).build()
            val bitmap = (coil.Coil.imageLoader(context).execute(request).drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap
                ?: return@produceState
            var best = 0
            var score = -1
            for (x in 0 until bitmap.width step maxOf(1,bitmap.width/20)) {
                for (y in 0 until bitmap.height step maxOf(1,bitmap.height/20)) {
                    val pixel = bitmap.getPixel(x,y)
                    val r = android.graphics.Color.red(pixel)
                    val g = android.graphics.Color.green(pixel)
                    val b = android.graphics.Color.blue(pixel)
                    val saturation = maxOf(r,g,b) - minOf(r,g,b)
                    if (saturation > score) { best = pixel; score = saturation }
                }
            }
            value = androidx.compose.ui.graphics.lerp(fallback, androidx.compose.ui.graphics.Color(best), strength)
        }
    }.value
}

@Composable
internal fun ExpectedDubs(nav: Nav) {
    val context = LocalContext.current
    val current by Profiles.current.collectAsState()
    val revision by Store.version.collectAsState()
    val waiting = remember(current, revision) {
        val prefs = context.getSharedPreferences("episodes-known",0)
        val titles = Store.titles(ru.qmods.anixq.tv.data.Bookmark.WATCHING) +
            ru.qmods.anixq.mobile.data.PlaybackHistory.entries().map { it.title }
        titles.distinctBy { it.id }.mapNotNull { t ->
            val number = prefs.getString("waiting:${current?.id}:t${t.id}",null) ?: return@mapNotNull null
            val voice = Store.lastEntry(t)?.teamName?.takeIf { Store.waitDub && Store.hasPlaybackChoice(t) }
            val filters = listOfNotNull(voice, "1080p".takeIf { Store.waitHD }).joinToString(" · ")
            if (filters.isBlank()) null else t to "Ждём $filters · ${t.title} · серия $number"
        }
    }
    if (waiting.isNotEmpty()) LazyRow(contentPadding = PaddingValues(horizontal = 16.dp)) {
        items(waiting) { (title, label) ->
            TextButton({ nav.open(title) }) { Text(label, color = Pal.pink) }
        }
    }
}
