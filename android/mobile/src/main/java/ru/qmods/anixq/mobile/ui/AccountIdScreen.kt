package ru.qmods.anixq.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import ru.qmods.anixq.tv.data.AnixqId
import ru.qmods.anixq.tv.data.Remote
import ru.qmods.anixq.tv.data.Store

/** Account migration is an explicit action; no provider tokens or password are imported. */
@Composable
internal fun AccountIdLoginScreen(nav:Nav) {
    var mode by remember { mutableStateOf("login") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var recovery by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope=rememberCoroutineScope()
    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()),
        horizontalAlignment=Alignment.CenterHorizontally) {
        TopBar("AnixQ ID",nav::pop)
        Column(Modifier.fillMaxWidth().padding(22.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
            ColoredIcon(Icons.Default.AccountCircle,Pal.purple,56.dp)
            Text(if(mode=="register") "Создайте AnixQ ID" else if(mode=="recover") "Восстановление доступа" else "Один аккаунт на всех устройствах",
                fontWeight=FontWeight.Bold,fontSize=26.sp,color=Pal.text)
            Text("Перенесите историю, закладки, позиции и озвучки из этого профиля. Старые данные не удаляются.",
                color=Pal.muted,fontSize=15.sp)
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Pal.card).padding(16.dp),
                verticalArrangement=Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(username,{username=it.take(40)},enabled=!busy,singleLine=true,label={Text("Имя пользователя")},modifier=Modifier.fillMaxWidth())
                if(mode=="recover") OutlinedTextField(code,{code=it.take(128)},enabled=!busy,singleLine=true,label={Text("Код восстановления")},visualTransformation=PasswordVisualTransformation(),modifier=Modifier.fillMaxWidth())
                OutlinedTextField(password,{password=it.take(256)},enabled=!busy,singleLine=true,label={Text(if(mode=="recover") "Новый пароль" else "Пароль")},visualTransformation=PasswordVisualTransformation(),modifier=Modifier.fillMaxWidth())
                if(mode!="login") Text("Не менее 12 символов. Имя: латиница, цифры, точка, дефис или подчёркивание.",fontSize=13.sp,color=Pal.muted)
                Text("Подключённые AnimeLib, Shikimori и YummyAnime остаются на устройстве. На новом устройстве войдите в них через их обычные способы.",fontSize=13.sp,color=Pal.muted)
                error?.let { Text(it,color=Pal.red,fontSize=13.sp) }
                Button(enabled=!busy && username.isNotBlank() && password.isNotBlank() && (mode!="recover" || code.isNotBlank()),onClick={
                    scope.launch {
                        busy=true; error=null
                        try {
                            val result=AnixqId.login(username,password,register=mode=="register",recovery=code.takeIf { mode=="recover" })
                            recovery=result.recoveryCode
                            if(recovery==null) nav.pop()
                        } catch(e:AnixqId.MigrationFailure) {
                            recovery=e.recoveryCode
                            error="Аккаунт создан, но перенос не завершён. Сохраните код и повторите вход. ${e.message.orEmpty()}"
                        } catch(e:CancellationException) { throw e }
                        catch(e:Exception){ error=e.message ?: "Вход не выполнен" }
                        finally { busy=false; password=""; code="" }
                    }
                },modifier=Modifier.fillMaxWidth()) { Text(if(busy) "Подключаем…" else if(mode=="register") "Создать и перенести данные" else if(mode=="recover") "Восстановить и перенести данные" else "Войти и перенести данные") }
                if(!AnixqId.bound && mode!="register") TextButton(enabled=!busy,onClick={mode="register";error=null}) { Text("Создать аккаунт") }
                if(mode!="recover") TextButton(enabled=!busy,onClick={mode="recover";error=null}) { Text("Восстановить доступ") }
                if(mode!="login") TextButton(enabled=!busy,onClick={mode="login";error=null}) { Text("Уже есть аккаунт") }
            }
        }
    }
    recovery?.let { saved ->
        AlertDialog(onDismissRequest={},title={Text("Сохраните код восстановления")},
            text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                Text("Это единственный способ восстановить аккаунт без пароля. Не передавайте его другим.")
                androidx.compose.foundation.text.selection.SelectionContainer { Text(saved,fontWeight=FontWeight.SemiBold) }
            }},confirmButton={TextButton(onClick={recovery=null;if(AnixqId.active)nav.pop()}) { Text("Сохранено") }})
    }
}

/** Inspect device label first; app links and scans do not approve automatically. */
internal object IdPairFlow {
    var target by mutableStateOf<AnixqId.PairTarget?>(null)
    var error by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
    fun inspect(code:String, scope:CoroutineScope) {
        if(busy)return
        scope.launch {
            busy=true; error=null
            try { target=AnixqId.inspectPair(code) }
            catch(e:CancellationException){throw e}
            catch(e:Exception){error=e.message ?: "Код не найден"}
            finally {busy=false}
        }
    }
    fun confirm(scope:CoroutineScope) {
        val t=target ?: return; target=null
        scope.launch { busy=true; try { AnixqId.confirmPair(t); error="Устройство подключено" }
            catch(e:CancellationException){throw e}
            catch(e:Exception){error=e.message ?: "Не удалось подключить"}
            finally{busy=false} }
    }
}
@Composable
internal fun IdPairApproval() {
    val scope=rememberCoroutineScope()
    val t=IdPairFlow.target ?: return
    AlertDialog(onDismissRequest={IdPairFlow.target=null},title={Text("Подключить устройство?")},
        text={Text("${t.device} · ${t.role}\nКод: ${t.userCode}\nУстройство получит историю и доступ к пульту AnixQ ID. Подключайте только свои устройства.")},
        confirmButton={TextButton(onClick={IdPairFlow.confirm(scope)}){Text("Подтвердить")}},
        dismissButton={TextButton(onClick={IdPairFlow.target=null}){Text("Отмена")}})
}
@Composable
internal fun AccountDevicePicker() {
    if(!AnixqId.active)return
    val devices by Remote.devices.collectAsState()
    val selected by Remote.selectedTarget.collectAsState()
    val list=devices.filter { it.role in setOf("tv","desktop") }
    if(list.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=8.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
        Text("Выберите устройство",fontWeight=FontWeight.SemiBold,color=Pal.text)
        list.forEach { d ->
            OutlinedButton(modifier=Modifier.fillMaxWidth(),onClick={Remote.chooseDevice(d.id)}) {
                Text((if(d.id==selected || (selected==null && list.size==1)) "✓ " else "")+d.name)
            }
        }
    }
}
