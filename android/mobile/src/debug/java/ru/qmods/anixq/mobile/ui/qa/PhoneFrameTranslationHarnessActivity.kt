package ru.qmods.anixq.mobile.ui.qa

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import ru.qmods.anixq.mobile.ui.AnixTheme
import ru.qmods.anixq.mobile.ui.FrameTranslationResultCard
import ru.qmods.anixq.mobile.ui.Nav
import ru.qmods.anixq.mobile.ui.PlayerModel
import ru.qmods.anixq.mobile.ui.PlayerMoreSheet
import ru.qmods.anixq.mobile.ui.PlayerRoute
import ru.qmods.anixq.tv.data.Store
import ru.qmods.anixq.tv.data.Title
import ru.qmods.anixq.tv.ui.ExoEngine
import ru.qmods.anixq.tv.ui.FrameTranslationController
import java.io.File

/** Debug-only host: actual production phone sheet, controller and result card.
 * The only substitution is generated local media in an isolated blank test profile.
 * No test-only result injection or mock translation endpoint. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PhoneFrameTranslationHarnessActivity : ComponentActivity() {
    private val worker=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    lateinit var engine:ExoEngine
        private set
    lateinit var controller:FrameTranslationController
        private set
    @Volatile var loadError:String?=null
        private set
    @Volatile var ready=false
        private set
    private var moreOpen by mutableStateOf(false)
    private lateinit var fixture:File
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this,"frame-phone-instrumentation")
        // Scratch emulator only: obtain cloud consent through the actual menu in every test.
        getSharedPreferences("frame_ocr_privacy",MODE_PRIVATE).edit().clear().commit()
        fixture=File(cacheDir,"frame-phone-synthetic.mp4")
        assets.open("frame-translation.mp4").use { input -> fixture.outputStream().use { input.copyTo(it) } }
        engine=ExoEngine(this){loadError=it}
        val title=Title(id=-1,slug="frame-phone-synthetic",rusName="Синтетический тест")
        val model=PlayerModel(applicationContext,worker,title,PlayerRoute(title))
        model.exo=engine
        model.native=true
        val nav=Nav()
        controller=FrameTranslationController(applicationContext,worker){}
        setContent {
            AnixTheme {
                val state by controller.state.collectAsState()
                Box(Modifier.fillMaxSize()) {
                    AndroidView(factory={engine.view},modifier=Modifier.fillMaxSize())
                    state.resultText?.let { result ->
                        FrameTranslationResultCard(result,Modifier.align(Alignment.Center).zIndex(20f)
                            .padding(horizontal=16.dp,vertical=8.dp).widthIn(max=520.dp),landscape=true)
                    }
                    Button(onClick={moreOpen=true},modifier=Modifier.align(Alignment.BottomEnd).padding(12.dp)) { Text("Ещё") }
                    if(moreOpen) PlayerMoreSheet(model,nav,false,{},{},{},{},controller){moreOpen=false}
                }
                LaunchedEffect(Unit) {
                    engine.load(fixture.toURI().toString(),1.0,upscale=0,headers=emptyMap())
                    while(true) {
                        if(!ready && engine.firstFrame && engine.exo.playbackState==androidx.media3.common.Player.STATE_READY) {
                            engine.pause() // Keep generated question visible during real menu interactions.
                            ready=true
                            model.message=null
                            model.loading=false
                        }
                        model.buffering=engine.isBuffering
                        model.playing=engine.isPlaying
                        model.pos=engine.position
                        model.dur=engine.duration
                        controller.tick(engine,lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED),
                            ready&&!model.buffering&&!model.failed,model.playing,moreOpen)
                        delay(250)
                    }
                }
            }
        }
    }
    override fun onPause() {
        if(::controller.isInitialized) controller.suspendCapture()
        super.onPause()
    }
    override fun onDestroy() {
        if(::controller.isInitialized) controller.dispose()
        if(::engine.isInitialized) engine.release()
        worker.cancel()
        if(::fixture.isInitialized) fixture.delete()
        super.onDestroy()
    }
}
