package ru.qmods.anixq.mobile.ui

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
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text(shelfLabels.getValue(key), Modifier.weight(1f))
                        TextButton(enabled = index > 0, onClick = {
                            order = order.toMutableList().apply { add(index - 1, removeAt(index)) }
                            context.getSharedPreferences("shelves", 0).edit().putString(current?.id, order.joinToString(",")).apply()
                        }) { Text("Выше") }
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
                            Profiles.switchTo(profile)
                            nav.updateDefaultCatalog(Store.defaultCatalog)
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
