import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import QtQuick.Dialogs
import AnixQ.Native
import "PlaybackChoices.js" as PlaybackChoices

Item {
    id: screen
    required property var host
    property string mode: "closed"
    property bool full: false
    property bool wasMaximized: false
    property bool controlsVisible: true
    property bool fill: false
    property bool resolving: false
    property bool localFile: false
    property bool onlineFile: false
    property var publicVariants: []
    property string localName: ""
    property string videoUrl: ""
    property string videoReferer: ""
    property bool auditionWasPaused: false
    property real auditionPosition: 0
    property var playback: null
    property int episodeIndex: 0
    property int group: 0
    property int pendingGroup: 0
    property var incomingChoices: []
    property bool supplementsDone: false
    property var choices: []
    property var selected: null
    property var pinned: null
    property string browseSource: ""
    property string browseBalancer: ""
    property var stagedChoice: null
    property string streamTab: "Все"
    property string streamQuery: ""
    property var streamFailures: ({})
    property bool episodePanel: true
    property real unmutedVolume: 80
    property real seekOrigin: -1
    readonly property int seekStep: host.preferences.seekStep
    property var failedBalancers: []
    property string playbackHint: ""
    property var preferred: null
    property bool automatic: true
    property var attempted: []
    property var resolved: []
    property int inFlight: 0
    property bool confirmed: false
    property bool resumeForAttempt: false
    property real attemptStart: 0
    property string lastFailure: ""
    property var communityMarkers: []
    property bool openingSkipped: false
    property bool endingSkipped: false
    property int episodeGeneration: 0
    property var streamSet: null
    property int mirror: 0
    property int requestToken: 0
    property real resumePosition: 0
    property bool resumePaused: false
    property int qualityWanted: 0
    property string message: ""
    property string pane: ""
    property int brightness: 0
    property int contrast: 0
    property int saturation: 0
    property int sleepMinutes: 0
    property bool stopAfterEpisode: false
    property int subtitlePosition: 100
    property real subtitleDelay: 0
    property real audioDelay: 0
    property string aspect: "-1"
    property int rotation: 0
    property bool remainingTime: false
    readonly property bool dockLeft: host.preferences.miniCorner%2===0
    readonly property bool dockTop: host.preferences.miniCorner>=2
    readonly property var episode: playback?.episodes[episodeIndex] || null
    readonly property string titleLabel: localFile ? localName : playback?.title.name || ""
    readonly property var activeMirror: streamSet?.mirrors[mirror] || null
    readonly property int activeQuality: streamSet?.selected || 0
    readonly property var officialMarkers: streamSet?.segments || []
    readonly property var markers: officialMarkers.concat(fittedMarkers())
    readonly property var marker: markers.find(s=>engine.ready && engine.position >= s.from && engine.position < s.to - 1) || null
    readonly property bool cursorHidden: screen.visible && !docked && !controlsVisible &&
        engine.ready && !engine.paused && !engine.waiting && !chooser.opened && !message
    readonly property bool docked: mode === "mini"
    readonly property bool side: episodePanel && !docked && !full && !host.cinema && width >= 1120 && !!playback
    readonly property string propsText: engine.duration > 0 ? host.time(engine.position) + " / " + host.time(engine.duration) : ""
    readonly property color ink: "#f9f8fb"
    readonly property color gray: "#a5a1ad"
    readonly property color accent: "#ff4d7a"
    z: 20
    visible: mode !== "closed"
    x:docked?(dockLeft?host.railWidth+14:host.width-width-15):0
    y:docked?(dockTop?16:host.height-height-host.bottomInset-14):0
    width: docked ? Math.min(380,host.width * .42) : host.width
    height: docked ? Math.round((width - 4) * .5625) + 60 : host.height

    function sets(values, key) {
        const unique = new Map()
        values.forEach(item => { if (!unique.has(item[key])) unique.set(item[key], item) })
        return Array.from(unique.values())
    }
    function matches(choice, preference) {
        return PlaybackChoices.sameVoice(choice, preference)
    }
    function fittedMarkers() {
        const duration = engine.duration
        if (!duration) return []
        return communityMarkers.filter(s => !officialMarkers.some(p => p.opening === s.opening))
            .map(s => {
                const difference = s.duration ? duration-s.duration : 0
                if (Math.abs(difference) > 180) return null
                const shift = s.opening ? 0 : difference
                const from = s.from+shift, to = s.to+shift
                return from >= 0 && to < duration ? {opening:s.opening,from:from,to:to,duration:s.duration} : null
            }).filter(s => s !== null)
    }
    function collectMarkers() {
        const generation = episodeGeneration
        host.rpc("skipTimes", {title:playback.title,episode:episode}, (data,error) => {
            if (generation === episodeGeneration && !error) communityMarkers = data || []
        })
    }
    function skipMarker() {
        if (!marker) return
        if(marker.opening) openingSkipped=true
        else endingSkipped=true
        engine.seek(marker.to)
        setControls()
    }
    function checkChapter() {
        if (!marker || engine.paused || engine.waiting) return
        const enabled=marker.opening ? host.library.autoSkipOpening && !openingSkipped
            : host.preferences.autoSkipEnding && !endingSkipped
        if (!enabled) return
        const own=officialMarkers.some(s=>s.opening===marker.opening && s.from===marker.from && s.to===marker.to)
        if (!own && !(marker.duration && Math.abs(marker.duration-engine.duration)<=8)) return
        if(marker.opening) openingSkipped=true
        else endingSkipped=true
        engine.seek(marker.to)
    }
    onMarkerChanged:checkChapter()
    function toggleSound() {
        if (engine.volume > 0) { unmutedVolume=engine.volume;engine.setVolume(0) }
        else engine.setVolume(unmutedVolume)
        setControls()
    }
    function setPlaybackSpeed(value) {
        engine.setSpeed(value)
        if(host.preferences.rememberSpeed)host.preferences.savedSpeed=value
    }
    function resetCorrections() {
        subtitleDelay=0;audioDelay=0;rotation=0;aspect="-1";subtitlePosition=100
        engine.setSubtitleDelay(0);engine.setAudioDelay(0);engine.setRotation(0);engine.setAspect("-1");engine.setSubtitlePosition(100)
    }
    function preparePlayback() {
        resetCorrections()
        engine.setSubtitleScale(host.preferences.subtitleScale)
        engine.setCache(host.preferences.preferredCache)
        if(host.preferences.rememberSpeed) engine.setSpeed(host.preferences.savedSpeed)
    }
    function copyStats() {
        const entries=menuItems()
        host.copyDesktopText(entries.map(row=>row.title+" · "+row.extra).join("\n"))
    }
    function setInitialVolume(value) { engine.setVolume(value === undefined ? 80 : value) }
    function setControls() {
        controlsVisible=true
        if (host.preferences.controlsTimeout>0) hideControls.restart()
    }
    function seekTo(position, recordOrigin) {
        if (!engine.ready) return
        if (recordOrigin) seekOrigin=engine.position
        engine.seek(Math.max(0,Math.min(engine.duration,position)))
        setControls()
    }
    function undoSeek() {
        const previous=seekOrigin
        seekOrigin=-1
        if(previous>=0) seekTo(previous,false)
    }
    function adjustVolume(step) {
        engine.setVolume(Math.max(0,Math.min(100,engine.volume+step)))
        playbackHint=Math.round(engine.volume)+"% громкости"
        hintTimer.restart()
        setControls()
    }
    function adjustSpeed(step) {
        setPlaybackSpeed(Math.max(.5,Math.min(2,Math.round((engine.speed+step)*100)/100)))
        playbackHint=engine.speed+"×"
        hintTimer.restart()
        setControls()
    }
    function remoteState() {
        return {skip:!!marker,full:full,active:visible,seek:true,ready:visible && engine.ready && !comparison.opened,paused:engine.paused,
            title:titleLabel,episode:episode?.number || "",volume:Math.round(engine.volume),
            position:visible ? engine.position : 0,duration:visible ? engine.duration : 0,
            previous:episodeIndex>0,next:episodeIndex+1<(playback?.episodes.length || 0)}
    }
    function remoteCommand(command) {
        if(!visible || !engine.ready || comparison.opened) return
        if(command.startsWith("seek:")) {
            const seconds = Number(command.slice(5))
            if(Number.isFinite(seconds) && seconds >= 0 && engine.duration > 0) seekTo(Math.min(seconds,engine.duration),true)
            return
        }
        switch(command) {
        case "skip": skipMarker();break
        case "mute": toggleSound();break
        case "toggle": engine.toggle();setControls();break
        case "back": seekTo(engine.position-seekStep,true);break
        case "forward": seekTo(engine.position+seekStep,true);break
        case "previous": adjacent(-1);break
        case "next": adjacent(1);break
        case "quieter": adjustVolume(-5);break
        case "louder": adjustVolume(5);break
        case "fullscreen": toggleFullscreen();break
        }
    }
    function compareVoices() {
        if(!engine.ready || !group || !selected || choices.length<2) return
        auditionPosition=engine.position
        auditionWasPaused=engine.paused
        engine.setPaused(true)
        comparison.at=Math.max(0,Math.min(auditionPosition,engine.duration-10))
        comparison.open()
    }
    function sessionCheckpoint() {
        if(!visible) return null
        const layout={mini:docked,full:full,position:Math.floor(engine.ready ? engine.position : resumePosition)}
        if(localFile) return videoUrl && !onlineFile ? Object.assign(layout,{file:videoUrl}) : null
        if(!episode) return null
        return Object.assign(layout,{title:playback.title,id:episode.id,number:episode.number,quality:qualityWanted})
    }
    function restoreEpisode(details,checkpoint) {
        let index=details.episodes.findIndex(row=>row.id===checkpoint.id)
        if(index<0) {
            const similar=details.episodes.filter(row=>row.number===checkpoint.number)
            if(similar.length===1) index=details.episodes.indexOf(similar[0])
        }
        if(index<0) {host.toast("Серия из прошлого сеанса недоступна");return}
        openTitle(details,index,checkpoint)
        restorePlayerLayout(checkpoint)
    }
    function restorePlayerLayout(checkpoint) {
        if(checkpoint.mini) collapse()
        else if(checkpoint.full && !full) toggleFullscreen()
    }
    function openTitle(details,index,checkpoint) {
        save(false)
        engine.stop()
        if (playback?.title.key !== details.title.key) pinned = null
        localFile = false
        onlineFile = false
        publicVariants=[]
        playback = details
        qualityWanted = checkpoint?.quality ?? (host.library.quality || 0)
        mode = "window"
        openEpisode(index, checkpoint?.position ?? episodeStart(details.episodes[index]), !!checkpoint, !!checkpoint)
    }
    function openFile(filename,checkpoint,networkStream,variants) {
        save(false); ++requestToken; ++episodeGeneration; pendingGroup=0; group=0
        raceDelay.stop(); loadDeadline.stop(); alternateDeadline.stop(); softDeadline.stop(); communityMarkers=[]; pinned=null
        mode = "window"; localFile = true; playback = null; seekOrigin=-1
        onlineFile = !!networkStream
        publicVariants=variants || []
        localName = networkStream?.host || filename.toString().split("/").pop()
        if (!onlineFile) {
            try {localName=decodeURIComponent(localName)} catch (_) {}
        }
        selected = null; streamSet = null; resolving = false
        message = ""; setControls()
        preparePlayback()
        videoUrl=filename.toString();videoReferer=networkStream?.referer || ""
        resumePosition=checkpoint?.position || 0
        if (onlineFile) loadPublicQuality(networkStream,resumePosition,false)
        else engine.load(videoUrl,videoReferer,resumePosition,!!checkpoint,[])
        if(checkpoint) restorePlayerLayout(checkpoint)
    }
    function episodeStart(item) { return Math.max(0,(item.position || 0)-host.preferences.resumeBack) }
    function openEpisode(index, start, paused, restorePosition) {
        if (!playback || index < 0 || index >= playback.episodes.length) return
        save(false)
        preparePlayback()
        const token = ++requestToken
        ++episodeGeneration
        communityMarkers=[]; openingSkipped=false; endingSkipped=false; preferred=null;seekOrigin=-1;failedBalancers=[];streamFailures=({})
        episodeIndex=index; group=0; pendingGroup=0; incomingChoices=[]
        selected=null; choices=[]; streamSet=null; supplementsDone=false
        videoUrl="";videoReferer=""
        resetRace(!pinned)
        resumePosition = episode.finished && !restorePosition ? 0 : (start || 0)
        resumePaused = !!paused
        engine.stop()
        setControls(); message=""; resolving=true
        pendingGroup = host.rpc("choices", {title:playback.title,episode:episode}, (data,error) => {
            if (token !== requestToken) return
            resolving=false
            if (error) { message = error; return }
            group=data.group
            choices=(data.items || []).concat(incomingChoices)
            incomingChoices=[]
            preferred=data.preference || null
            if (data.issue) lastFailure=data.issue
            startAvailable()
            collectMarkers()
        })
    }
    function serviceEvent(data) {
        if (!pendingGroup || data.group !== pendingGroup) return
        if (data.event === "choices") {
            if (!group) incomingChoices = incomingChoices.concat(data.data)
            else choices = choices.concat(data.data)
        }
        if (data.event === "choicesIssue") lastFailure=data.data || ""
        if (data.event === "choicesDone") supplementsDone = true
        if (!group || confirmed) return
        if (automatic || (!selected && !attempted.length)) startAvailable()
    }
    function startAvailable() {
        if (pinned && !automatic) {
            if (selected || attempted.length) return
            const match = choices.find(c => matches(c,pinned))
            if (match) { choose(match,resumePosition,resumePaused); return }
            if (!supplementsDone) return
            resolving=false
            message="Закреплённая озвучка недоступна для этой серии. Выберите другой поток."
            return
        }
        if (!attempted.length && choices.length && !supplementsDone && !choices.some(c => matches(c,preferred))) {
            if (!raceDelay.running) raceDelay.start()
            return
        }
        raceDelay.stop()
        fillRace()
    }
    property bool linkRefreshed: false
    function resetRace(auto) {
        raceDelay.stop(); loadDeadline.stop(); alternateDeadline.stop(); softDeadline.stop()
        automatic=auto; attempted=[]; resolved=[]; inFlight=0
        confirmed=false; lastFailure=""; resumeForAttempt=false; linkRefreshed=false
    }
    function fillRace() {
        if (!automatic || confirmed || !group) return
        while (inFlight + resolved.length < 3 && attempted.length < 6) {
            const candidate=PlaybackChoices.nextCandidate(choices,attempted,preferred,episode?.dub,playback.title.source)
            if (!candidate) break
            resolveCandidate(candidate,requestToken)
        }
        advanceRace()
    }
    function resolveCandidate(choice, token) {
        attempted=attempted.concat([choice])
        ++inFlight
        resolving=!selected
        host.rpc("resolve", {group:group,index:choice.index,quality:qualityWanted,race:automatic}, (data,error) => {
            if (token !== requestToken) return
            --inFlight
            if (confirmed) return
            if (error || !data?.mirrors?.length) {
                lastFailure=error || "Видеопоток недоступен."
                streamFailures=Object.assign({},streamFailures,{[choice.index]:lastFailure})
            } else {
                const remaining=Object.assign({},streamFailures)
                delete remaining[choice.index]
                streamFailures=remaining
                resolved=resolved.concat([{choice:choice,streams:data}])
            }
            if (automatic) fillRace()
            else advanceRace()
        })
    }
    function advanceRace(allowUnverified) {
        if (selected) {
            if (automatic && !engine.ready && !alternateDeadline.running && resolved.some(c => c.streams.reachable))
                alternateDeadline.start()
            return
        }
        let index = resolved.findIndex(c => c.streams.reachable)
        if (index < 0 && resolved.length) {
            if (!automatic || !inFlight || allowUnverified) index=0
            else if (!softDeadline.running) softDeadline.start()
        }
        if (index >= 0) {
            softDeadline.stop()
            const candidate=resolved[index]
            resolved=resolved.filter((_,i) => i !== index)
            selected=candidate.choice; streamSet=candidate.streams; mirror=0
            resolving=false
            loadMirror(resumePosition,resumePaused)
            advanceRace()
            return
        }
        resolving=inFlight > 0 || (automatic && !supplementsDone)
        if (!resolving) message=lastFailure || "Для этой серии нет доступного видео."
    }
    function choose(choice, position, paused) {
        if (!choice || !group) return
        if (engine.ready) save(false)
        const token=++requestToken
        resetRace(false)
        selected=null
        resumePosition=position; resumePaused=paused
        engine.stop(); streamSet=null; mirror=0;videoUrl=""
        message=""
        resolveCandidate(choice,token)
    }
    function chooseManually(choice,position,paused) {
        pinned=choice
        choose(choice,position,paused)
    }
    function pickQuality(value) {
        qualityWanted=value
        if (onlineFile && localFile) {
            const variant = publicVariants.find(item=>item.value===value)
            if (variant) loadPublicQuality(variant,engine.ready ? engine.position : resumePosition,engine.ready ? engine.paused : resumePaused)
            return
        }
        if (selected) choose(selected,engine.ready ? engine.position : resumePosition,engine.ready ? engine.paused : resumePaused)
    }
    function loadPublicQuality(variant, position, paused) {
        qualityWanted=variant.value
        streamSet={mirrors:variant.mirrors,selected:variant.value,subtitles:[],
            qualities:publicVariants.map(item=>({label:item.label,value:item.value}))}
        mirror=0
        loadMirror(position,paused)
    }
    function loadMirror(position, paused) {
        if (!activeMirror) { message="Видеосервер недоступен";return }
        message=""; resumePosition=position;resumePaused=paused
        attemptStart=position
        resumeForAttempt=true
        videoUrl=activeMirror.url;videoReferer=activeMirror.referer || ""
        engine.load(videoUrl,videoReferer,position,paused,streamSet.subtitles)
        loadDeadline.restart()
    }
    function attemptRecovery(error) {
        loadDeadline.stop(); alternateDeadline.stop()
        if (localFile && !onlineFile) { message=error; setControls(); return }
        if (engine.ready && engine.position>1) {
            resumePosition=engine.position
            resumePaused=engine.paused
        }
        if (localFile && onlineFile) {
            if (streamSet && mirror+1<streamSet.mirrors.length) {
                ++mirror
                loadMirror(resumePosition,resumePaused)
            } else {
                message=error
                setControls()
                engine.stop()
            }
            return
        }
        if (streamSet && mirror + 1 < streamSet.mirrors.length &&
            (!automatic || (!resolved.length && mirror < 2))) {
            ++mirror
            loadMirror(resumePosition,resumePaused)
        } else {
            lastFailure=error || "Видеосервер не ответил. Выберите другой источник."
            if (automatic) {
                const failed=selected
                if(failed && !failedBalancers.some(choice=>choice.index===failed.index))
                    failedBalancers=failedBalancers.concat([failed])
                if (confirmed) {
                    ++requestToken
                    resetRace(true)
                    lastFailure=error
                    attempted=failedBalancers.slice()
                }
                selected=null; streamSet=null; engine.stop(); fillRace()
            } else if (selected && !selected.direct && !linkRefreshed) {
                const choice = selected
                choose(choice,resumePosition,resumePaused)
                linkRefreshed=true
            } else {
                message=lastFailure
                resolving=false; engine.stop(); setControls()
            }
        }
    }
    function retry() {
        const current=selected || (!automatic ? attempted[0] : null)
        if (current) choose(current,resumePosition,resumePaused)
        else if (episode) openEpisode(episodeIndex,resumePosition,resumePaused)
    }
    function save(done) {
        if (localFile || !episode || !engine.ready || engine.duration <= 0 || engine.position < 3) return
        host.rpc("record", {title:playback.title,episode:episode,seconds:engine.position,
            duration:engine.duration,volume:engine.volume,quality:qualityWanted,
            dub:selected?.dub || "",team:selected?.source === playback.title.source ? selected.syncTeam : null,completed:done}, (_,error) => {
                if (!error) host.syncAfterPlayback()
            })
    }
    function adjacent(delta) {
        const index=episodeIndex+delta
        if (playback && index>=0 && index<playback.episodes.length) openEpisode(index,episodeStart(playback.episodes[index]),false)
    }
    function collapse() {
        save(false)
        host.rpc("library",{},(data,error)=>{if (!error && data) host.library=data})
        if (full) toggleFullscreen()
        chooser.close()
        mode="mini"; setControls()
    }
    function close() {
        save(false)
        if (full) toggleFullscreen()
        if (chooser.opened) chooser.close()
        ++requestToken; ++episodeGeneration; pendingGroup=0; group=0; raceDelay.stop()
        mode="closed";singleClick.stop();engine.stop();loadDeadline.stop();alternateDeadline.stop();softDeadline.stop();sleepClock.stop()
        sleepMinutes=0;stopAfterEpisode=false;videoUrl="";videoReferer="";publicVariants=[];streamSet=null
        host.rpc("library",{},(data,error)=>{if (!error && data) host.library=data})
    }
    function toggleFullscreen() {
        if (docked) mode="window"
        if (!full) {
            wasMaximized = host.visibility === Window.Maximized
            full=true;if(!host.cinema)host.showFullScreen()
        } else {
            full=false
            if (!host.cinema) {if (wasMaximized) host.showMaximized();else host.showNormal()}
        }
        setControls()
    }
    function pick(title) {
        if (title === "Поток") {
            stagedChoice=selected || pinned || choices[0] || null
            browseSource=stagedChoice?.source || ""
            browseBalancer=stagedChoice?.balancer || ""
            streamQuery=""
            streamTab="Все"
        }
        pane=title
        if (!chooser.opened) chooser.open()
        setControls()
    }
    function browse(value) {
        if (streamTab === "Все") {
            stagedChoice=value
            browseSource=value.source
            browseBalancer=value.balancer
            return
        }
        if (streamTab === "Источник") {
            browseSource=value.source
            const same=choices.find(c => c.source === browseSource && c.balancer === browseBalancer)
            browseBalancer=(same || value).balancer
        } else if (streamTab === "Балансер") {
            browseSource=value.source
            browseBalancer=value.balancer
        }
        stagedChoice=streamTab === "Озвучка" ? value : PlaybackChoices.selectedVoice(
            choices,browseSource,browseBalancer,stagedChoice?.dub || selected?.dub)
        if (streamTab === "Источник") streamTab="Балансер"
        else if (streamTab === "Балансер") streamTab="Озвучка"
    }
    function startAuto() {
        chooser.close()
        if (!pinned && automatic && selected && engine.ready) return
        const at = engine.ready ? engine.position : resumePosition
        const paused = engine.ready ? engine.paused : resumePaused
        if (engine.ready) save(false)
        pinned=null
        failedBalancers=[]
        ++requestToken
        resetRace(true)
        resumePosition=at; resumePaused=paused
        selected=null; streamSet=null; engine.stop(); message=""
        startAvailable()
    }
    function applyStream() {
        if (!stagedChoice) return
        chooser.close()
        if (stagedChoice.index === selected?.index && engine.ready) {
            pinned=stagedChoice
            automatic=false
            return
        }
        chooseManually(stagedChoice,engine.ready ? engine.position : resumePosition,
            engine.ready ? engine.paused : resumePaused)
    }
    function menuItems() {
        let options
        switch(pane) {
        case "Серии": return (playback?.episodes || []).map((p,i)=>({
            value:i,title:"Серия "+p.number,extra:p.name || (p.finished?"Просмотрено":p.position>0?host.time(p.position):""),
            checked:episodeIndex===i}))
        case "Поток":
            if (streamTab === "Все") {
                const filter=streamQuery.trim().toLocaleLowerCase()
                return choices.filter(c=>[c.dub,c.provider,c.balancer].join(" ").toLocaleLowerCase().includes(filter))
                    .map(c=>({value:c,title:c.dub,extra:[c.provider,c.balancer,
                        c.index===selected?.index && engine.ready ? "Сейчас играет" : streamFailures[c.index] ? "Ошибка подключения" : ""]
                        .filter(Boolean).join(" · "),checked:c.index===stagedChoice?.index}))
            }
            if (streamTab === "Источник")
                return sets(choices,"source").map(c=>({value:c,title:c.provider,checked:c.source===browseSource,
                    extra:sets(choices.filter(x => x.source===c.source),"balancer").map(x=>x.balancer).join(" · ")}))
            if (streamTab === "Балансер")
                return sets(choices.filter(c=>c.source===browseSource),"balancer").map(c=>({
                    value:c,title:c.balancer,checked:c.balancer===browseBalancer,
                    extra:choices.filter(x=>PlaybackChoices.sameBalancer(x,c)).length+" вариантов"}))
            return choices.filter(c=>c.source===browseSource && c.balancer===browseBalancer).map(c=>({
                value:c,title:c.dub,extra:c.provider+" · "+c.balancer,checked:c.index===stagedChoice?.index}))
        case "Настройки плеера":
            return [{value:"Сравнение",title:"Сравнить озвучки"},
                {value:"Качество",title:"Качество видео",extra:streamSet ? (activeQuality ? activeQuality+"p" : "Авто") : ""},
                {value:"Скорость",title:"Скорость",extra:engine.speed+"×"},
                {value:"Отмена перемотки",title:"Вернуться к "+host.time(seekOrigin)},
                {value:"Субтитры",title:"Субтитры",extra:engine.subtitles?"Включены":"Выключены"},
                {value:"Следующая аудиодорожка",title:"Следующая аудиодорожка"},
                {value:"Пульт",title:"Пульт с телефона"},
                {value:"Синхронизация дорожек",title:"Синхронизация дорожек"},
                {value:"Кадр",title:"Сохранить кадр",extra:"PNG"},
                {value:"Кадрирование",title:"Пропорции кадра"},
                {value:"Поворот",title:"Поворот видео"},
                {value:"Сервер",title:"Видеосервер",extra:activeMirror?.host || ""},
                {value:"Картинка и звук",title:"Картинка и звук"},
                {value:"Сведения о воспроизведении",title:"Сведения о воспроизведении"},
                {value:"Заполнение",title:fill?"Вписать видео":"Заполнить экран"},
                {value:"Таймер сна",title:"Таймер сна",extra:sleepMinutes?sleepMinutes+" мин":"Выключен"}]
                .filter(row => row.value==="Сравнение" ? engine.ready && !!selected && choices.length>1
                    : row.value==="Качество" ? !!streamSet : row.value==="Сервер" ? (streamSet?.mirrors.length || 0)>1
                    : row.value==="Отмена перемотки" ? seekOrigin>=0 : true)
        case "Сведения о воспроизведении": {
            const info=engine.streamInfo
            return [
                {title:"Разрешение",extra:info.width && info.height ? info.width+" × "+info.height : ""},
                {title:"Частота кадров",extra:info["container-fps"] ? Number(info["container-fps"]).toFixed(2)+" кадр/с" : ""},
                {title:"Видеокодек",extra:info["video-codec"] || ""},
                {title:"Аудиокодек",extra:info["audio-codec-name"] || ""},
                {title:"Декодирование",extra:info["hwdec-current"]==="no" ? "Программное" : info["hwdec-current"] || ""},
                {title:"Видеосервер",extra:activeMirror?.host || ""}
            ].filter(row=>!!row.extra)
        }
        case "Качество":
            options = streamSet?.qualities || []
            if (!onlineFile && options.length > 1 && !options.some(q => q.value === 0))
                options = [{value:0,label:"Авто · наивысшее доступное"}].concat(options)
            return options.map(q=>({value:q.value,title:q.label,checked:q.value===qualityWanted}))
        case "Скорость":
            return [.5,.75,1,1.25,1.5,1.75,2].map(n=>({value:n,title:n+"×",checked:n===engine.speed}))
        case "Субтитры":
            return [{value:0,title:engine.subtitles?"Скрыть субтитры":"Показать субтитры"},
                {value:1,title:"Следующая дорожка"},{value:2,title:"Открыть файл субтитров"},{value:3,title:"Размер и положение"}]
        case "Кадрирование":
            return ["-1","4:3","16:9","21:9"].map(value=>({value:value,title:value==="-1"?"Пропорции видео":value,checked:aspect===value}))
        case "Поворот":
            return [0,90,180,270].map(value=>({value:value,title:value+"°",checked:rotation===value}))
        case "Сервер":
            return (streamSet?.mirrors || []).map((m,i)=>({value:i,title:m.host,checked:i===mirror}))
        case "Таймер сна":
            return [0,-1,15,30,45,60,90].map(n=>({value:n,title:n<0?"После серии":n?n+" мин":"Выключить",checked:stopAfterEpisode?n<0:sleepMinutes===n}))
        default: return []
        }
    }
    function apply(value) {
        if (pane==="Сведения о воспроизведении") return
        if (pane === "Поток") { browse(value); return }
        if (pane === "Настройки плеера") {
            if(value==="Пульт"){chooser.close();host.openRemote();return}
            if(value==="Сравнение"){chooser.close();compareVoices();return}
            if(value==="Следующая аудиодорожка"){engine.nextAudio();chooser.close();return}
            if(value==="Кадр"){chooser.close();if(engine.ready)capturePicker.open();return}
            if(value==="Отмена перемотки") {chooser.close();undoSeek();return}
            if (value === "Заполнение") { fill=!fill; engine.setFill(fill); return }
            pane=value
            return
        }
        chooser.close()
        const at = engine.ready ? engine.position : resumePosition
        const stop = engine.ready ? engine.paused : resumePaused
        switch (pane) {
        case "Серии":
            if (value !== episodeIndex) openEpisode(value,episodeStart(playback.episodes[value]),false)
            break
        case "Качество": pickQuality(value); break
        case "Скорость":setPlaybackSpeed(value);break
        case "Субтитры":
            if(value===0)engine.toggleSubtitles()
            else if(value===1)engine.nextSubtitle()
            else if(value===2 && engine.ready)subtitlePicker.open()
            else if(value===3)pick("Размер и положение")
            break
        case "Кадрирование":aspect=value;engine.setAspect(value);break
        case "Поворот":rotation=value;engine.setRotation(value);break
        case "Сервер": if (mirror!==value) { save(false);mirror=value;loadMirror(at,stop) } break
        case "Таймер сна":
            sleepClock.stop();stopAfterEpisode=value<0;sleepMinutes=Math.max(0,value)
            if (sleepMinutes) sleepClock.restart()
            break
        }
    }

    Timer {id:softDeadline;interval:1200;onTriggered:advanceRace(true)}
    Timer {id:raceDelay;interval:320;onTriggered:fillRace()}
    Timer {id:alternateDeadline;interval:4300;onTriggered:if (!engine.ready && resolved.length)
        attemptRecovery("Сервер долго открывает видео.")}
    Timer {id:hideControls;interval:Math.max(1,host.preferences.controlsTimeout)*1000
        onTriggered:{if (host.preferences.controlsTimeout>0 && engine.ready && !engine.paused && !chooser.opened && !docked && !transportHover.hovered) controlsVisible=false}}
    Timer {id:hintTimer;interval:1400;onTriggered:playbackHint=""}
    Timer {id:singleClick;interval:Qt.application.styleHints.mouseDoubleClickInterval
        onTriggered:{if(screen.visible && !docked){engine.toggle();setControls()}}}
    Timer {id:loadDeadline;interval:17000;onTriggered:if (!engine.ready) attemptRecovery("Сервер не успел открыть поток. Попробуйте другую озвучку.")}
    Timer {id:bufferDeadline;interval:18000;running: mode!=="closed" && (!localFile || onlineFile) && engine.ready && engine.waiting && !engine.paused
        onTriggered:attemptRecovery("Загрузка видео остановилась. Попробуйте другой сервер.")}
    Timer {interval:5000;repeat:true;running:mode!=="closed" && engine.ready && !engine.paused;onTriggered:save(false)}
    Timer {id:sleepClock;interval:Math.max(1,sleepMinutes)*60000;onTriggered:{if (!engine.paused) engine.toggle();sleepMinutes=0;setControls()}}

    FileDialog {id:subtitlePicker;title:"Открыть субтитры";nameFilters:["Субтитры (*.srt *.ass *.ssa *.vtt *.sub)","Все файлы (*)"];onAccepted:engine.addSubtitle(selectedFile)}
    FileDialog {id:capturePicker;title:"Сохранить кадр";fileMode:FileDialog.SaveFile;defaultSuffix:"png";nameFilters:["PNG (*.png)"];onAccepted:engine.capture(selectedFile)}
    VoiceComparison {
        id:comparison
        host:screen.host;choices:screen.choices;initialChoice:screen.selected;episodeGroup:screen.group;volume:engine.volume
        onFinished:choice=>{
            if(choice && choice.index!==screen.selected?.index)
                chooseManually(choice,auditionPosition,auditionWasPaused)
            else engine.setPaused(auditionWasPaused)
            setControls()
        }
    }
    Shortcut {sequence:"Shift+Left";enabled:mode==="window"&&!chooser.opened && !comparison.opened && engine.paused;onActivated:engine.stepFrame(true)}
    Shortcut {sequence:"Shift+Right";enabled:mode==="window"&&!chooser.opened && !comparison.opened && engine.paused;onActivated:engine.stepFrame(false)}
    Shortcut {sequence:"Ctrl+I";enabled:mode==="window"&&!chooser.opened && !comparison.opened;onActivated:pick("Сведения о воспроизведении")}
    Shortcut {sequence:"Ctrl+Shift+A";enabled:mode==="window" && !chooser.opened && !comparison.opened && engine.ready && choices.length>1;onActivated:compareVoices()}
    Shortcut {sequence:"Home";enabled:mode==="window"&&!chooser.opened && !comparison.opened;onActivated:seekTo(0,true)}
    Shortcut {sequence:"End";enabled:mode==="window"&&!chooser.opened && !comparison.opened;onActivated:seekTo(Math.max(0,engine.duration-15),true)}
    Shortcut {sequence:"Alt+Left";enabled:mode==="window"&&!chooser.opened && !comparison.opened;onActivated:adjacent(-1)}
    Shortcut {sequence:"Alt+Right";enabled:mode==="window"&&!chooser.opened && !comparison.opened;onActivated:adjacent(1)}
    Shortcut {sequence:"M";enabled:mode==="window"&&!chooser.opened && !comparison.opened;onActivated:toggleSound()}
    Shortcut {sequence:"S";enabled:mode==="window"&&!!marker&&!chooser.opened && !comparison.opened;onActivated:skipMarker()}
    Shortcut {sequence:"Space";enabled:mode==="window"&&!chooser.opened && !comparison.opened;onActivated:{engine.toggle();setControls()}}
    Shortcut {sequence:"Left";enabled:mode==="window"&&!chooser.opened && !comparison.opened;onActivated:seekTo(engine.position-seekStep,true)}
    Shortcut {sequence:"Right";enabled:mode==="window"&&!chooser.opened && !comparison.opened;onActivated:seekTo(engine.position+seekStep,true)}
    Shortcut {sequence:"Ctrl+Z";enabled:mode==="window"&&!chooser.opened && !comparison.opened&&seekOrigin>=0;onActivated:undoSeek()}
    Shortcut {sequence:"Up";enabled:mode==="window"&&!chooser.opened && !comparison.opened;onActivated:adjustVolume(5)}
    Shortcut {sequence:"Down";enabled:mode==="window"&&!chooser.opened && !comparison.opened;onActivated:adjustVolume(-5)}
    Shortcut {sequence:"Ctrl+Up";enabled:mode==="window"&&!chooser.opened && !comparison.opened;onActivated:adjustSpeed(.25)}
    Shortcut {sequence:"Ctrl+Down";enabled:mode==="window"&&!chooser.opened && !comparison.opened;onActivated:adjustSpeed(-.25)}
    Shortcut {sequences:["F","F11"];enabled:mode==="window"&&!chooser.opened && !comparison.opened;onActivated:toggleFullscreen()}
    Shortcut {sequence:"Escape";enabled:mode==="window"&&!chooser.opened && !comparison.opened;onActivated:{if (full) toggleFullscreen();else if (!docked) collapse();else close()}}

    Rectangle {
        anchors.fill: parent; radius: docked ? 15 : 0; color: "#0d0d10"; clip: true
        border.color: "#47424c"; border.width: docked ? 1 : 0
        Rectangle {
            id: sidePane
            visible: screen.side
            width: Math.min(318, screen.width * .25)
            height: parent.height
            anchors.right: parent.right
            color: "#161519"
            Rectangle {width:1;height:parent.height;color:"#323036"}
            ColumnLayout {
                anchors.fill: parent; anchors.margins:16; spacing: 12
                RowLayout {
                    Layout.fillWidth:true
                    Text {Layout.fillWidth:true;text:"Серии";color:ink;font.pixelSize:21;font.weight:Font.Bold}
                    Text {text:playback?.episodes.length||"";color:gray;font.pixelSize:14}
                }
                ListView {
                    id: sideEpisodes
                    Layout.fillHeight:true; Layout.fillWidth:true; clip:true; spacing:6
                    model: playback?.episodes || []
                    currentIndex: episodeIndex
                    onCurrentIndexChanged: if(currentIndex>=0)positionViewAtIndex(currentIndex,ListView.Contain)
                    ScrollBar.vertical: ScrollBar {}
                    delegate: ItemDelegate {
                        id: sideRow
                        required property int index
                        required property var modelData
                        width: sideEpisodes.width; height:62; hoverEnabled:true
                        onClicked: if(index!==episodeIndex)openEpisode(index,episodeStart(modelData),false)
                        background:Rectangle {radius:12;color:sideRow.index===episodeIndex?"#2d202b":sideRow.hovered?"#25232a":"transparent";border.width:sideRow.visualFocus?1:0;border.color:accent}
                        contentItem:RowLayout {
                            spacing:9
                            Rectangle {
                                Layout.preferredWidth:39;Layout.preferredHeight:39;radius:10
                                color:sideRow.index===episodeIndex?accent:"#2b2930"
                                Text {anchors.centerIn:parent;text:sideRow.modelData.number;color:ink;font.weight:Font.Bold}
                            }
                            ColumnLayout {
                                Layout.fillWidth:true;spacing:4
                                Text {Layout.fillWidth:true;text:sideRow.modelData.name || ("Серия "+sideRow.modelData.number);elide:Text.ElideRight;color:ink;font.pixelSize:14}
                                Text {
                                    Layout.fillWidth:true;text:sideRow.index===episodeIndex?"Сейчас":sideRow.modelData.finished?"Просмотрено":sideRow.modelData.position>0?host.time(sideRow.modelData.position):""
                                    color:sideRow.index===episodeIndex?accent:gray;font.pixelSize:12;visible:!!text
                                }
                            }
                            Glyph {visible:sideRow.modelData.finished;name:"check";ink:gray;width:19;height:19}
                        }
                    }
                }
            }
        }

        ColumnLayout {
            anchors.fill:parent
            anchors.rightMargin: screen.side ? sidePane.width : 0
            spacing:0
            Item {
                id: picture
                Layout.fillWidth:true; Layout.fillHeight:true
                Video {
                    id: engine
                    objectName:"AnixQVideo"
                    anchors.fill:parent
                    onFailed: error => {
                        if (error.includes("OpenGL") || error.includes("libmpv")) {
                            message=error;loadDeadline.stop()
                        } else attemptRecovery(error)
                    }
                    onEnded: {
                        save(true)
                        const stop=stopAfterEpisode
                        stopAfterEpisode=false
                        if (!stop && host.preferences.autoNext && episodeIndex+1 < (playback?.episodes.length || 0)) {
                            engine.stop()
                            adjacent(1)
                        }
                        else if (!localFile) {message="Серия просмотрена";setControls()}
                    }
                    onPlaybackChanged: {
                        if (ready) {
                            loadDeadline.stop(); alternateDeadline.stop()
                            if (resumeForAttempt && selected && !waiting && (paused || position >= attemptStart + 2.5)) {
                                resumeForAttempt=false
                                confirmed=true
                                preferred=selected
                                raceDelay.stop()
                                resolved=[]
                                host.rpc("rememberPlayback",{title:playback.title,
                                    preference:{source:selected.source,balancer:selected.balancer,dub:selected.dub}})
                            }
                            if (position > 1) resumePosition = position
                            resumePaused = paused
                            checkChapter()
                        }
                        if(paused && screen.visible) controlsVisible=true
                    }
                }
                Poster {
                    anchors.fill:parent
                    wide:true
                    url:playback?.title.cover || ""
                    visible:!engine.ready && !docked && !!url.toString()
                    opacity:.28
                }
                MouseArea {
                    anchors.fill:parent; hoverEnabled:true
                    cursorShape: cursorHidden ? Qt.BlankCursor : Qt.ArrowCursor
                    onPositionChanged: setControls()
                    onEntered: setControls()
                    onClicked: {
                        if (docked) {mode="window";setControls()}
                        else if (!controlsVisible) setControls()
                        else singleClick.restart()
                    }
                    onDoubleClicked:{singleClick.stop();if(!docked) toggleFullscreen()}
                }
                Item {
                    anchors.fill:parent
                    visible: opacity > 0
                    enabled: visible
                    opacity: !docked && (controlsVisible || !engine.ready || chooser.opened) ? 1 : 0
                    Behavior on opacity {NumberAnimation{duration:host.preferences.reduceMotion?0:180}}
                    Rectangle {
                        anchors.fill:parent
                        gradient:Gradient {
                            GradientStop{position:0;color:"#ba030305"}
                            GradientStop{position:.32;color:"#08020204"}
                            GradientStop{position:.64;color:"#05010103"}
                            GradientStop{position:1;color:"#d609070c"}
                        }
                    }
                    RowLayout {
                        anchors.top:parent.top; anchors.left:parent.left; anchors.right:parent.right
                        anchors.margins:15; spacing:10
                        FilmButton {glyph:"minimize";text:"Свернуть плеер";round:true;implicitWidth:43;onClicked:collapse()}
                        ColumnLayout {
                            Layout.fillWidth:true;spacing:2
                            Text {Layout.fillWidth:true;color:ink;text:titleLabel;font.pixelSize:19;font.weight:Font.Bold;elide:Text.ElideRight}
                            Text {
                                Layout.fillWidth:true;color:"#ddd3df";font.pixelSize:13;elide:Text.ElideRight
                                text:episode?["Серия "+episode.number,selected?.provider,selected?.balancer,selected?.dub].filter(Boolean).join("  ·  "):""
                            }
                        }
                        FilmButton {glyph:"close";text:"Закрыть плеер";round:true;implicitWidth:43;onClicked:close()}
                    }
                    FilmButton {
                        anchors.centerIn:parent
                        text:"Воспроизвести";glyph:"play";primary:true;round:true;width:70;height:70
                        visible:engine.ready && engine.paused && !engine.waiting && !message
                        onClicked:{engine.toggle();setControls()}
                    }
                    Rectangle {
                        anchors.centerIn: parent
                        width: Math.min(490, parent.width - 24)
                        height: playbackStatus.implicitHeight + 36
                        radius: 20
                        color: "#f01c1924"
                        border.color: "#514658"
                        visible: !!message || resolving || engine.waiting || (!engine.ready && (!!videoUrl || (!localFile && !supplementsDone)))
                        ColumnLayout {
                            id: playbackStatus
                            anchors.fill: parent
                            anchors.margins: 18
                            spacing: 10
                            BusyIndicator {
                                Layout.alignment: Qt.AlignHCenter
                                Layout.preferredHeight: 34
                                Layout.preferredWidth: 34
                                running: parent.parent.visible && !message
                                visible: running
                            }
                            Text {
                                Layout.fillWidth: true
                                color: ink
                                wrapMode: Text.Wrap
                                horizontalAlignment: Text.AlignHCenter
                                font.pixelSize: 17
                                font.weight: Font.DemiBold
                                text: message ? (message === "Серия просмотрена" ? message : "Возникла проблема с воспроизведением")
                                              : engine.waiting && engine.ready ? "Буферизация" : "Подключаем видео"
                            }
                            Text {
                                Layout.fillWidth: true
                                color: gray
                                wrapMode: Text.Wrap
                                horizontalAlignment: Text.AlignHCenter
                                visible: !!text
                                text: message === "Серия просмотрена" ? "" : message || [selected?.balancer, selected?.dub, activeMirror?.host].filter(Boolean).join(" · ")
                            }
                            Flow {
                                Layout.fillWidth: true
                                Layout.preferredHeight: childrenRect.height
                                spacing: 8
                                visible: !!message && (!localFile || onlineFile) && message !== "Серия просмотрена"
                                FilmButton {text:"Повторить";onClicked:onlineFile ? pickQuality(qualityWanted) : retry()}
                                FilmButton {text:"Выбрать поток";primary:true;visible:choices.length>0;onClicked:pick("Поток")}
                                FilmButton {
                                    text:"Скопировать ошибку"
                                    onClicked:{
                                        const source=selected || pinned
                                        host.copyDesktopText(["AnixQ Windows "+appVersion, titleLabel,
                                            episode ? "Серия "+episode.number : "", source?.balancer, source?.dub, message].filter(Boolean).join(" · "))
                                    }
                                }
                            }
                        }
                    }
                    Rectangle {
                        visible:!!playbackHint
                        anchors.horizontalCenter:parent.horizontalCenter;anchors.top:parent.top;anchors.topMargin:75
                        width:shortcutHint.implicitWidth+26;height:34;radius:12;color:"#ee26212d"
                        Text {id:shortcutHint;anchors.centerIn:parent;text:playbackHint;color:ink;font.pixelSize:14}
                    }
                    ColumnLayout {
                        anchors.bottom:parent.bottom; anchors.left:parent.left; anchors.right:parent.right
                        anchors.margins:18; spacing:9
                        FilmButton {
                            Layout.alignment:Qt.AlignRight;text:marker?.opening?"Пропустить опенинг":"Пропустить эндинг"
                            primary:true;visible:!!marker;onClicked:skipMarker()
                        }
                        Rectangle {
                            id: transport
                            Layout.fillWidth:true
                            implicitHeight:transportBody.implicitHeight+20
                            radius:18;color:"#ed15141b";border.color:"#665f6877"
                            HoverHandler {id:transportHover;onHoveredChanged:setControls()}

                            ColumnLayout {
                                id:transportBody
                                anchors.fill:parent;anchors.margins:10;spacing:4
                                Slider {
                                    id: timeline
                                    Accessible.name:"Позиция видео"
                                    Layout.fillWidth:true;Layout.preferredHeight:23
                                    enabled:engine.ready && engine.duration>0
                                    from:0;to:Math.max(1,engine.duration);value:engine.position
                                    live:false
                                    onPressedChanged:if(!pressed && engine.ready) seekTo(value,true)
                                    onMoved:if(!pressed) seekTo(value,true)
                                    HoverHandler {id:timelineHover;enabled:timeline.enabled}
                                    readonly property real previewTime: pressed ? value :
                                        Math.max(0,Math.min(1,(timelineHover.point.position.x-leftPadding)/Math.max(1,availableWidth)))*to
                                    readonly property bool wantPreview: enabled && (pressed || timelineHover.hovered)
                                        && !!videoUrl && host.preferences.timelinePreview && !comparison.opened && !chooser.opened
                                    ToolTip.visible: pressed && !wantPreview
                                    ToolTip.text: host.time(value)
                                    Timer {id:releasePreview;interval:3500}
                                    onWantPreviewChanged:if(wantPreview) releasePreview.stop();else releasePreview.restart()
                                    Loader {
                                        active:timeline.wantPreview || releasePreview.running
                                        visible:timeline.wantPreview
                                        z:8
                                        x:Math.max(0,Math.min(timeline.width-width,timeline.previewTime/timeline.to*timeline.width-width/2))
                                        y:-height-9
                                        sourceComponent:TimelinePreview {
                                            host:screen.host;url:screen.videoUrl;referer:screen.videoReferer;targetTime:timeline.previewTime
                                        }
                                    }
                                    background:Rectangle {
                                        x: timeline.leftPadding
                                        y: timeline.topPadding+(timeline.availableHeight-height)/2
                                        width:timeline.availableWidth;height:4;radius:2;color:"#534d5b"
                                        Rectangle {width:parent.width*Math.min(1,Math.max(0,engine.buffered/timeline.to));height:parent.height;color:"#938898";radius:2}
                                        Repeater {
                                            model:markers
                                            Rectangle {
                                                required property var modelData
                                                x:parent.width*Math.min(1,modelData.from/timeline.to)
                                                width:parent.width*Math.max(0,Math.min(1,modelData.to/timeline.to)-Math.min(1,modelData.from/timeline.to))
                                                height:parent.height;color:"#8f78b9";radius:2
                                            }
                                        }
                                        Rectangle {width:timeline.visualPosition*parent.width;height:parent.height;color:accent;radius:2}
                                    }
                                    handle:Rectangle {
                                        x:timeline.leftPadding+timeline.visualPosition*(timeline.availableWidth-width)
                                        y:timeline.topPadding+(timeline.availableHeight-height)/2
                                        implicitWidth:timeline.pressed?16:12;implicitHeight:implicitWidth
                                        radius:width/2;color:ink
                                    }
                                }
                                RowLayout {
                                    Layout.fillWidth:true;spacing:6
                                    FilmButton {glyph:engine.paused?"play":"pause";text:engine.paused?"Воспроизвести":"Пауза";round:true;implicitWidth:40;enabled:engine.ready;onClicked:{engine.toggle();setControls()}}
                                    FilmButton {text:"−"+seekStep;implicitWidth:45;enabled:engine.ready;onClicked:seekTo(engine.position-seekStep,true)}
                                    FilmButton {text:"+"+seekStep;implicitWidth:45;enabled:engine.ready;onClicked:seekTo(engine.position+seekStep,true)}
                                    FilmButton {glyph:engine.volume>0?"speaker":"muted";text:engine.volume>0?"Выключить звук":"Включить звук";round:true;visible:transport.width>=520;onClicked:screen.toggleSound()}
                                    Slider {
                                        Layout.preferredWidth:67;visible:transport.width>=720
                                        Accessible.name:"Громкость";from:0;to:100;value:engine.volume
                                        onMoved:{engine.setVolume(value);setControls()}
                                    }
                                    Text {
                                        color:ink;font.pixelSize:12;visible:engine.ready
                                        property real displayedTime:timeline.pressed?timeline.value:engine.position
                                        text:remainingTime?"−"+host.time(engine.duration-displayedTime):host.time(displayedTime)+" / "+host.time(engine.duration)
                                        TapHandler {onTapped:remainingTime=!remainingTime}
                                    }
                                    Item {Layout.fillWidth:true}
                                    FilmButton {text:"Поток";glyph:"stream";round:transport.width<590;chosen:!!pinned;visible:!!playback;onClicked:pick("Поток")}
                                    FilmButton {text:"Серии";glyph:"episodes";round:true;visible:!!episode;chosen:screen.side
                                        onClicked:{if (!full && screen.width>=1120) episodePanel=!episodePanel;else pick("Серии")}}
                                    FilmButton {text:"Следующая серия";glyph:"next";round:true;visible:!!episode && transport.width>=620
                                        enabled:episodeIndex+1<(playback?.episodes.length||0);onClicked:adjacent(1)}
                                    FilmButton {text:"Настройки плеера";glyph:"settings";round:true;onClicked:pick("Настройки плеера")}
                                    FilmButton {text:full?"Выйти из полноэкранного":"Во весь экран";glyph:full?"restore":"expand";round:true;onClicked:toggleFullscreen()}
                                }
                            }
                        }
                    }
                }
            }
            RowLayout {
                visible:docked
                Layout.fillWidth:true; Layout.preferredHeight:57
                spacing:5
                Text {Layout.fillWidth:true;Layout.leftMargin:10;color:ink;elide:Text.ElideRight;text:titleLabel;font.pixelSize:14;font.weight:Font.Bold}
                FilmButton {glyph:engine.paused?"play":"pause";text:"Пауза";round:true;implicitWidth:38;onClicked:engine.toggle()}
                FilmButton {glyph:"expand";text:"Развернуть";round:true;implicitWidth:38;onClicked:{mode="window";setControls()}}
                FilmButton {glyph:"close";text:"Закрыть";round:true;implicitWidth:38;Layout.rightMargin:7;onClicked:close()}
            }
        }
    }

    Popup {
        id: chooser
        parent: Overlay.overlay
        z: 30
        modal: true
        focus: true
        x: host.width - width - 19
        y: host.height - height - 19
        width: Math.min(pane==="Поток"?490:410,host.width-38)
        height: Math.min(host.height-42, pane==="Поток"?520:pane==="Картинка и звук"?390:450)
        padding: 16
        background:Rectangle {radius:21;color:"#1b1922";border.color:"#524655";border.width:1}
        enter:Transition {NumberAnimation{property:"opacity";from:0;to:1;duration:host.preferences.reduceMotion?0:150}}
        exit:Transition {NumberAnimation{property:"opacity";from:1;to:0;duration:host.preferences.reduceMotion?0:130}}
        onClosed:setControls()
        contentItem:ColumnLayout {
            spacing:10
            RowLayout {
                Layout.fillWidth:true
                FilmButton {glyph:"back";text:"К настройкам";round:true;visible:pane!=="Поток" && pane!=="Серии" && pane!=="Настройки плеера";onClicked:pane="Настройки плеера"}
                Text{Layout.fillWidth:true;text:pane;color:ink;font.pixelSize:20;elide:Text.ElideRight;font.weight:Font.Bold}
                FilmButton{glyph:"close";round:true;text:"Закрыть";implicitWidth:40;onClicked:chooser.close()}
            }
            FilmButton {text:"Копировать сведения";visible:pane==="Сведения о воспроизведении";enabled:options.count>0;onClicked:copyStats()}
            RowLayout {
                Layout.fillWidth:true;visible:pane==="Поток";spacing:7
                Repeater {
                    model:["Все","Источник","Балансер","Озвучка"]
                    FilmButton {
                        required property string modelData
                        Layout.fillWidth:true;text:modelData;chosen:streamTab===modelData
                        enabled:modelData==="Все" || modelData==="Источник" || !!browseSource
                        onClicked:streamTab=modelData
                    }
                }
            }
            TextField {
                Layout.fillWidth: true
                visible: pane==="Поток" && streamTab==="Все"
                text: screen.streamQuery
                onTextEdited: screen.streamQuery=text
                placeholderText: "Поиск по озвучке, каталогу или балансеру"
                color: ink
                placeholderTextColor: gray
                selectByMouse: true
                background: Rectangle {
                    radius: 10
                    color: "#292530"
                    border.color: parent.activeFocus ? accent : "#4c4251"
                }
            }
            Item {
                Layout.fillWidth:true;Layout.fillHeight:true
                ListView {
                    id: options
                    visible:pane!=="Картинка и звук" && pane!=="Размер и положение" && pane!=="Синхронизация дорожек"
                    anchors.fill:parent;clip:true;spacing:5
                    model:menuItems()
                    onModelChanged: positionViewAtBeginning()
                    ScrollBar.vertical:ScrollBar{}
                    delegate:ItemDelegate {
                        id: option
                        required property var modelData
                        hoverEnabled:true
                        width:options.width;height:modelData.extra?59:45
                        background:Rectangle{radius:11;color:option.modelData.checked?"#472536":option.hovered?"#39323c":"transparent";border.width:option.visualFocus?1:0;border.color:accent}
                        contentItem:RowLayout {
                            ColumnLayout{
                                Layout.fillWidth:true;spacing:4
                                Text{Layout.fillWidth:true;text:option.modelData.title;color:ink;font.pixelSize:15;elide:Text.ElideRight}
                                Text{Layout.fillWidth:true;text:option.modelData.extra||"";visible:!!text;color:gray;font.pixelSize:12;elide:Text.ElideRight}
                            }
                            Glyph{visible:!!option.modelData.checked;name:"check";ink:accent;width:20;height:20}
                        }
                        onClicked:screen.apply(modelData.value)
                    }
                    Text {anchors.centerIn:parent;visible:options.count===0;color:gray;text:pane==="Сведения о воспроизведении"?"Данные появятся после запуска видео":pane==="Поток" && !!streamQuery.trim()?"Ничего не найдено":"Варианты пока недоступны"}
                }
                ColumnLayout {
                    anchors.fill:parent;visible:pane==="Размер и положение" || pane==="Синхронизация дорожек";spacing:8
                    readonly property bool subtitles:pane==="Размер и положение"
                    Text {color:ink;text:parent.subtitles?"Размер субтитров · "+host.preferences.subtitleScale+"%":"Субтитры · "+subtitleDelay.toFixed(2)+" с"}
                    Slider {
                        Layout.fillWidth:true;from:parent.subtitles?50:-10;to:parent.subtitles?175:10;stepSize:parent.subtitles?5:.05
                        value:parent.subtitles?host.preferences.subtitleScale:subtitleDelay
                        onMoved:{if(parent.subtitles){host.preferences.subtitleScale=Math.round(value);engine.setSubtitleScale(host.preferences.subtitleScale)}
                            else{subtitleDelay=value;engine.setSubtitleDelay(value)}}
                    }
                    Text {color:ink;text:parent.subtitles?"Положение субтитров · "+subtitlePosition+"%":"Звук · "+audioDelay.toFixed(2)+" с"}
                    Slider {
                        Layout.fillWidth:true;from:parent.subtitles?0:-5;to:parent.subtitles?100:5;stepSize:parent.subtitles?1:.05
                        value:parent.subtitles?subtitlePosition:audioDelay
                        onMoved:{if(parent.subtitles){subtitlePosition=Math.round(value);engine.setSubtitlePosition(subtitlePosition)}
                            else{audioDelay=value;engine.setAudioDelay(value)}}
                    }
                    FilmButton {text:"Сбросить";onClicked:{if(parent.subtitles){host.preferences.subtitleScale=100;subtitlePosition=100;engine.setSubtitleScale(100);engine.setSubtitlePosition(100)}
                        else{subtitleDelay=0;audioDelay=0;engine.setSubtitleDelay(0);engine.setAudioDelay(0)}}}
                    Item {Layout.fillHeight:true}
                }
                ColumnLayout {
                    anchors.fill:parent;visible:pane==="Картинка и звук";spacing:7
                    Text{text:"Громкость";color:ink}
                    Slider{Layout.fillWidth:true;from:0;to:100;value:engine.volume;onMoved:engine.setVolume(value)}
                    Text{text:"Яркость";color:ink}
                    Slider{Layout.fillWidth:true;from:-100;to:100;value:brightness;onMoved:{brightness=Math.round(value);engine.setPicture(brightness,contrast,saturation)}}
                    Text{text:"Контраст";color:ink}
                    Slider{Layout.fillWidth:true;from:-100;to:100;value:contrast;onMoved:{contrast=Math.round(value);engine.setPicture(brightness,contrast,saturation)}}
                    Text{text:"Насыщенность";color:ink}
                    Slider{Layout.fillWidth:true;from:-100;to:100;value:saturation;onMoved:{saturation=Math.round(value);engine.setPicture(brightness,contrast,saturation)}}
                    RowLayout {
                        FilmButton{text:"Сбросить";onClicked:{brightness=contrast=saturation=0;engine.setPicture(0,0,0)}}
                        FilmButton{text:"Таймер сна";onClicked:pane="Таймер сна"}
                    }
                }
            }
            Text {
                Layout.fillWidth:true;visible:pane==="Поток" && !!stagedChoice
                text:[stagedChoice?.provider,stagedChoice?.balancer,stagedChoice?.dub].filter(Boolean).join("  ·  ")
                color:gray;font.pixelSize:12;elide:Text.ElideRight
            }
            FilmButton {
                text:"Сравнить озвучки";visible:pane==="Поток" && streamTab==="Озвучка" && engine.ready && choices.length>1
                onClicked:{chooser.close();compareVoices()}
            }
            RowLayout {
                Layout.fillWidth:true;visible:pane==="Поток"
                FilmButton {text:pinned?"Включить автоподбор":"Автоподбор";chosen:!pinned;onClicked:startAuto()}
                Item {Layout.fillWidth:true}
                FilmButton {text:"Воспроизвести";glyph:"play";primary:true;enabled:!!stagedChoice;onClicked:applyStream()}
            }
        }
    }
}
