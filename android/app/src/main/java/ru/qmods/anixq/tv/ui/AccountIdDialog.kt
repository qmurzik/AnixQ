package ru.qmods.anixq.tv.ui

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.platform.LocalContext
import androidx.tv.material3.Text
import kotlinx.coroutines.CancellationException
import ru.qmods.anixq.tv.data.AnixqId

@Composable
internal fun AccountIdDialog(onClose:()->Unit) {
    var pair by remember { mutableStateOf<AnixqId.PairCode?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableStateOf(0) }
    var done by remember { mutableStateOf(false) }
    val context=LocalContext.current
    LaunchedEffect(attempt) {
        error=null; pair=null
        try {
            val issued=AnixqId.startPair("tv")
            pair=issued
            AnixqId.awaitPair(issued)
            done=true; pair=null
            ru.qmods.anixq.tv.RemoteService.start(context)
        } catch(e:CancellationException){throw e}
        catch(e:Exception){error=e.message ?: "Не удалось подключить";pair=null}
    }
    Dialog(onDismissRequest=onClose) {
        ApertureDialogColumn(Modifier.width(650.dp),radius=22.dp,padding=24.dp) {
            Text("Подключить AnixQ ID",fontSize=27.sp,fontWeight=FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            if(done) Text("Готово! Медиатека перенесена, пульт подключён.",fontSize=20.sp)
            else if (error!=null) Text(error.orEmpty(),fontSize=18.sp,color=C.muted)
            else if (pair==null) Text("Получаем код подключения…",fontSize=20.sp,color=C.muted)
            else pair?.let { code ->
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(18.dp)) {
                    QrCode("anixq://id-pair/${code.userCode}",Modifier.size(180.dp))
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        Text("Войдите в AnixQ ID на телефоне. Отсканируйте QR или введите код в настройках AnixQ ID.",fontSize=18.sp,color=C.muted)
                        Text(code.userCode,fontSize=36.sp,fontWeight=FontWeight.Black)
                        Text("После подтверждения история этого профиля объединится с вашим аккаунтом. Код действует 5 минут.",fontSize=16.sp,color=C.muted)
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                if(error!=null) PillButton("Новый код",primary=true){attempt++}
                PillButton(if(done)"Готово" else "Закрыть",modifier=Modifier.memo("account-id","close",initial=true),onClick=onClose)
            }
        }
    }
}
