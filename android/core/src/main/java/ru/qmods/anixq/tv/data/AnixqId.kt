package ru.qmods.anixq.tv.data

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.math.min

/** Only AnixQ session tokens are persisted, encrypted by this installation's Android Keystore.
 * Provider sessions remain in their existing, independent authorization flows. */
object AnixqId {
    data class Session(val accountId:String, val username:String, val sessionId:String, val expires:Long, internal val token:String) {
        override fun toString() = "AnixQ Session"
    }
    data class PairCode(val deviceCode:String,val userCode:String,val expiresAt:Long,val interval:Long) {
        override fun toString() = userCode
    }
    data class PairTarget(val userCode:String,val device:String,val role:String)
    data class LoginResult(val recoveryCode:String? = null)
    class Failure(val status:Int, message:String) : Exception(message)
    private var prefs: SharedPreferences? = null
    private var profileName = ""
    private var appContext: Context? = null
    @Volatile var session: Session? = null; private set
    val active get() = session != null
    val bound get() = !prefs?.getString("anixqid.account", null).isNullOrBlank()
    val base: HttpUrl? = ru.qmods.anixq.core.BuildConfig.ANIXQ_ID_BASE_URL.toHttpUrlOrNull()?.takeIf {
        it.isHttps && it.username.isEmpty() && it.password.isEmpty() && it.query == null && it.fragment == null && it.encodedPath == "/"
    }
    val configured get() = base != null
    internal val http = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .connectTimeout(12,TimeUnit.SECONDS).readTimeout(20,TimeUnit.SECONDS).pingInterval(20,TimeUnit.SECONDS).build()
    private val alias = "anixq.id.session.v1"
    data class ProviderLink(val provider:String,val configured:Boolean,val localConnected:Boolean,val reauthRequired:Boolean)
    val providers=MutableStateFlow<List<ProviderLink>>(emptyList())
    private val providerScope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private val providerLock=Mutex()
    private val desiredProviders=java.util.concurrent.ConcurrentHashMap<String,Boolean>()
    private val lastReported=java.util.concurrent.ConcurrentHashMap<String,Boolean>()
    @Volatile private var seededSession:String?=null
    @Volatile private var lastProviderRefresh=0L
    private var providerJob:kotlinx.coroutines.Job?=null
    @Synchronized private fun seedProviders(s:Session) {
        if(seededSession==s.sessionId) return
        seededSession=s.sessionId; desiredProviders.clear();lastReported.clear(); lastProviderRefresh=0L
        desiredProviders["animelib"]=Store.libToken!=null && Store.libUserId!=null
        desiredProviders["shikimori"]=(Store.shikiJson?.optInt("userId")?:0)>0
        desiredProviders["yummy"]=ru.qmods.anixq.tv.data.sources.YummyAccount.signedIn
    }
    /** Metadata-only report. Never package external credentials in this request. */
    fun providerChanged(provider:String,connected:Boolean) {
        val s=session ?: return
        seedProviders(s)
        if(desiredProviders.put(provider,connected)!=connected || lastReported[provider]!=connected) refreshProviders(force=true)
    }
    @Synchronized fun refreshProviders(force:Boolean=false) {
        val s=session ?: return
        seedProviders(s)
        if(providerJob?.isActive==true)return
        if(!force && System.currentTimeMillis()-lastProviderRefresh<30_000)return
        lastProviderRefresh=System.currentTimeMillis()
        val profile=profileName
        providerJob=providerScope.launch {
            providerLock.withLock {
                if(!same(s,profile))return@withLock
                try {
                    for((provider,connected) in desiredProviders.entries.toList()) {
                        if(!same(s,profile))return@withLock
                        if(lastReported[provider]==connected)continue
                        call("PUT","/v1/providers/$provider",JSONObject().put("connected",connected),s)
                        if(same(s,profile))lastReported[provider]=connected
                    }
                    val a=call("GET","/v1/providers",s=s).getJSONArray("providers")
                    if(same(s,profile))providers.value=(0 until a.length()).map { i ->
                        val p=a.getJSONObject(i);ProviderLink(p.getString("provider"),p.optBoolean("configured"),
                            p.optBoolean("local_connected"),p.optBoolean("reauth_required"))
                    }
                } catch(e:CancellationException){throw e}
                catch(_:Exception){ /* retry on next normal sync; existing provider remains usable */ }
            }
        }
    }
    @Synchronized private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias,null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    fun init(ctx:Context,name:String,p:SharedPreferences) {
        appContext = ctx.applicationContext; profileName = name; prefs = p
        providerJob?.cancel();providerJob=null
        providers.value=emptyList(); seededSession=null; desiredProviders.clear(); lastReported.clear();lastProviderRefresh=0L
        session = if (!configured) null else runCatching {
            val blob = p.getString("anixqid.session",null) ?: return@runCatching null
            val parts = blob.split(":")
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,Base64.decode(parts[0],Base64.NO_WRAP)))
            c.updateAAD(name.toByteArray())
            parse(JSONObject(String(c.doFinal(Base64.decode(parts[1],Base64.NO_WRAP)),Charsets.UTF_8)))
                .takeIf { it.expires > System.currentTimeMillis()/1000 && it.accountId == p.getString("anixqid.account",null) }
        }.getOrNull()
    }
    private fun parse(json:JSONObject) = Session(json.getString("account_id"),json.getString("username"),json.getString("session_id"),json.getLong("expires"),json.getString("session"))
    internal fun same(s:Session, profile:String) = session == s && profileName == profile
    internal fun profile() = profileName
    private fun save(s:Session) {
        val p = requireNotNull(prefs)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE,key()); c.updateAAD(profileName.toByteArray())
        val bytes = JSONObject().put("account_id",s.accountId).put("username",s.username).put("session_id",s.sessionId)
            .put("expires",s.expires).put("session",s.token).toString().toByteArray()
        val enc = Base64.encodeToString(c.iv,Base64.NO_WRAP)+":"+Base64.encodeToString(c.doFinal(bytes),Base64.NO_WRAP)
        check(p.edit().putString("anixqid.account",s.accountId).putString("anixqid.session",enc).commit()) { "Не удалось сохранить сессию" }
        session=s; Store.accountChanged(); refreshProviders()
    }
    internal fun url(path:String):HttpUrl {
        val b = base ?: throw IllegalStateException("Сервер AnixQ пока не настроен")
        return b.newBuilder().encodedPath(path).build()
    }
    internal suspend fun call(method:String,path:String,body:JSONObject?=null,s:Session?=null):JSONObject = withContext(Dispatchers.IO) {
        val b = Request.Builder().url(url(path)).header("Accept","application/json")
        s?.let { b.header("Authorization","Bearer ${it.token}") }
        val rb = body?.toString()?.toRequestBody("application/json".toMediaType())
        b.method(method,rb)
        http.newCall(b.build()).execute().use { r ->
            if (!r.isSuccessful) throw Failure(r.code, when(r.code) {
                401 -> "Вход не выполнен или сессия истекла"
                409 -> "Имя занято или данные изменены"
                429 -> "Слишком много запросов; попробуйте позже"
                410 -> "Код истёк"
                503 -> "Сервис временно недоступен"
                else -> "Ошибка подключения (${r.code})"
            })
            r.headers.getDate("Date")?.let { Sync.serverClockOffset=(it.time-System.currentTimeMillis())/1000.0 }
            JSONObject(r.body?.string().orEmpty())
        }
    }
    private fun device() = (Store.deviceName + " · " + android.os.Build.MODEL).take(80)
    suspend fun login(username:String,password:String,register:Boolean=false,recovery:String?=null):LoginResult {
        val profile = profileName
        if (register && bound) error("Создайте отдельный локальный профиль для нового аккаунта")
        val path = if (recovery != null) "recover" else if (register) "register" else "login"
        val body = JSONObject().put("username",username.trim()).put("password",password).put("device",device())
        recovery?.let { body.put("recovery_code",it.trim()) }
        val response=call("POST","/v1/$path",body)
        val candidate=parse(response)
        val recoveryCode=response.optString("recovery_code").takeIf { it.isNotBlank() }
        try {
            check(profileName==profile) { "Профиль изменился" }
            Sync.activateAccount(candidate,profile)
        } catch (e:Exception) {
            if(session!=candidate) runCatching { withContext(kotlinx.coroutines.NonCancellable) { call("POST","/v1/logout",JSONObject(),candidate) } }
            // Keep recovery code visible if a new account was successfully created but migration failed.
            // User can sign in using the same chosen credentials and safely retry.
            if (e is CancellationException) throw e
            if (recoveryCode != null) throw MigrationFailure(recoveryCode,e.message ?: "Перенос не завершён")
            throw e
        }
        return LoginResult(recoveryCode)
    }
    class MigrationFailure(val recoveryCode:String, message:String):Exception(message)
    suspend fun startPair(role:String="tv"):PairCode {
        val response=call("POST","/v1/pair/init",JSONObject().put("device",device()).put("role",role))
        return PairCode(response.getString("device_code"),response.getString("user_code"),
            System.currentTimeMillis()+response.getLong("expires_in")*1000,response.optLong("interval",3).coerceIn(3,15))
    }
    suspend fun awaitPair(code:PairCode) {
        val profile=profileName
        while (System.currentTimeMillis()<code.expiresAt) {
            delay(code.interval*1000)
            check(profileName==profile) { "Профиль изменился" }
            val result=call("POST","/v1/pair/poll",JSONObject().put("device_code",code.deviceCode))
            if (result.optString("status") == "approved") {
                Sync.activateAccount(parse(result),profile)
                return
            }
        }
        throw Failure(410,"Код истёк")
    }
    suspend fun inspectPair(code:String):PairTarget {
        val current=session ?: error("Войдите в AnixQ ID")
        val c=code.trim().uppercase()
        val result=call("POST","/v1/pair/inspect",JSONObject().put("user_code",c),current)
        check(session == current) { "Профиль изменился" }
        return PairTarget(c,result.getString("device"),result.getString("role"))
    }
    suspend fun confirmPair(target:PairTarget) {
        val current=session ?: error("Войдите в AnixQ ID")
        call("POST","/v1/pair/confirm",JSONObject().put("user_code",target.userCode),current)
    }
    /** Caller holds Sync's single transport mutex; no legacy upload can race migration. */
    internal suspend fun migrate(candidate:Session,profile:String) {
        check(profileName==profile && !active) { "Профиль изменился" }
        check(prefs?.getString("anixqid.account",null)?.let { it==candidate.accountId } != false) {
            "Этот профиль уже связан с другим аккаунтом AnixQ ID. Создайте новый профиль."
        }
        withContext(Dispatchers.Main) {
            check(profileName==profile)
            val p=requireNotNull(prefs)
            if (!p.contains("anixqid.preMigration")) {
                check(p.edit().putString("anixqid.preMigration",Store.exportSync().toString()).commit()) { "Не удалось создать резервную копию" }
            }
        }
        exchange(candidate,profile,activating=true)
    }
    internal suspend fun sync(current:Session,profile:String):Unit = exchange(current,profile,activating=false)
    private suspend fun exchange(s:Session,profile:String,activating:Boolean) {
        repeat(4) {
            val cloud=call("GET","/v1/library",s=s)
            val revision=cloud.getInt("revision"); val remote=cloud.getJSONObject("document")
            val local=withContext(Dispatchers.Main) {
                check(profileName==profile && (activating || same(s,profile))) { "Профиль изменился" }
                AccountLibrary.clean(Store.exportSync())
            }
            val merged=AccountLibrary.merge(remote,local)
            val result=if (AccountLibrary.canonical(merged)==AccountLibrary.canonical(AccountLibrary.clean(remote))) merged else try {
                call("PUT","/v1/library",JSONObject().put("revision",revision).put("document",merged),s).getJSONObject("document")
            } catch(e:Failure) {
                if(e.status==409) { delay(120); return@repeat }; throw e
            }
            withContext(Dispatchers.Main) {
                check(profileName==profile && (activating || same(s,profile))) { "Профиль изменился" }
                val changedDuring=AccountLibrary.canonical(AccountLibrary.clean(Store.exportSync()))!=AccountLibrary.canonical(local)
                if (activating) save(s)
                Store.importSync(result)
                Store.dirty=changedDuring
                if(changedDuring) Sync.changed()
            }
            return
        }
        error("Данные изменяются на другом устройстве. Повторите синхронизацию.")
    }
    internal fun expired(s:Session) {
        if(session!=s)return
        session=null; providers.value=emptyList(); seededSession=null
        prefs?.edit()?.remove("anixqid.session")?.commit()
        Store.accountChanged()
    }
    suspend fun logout() {
        val current=session ?: return
        // Revoke on server before forgetting the only handle; a failure preserves the session for retry.
        call("POST","/v1/logout",JSONObject(),current)
        withContext(Dispatchers.Main) {
            if(session==current) {
                Sync.stopLoop()
                Room.leave(silently=true)
                expired(current)
                Remote.restart()
                Sync.status.value="Выключено"
            }
        }
    }
}
