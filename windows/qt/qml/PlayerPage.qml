import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import AnixQ.Native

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
    property string localName: ""
    property var playback: null
    property int episodeIndex: 0
    property int group: 0
    property int pendingGroup: 0
    property var incomingChoices: []
    property bool supplementsDone: false
    property var choices: []
    property var selected: null
    property var pinned: null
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
    readonly property bool side: !docked && !full && width >= 980 && !!playback
    readonly property string propsText: engine.duration > 0 ? host.time(engine.position) + " / " + host.time(engine.duration) : ""
    readonly property color ink: "#f9f8fb"
    readonly property color gray: "#a5a1ad"
    readonly property color accent: "#ff4d7a"
    z: 20
    visible: mode !== "closed"
    x: docked ? host.width - width - 18 : 0
    y: docked ? host.height - height - 79 : 0
    width: docked ? Math.min(380,host.width * .42) : host.width
    height: docked ? Math.round((width - 4) * .5625) + 60 : host.height

    function sets(values, key) {
        const unique = new Map()
        values.forEach(item => { if (!unique.has(item[key])) unique.set(item[key], item) })
        return Array.from(unique.values())
    }
    function matches(choice, preference) {
        return choice && preference && choice.source === preference.source &&
            choice.balancer === preference.balancer && choice.dub === preference.dub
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
        if (marker.opening) openingSkipped = true
        engine.seek(marker.to)
        setControls()
    }
    function checkOpening() {
        if (openingSkipped || !host.library.autoSkipOpening || !marker?.opening || engine.paused || engine.waiting) return
        const own = officialMarkers.some(s => s.opening && s.from === marker.from && s.to === marker.to)
        const safe = own || (marker.duration && Math.abs(marker.duration-engine.duration) <= 8)
        if (safe) {
            openingSkipped=true
            engine.seek(marker.to)
        }
    }
    onMarkerChanged: checkOpening()
    function setInitialVolume(value) { engine.setVolume(value === undefined ? 80 : value) }
    function setControls() {
        controlsVisible = true
        hideControls.restart()
    }
    function openTitle(details,index) {
        save(false)
        engine.stop()
        if (playback?.title.key !== details.title.key) pinned = null
        localFile = false
        playback = details
        qualityWanted = host.library.quality || 0
        mode = "window"
        openEpisode(index, details.episodes[index].position, false)
    }
    function openFile(filename) {
        save(false); ++requestToken; ++episodeGeneration; pendingGroup=0; group=0
        raceDelay.stop(); loadDeadline.stop(); communityMarkers=[]; pinned=null
        mode = "window"; localFile = true; playback = null
        localName = decodeURIComponent(filename.toString().split("/").pop())
        selected = null; streamSet = null; resolving = false
        message = ""; setControls()
        engine.load(filename.toString(),"",0,false,[])
    }
    function openEpisode(index, start, paused) {
        if (!playback || index < 0 || index >= playback.episodes.length) return
        save(false)
        const token = ++requestToken
        ++episodeGeneration
        communityMarkers=[]; openingSkipped=false; preferred=null
        episodeIndex=index; group=0; pendingGroup=0; incomingChoices=[]
        selected=null; choices=[]; streamSet=null; supplementsDone=false
        resetRace(!pinned)
        resumePosition = episode.finished ? 0 : (start || 0)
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
            lastFailure=data.issue || ""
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
        if (data.event === "choicesDone") supplementsDone = true
        if (group && !selected && (!pinned || !inFlight)) startAvailable()
    }
    function startAvailable() {
        if (pinned) {
            const match = choices.find(c => matches(c,pinned))
            if (match) { choose(match,resumePosition,resumePaused); return }
            if (!supplementsDone) return
            const otherDub=choices.find(c => c.source === pinned.source && c.balancer === pinned.balancer)
            if (otherDub) { choose(otherDub,resumePosition,resumePaused); return }
            pinned=null
            automatic=true
        }
        if (!attempted.length) {
            const remembered = choices.find(c => matches(c,preferred))
            if (remembered) {
                resolveCandidate(remembered,requestToken)
                raceDelay.restart()
                return
            }
        }
        if (!raceDelay.running) fillRace()
    }
    function resetRace(auto) {
        raceDelay.stop(); loadDeadline.stop()
        automatic=auto; attempted=[]; resolved=[]; inFlight=0
        confirmed=false; lastFailure=""; resumeForAttempt=false
    }
    function fillRace() {
        if (!automatic || confirmed || !group) return
        const ordered = choices.slice().sort((a,b) => rank(b)-rank(a))
        for (const candidate of ordered) {
            if (attempted.length >= 3) break
            if (!attempted.some(c => c.source === candidate.source && c.balancer === candidate.balancer))
                resolveCandidate(candidate,requestToken)
        }
        advanceRace()
    }
    function rank(choice) {
        return (matches(choice,preferred) ? 16 : 0) +
            (choice.dub === episode?.dub ? 8 : 0) +
            (choice.direct ? 4 : 0) + (choice.balancer === "Aksor" ? 2 : 0)
    }
    function resolveCandidate(choice, token) {
        attempted=attempted.concat([choice])
        ++inFlight
        resolving=true
        host.rpc("resolve", {group:group,index:choice.index,quality:qualityWanted}, (data,error) => {
            if (token !== requestToken) return
            --inFlight
            if (confirmed) return
            if (error || !data?.mirrors?.length) lastFailure=error || "Видеопоток недоступен."
            else resolved=resolved.concat([{choice:choice,streams:data}])
            advanceRace()
        })
    }
    function advanceRace() {
        if (selected) return
        if (resolved.length) {
            const candidate=resolved[0]
            resolved=resolved.slice(1)
            selected=candidate.choice; streamSet=candidate.streams; mirror=0
            resolving=false
            loadMirror(resumePosition,resumePaused)
        } else {
            resolving=inFlight > 0
            if (!resolving && (!automatic || supplementsDone || attempted.length >= 3))
                message=lastFailure || "Для этой серии нет доступного видео."
        }
    }
    function choose(choice, position, paused) {
        if (!choice || !group) return
        if (engine.ready) save(false)
        const token=++requestToken
        resetRace(false)
        selected=null
        resumePosition=position; resumePaused=paused
        engine.stop(); streamSet=null; mirror=0
        message=""
        resolveCandidate(choice,token)
    }
    function chooseManually(choice,position,paused) {
        pinned=choice
        choose(choice,position,paused)
    }
    function pickQuality(value) {
        qualityWanted=value
        if (selected) choose(selected,engine.ready ? engine.position : resumePosition,engine.ready ? engine.paused : resumePaused)
    }
    function loadMirror(position, paused) {
        if (!activeMirror) { message="Видеосервер недоступен";return }
        message=""; resumePosition=position;resumePaused=paused
        attemptStart=position
        resumeForAttempt=true
        engine.load(activeMirror.url,activeMirror.referer || "",position,paused,streamSet.subtitles)
        loadDeadline.restart()
    }
    function attemptRecovery(error) {
        loadDeadline.stop()
        if (localFile) { message=error; setControls(); return }
        if (engine.ready && engine.position>1) {
            resumePosition=engine.position
            resumePaused=engine.paused
        }
        if (streamSet && mirror + 1 < streamSet.mirrors.length) {
            ++mirror
            loadMirror(resumePosition,resumePaused)
        } else {
            lastFailure=error || "Видеосервер не ответил. Выберите другой источник."
            if (automatic && !confirmed) {
                selected=null; streamSet=null; engine.stop(); fillRace()
            } else {
                message=lastFailure
                resolving=false; engine.stop(); setControls()
            }
        }
    }
    function retry() {
        const current=selected || (!automatic ? attempted[0] : null)
        if (current) choose(current,resumePosition,resumePaused)
        else if (episode) openEpisode(episodeIndex,episode.position,resumePaused)
    }
    function save(done) {
        if (localFile || !episode || !engine.ready || engine.duration <= 0 || engine.position < 3) return
        host.rpc("record", {title:playback.title,episode:episode,seconds:engine.position,
            duration:engine.duration,volume:engine.volume,quality:qualityWanted,
            dub:selected?.dub || "",team:selected?.syncTeam ?? null,completed:done}, (_,error) => {
                if (!error) host.syncAfterPlayback()
            })
    }
    function adjacent(delta) {
        const index=episodeIndex+delta
        if (playback && index>=0 && index<playback.episodes.length) openEpisode(index,playback.episodes[index].position,false)
    }
    function collapse() {
        if (full) toggleFullscreen()
        chooser.close()
        mode="mini"; setControls()
    }
    function close() {
        save(false)
        if (full) toggleFullscreen()
        if (chooser.opened) chooser.close()
        ++requestToken; ++episodeGeneration; pendingGroup=0; group=0; raceDelay.stop()
        mode="closed";engine.stop();loadDeadline.stop();sleepClock.stop()
        sleepMinutes=0
        host.rpc("library",{},(data,error)=>{if (!error && data) host.library=data})
    }
    function toggleFullscreen() {
        if (docked) mode="window"
        if (!full) {
            wasMaximized = host.visibility === Window.Maximized
            full=true; host.showFullScreen()
        } else {
            full=false
            if (wasMaximized) host.showMaximized(); else host.showNormal()
        }
        setControls()
    }
    function pick(title) { pane=title; chooser.open(); setControls() }
    function menuItems() {
        let options
        switch(pane) {
        case "Серии": return (playback?.episodes || []).map((p,i)=>({
            value:i,title:"Серия "+p.number,extra:p.name || (p.finished?"Просмотрено":p.position>0?host.time(p.position):""),
            checked:episodeIndex===i}))
        case "Источник":
            return [{value:null,title:"Автоподбор",checked:!pinned}].concat(
                sets(choices,"source").map(c=>({value:c,title:c.provider,checked:!!pinned && c.source===pinned.source})))
        case "Балансер":
            return sets(choices.filter(c=>c.source===selected?.source),"balancer").map(c=>({value:c,title:c.balancer,checked:c.balancer===selected?.balancer}))
        case "Озвучка":
            options=choices.filter(c=>c.source===selected?.source && c.balancer===selected?.balancer)
            if (!options.length) options=choices
            return options.map(c=>({value:c,title:c.dub,extra:c.provider+" · "+c.balancer,checked:c.index===selected?.index}))
        case "Качество":
            options = streamSet?.qualities || []
            if (options.length > 1 && !options.some(q => q.value === 0))
                options = [{value:0,label:"Авто · наивысшее доступное"}].concat(options)
            return options.map(q=>({value:q.value,title:q.label,checked:q.value===qualityWanted}))
        case "Скорость":
            return [.5,.75,1,1.25,1.5,1.75,2].map(n=>({value:n,title:n+"×",checked:n===engine.speed}))
        case "Субтитры":
            return [{value:0,title:engine.subtitles?"Скрыть субтитры":"Показать субтитры"},
                {value:1,title:"Следующая дорожка"}]
        case "Сервер":
            return (streamSet?.mirrors || []).map((m,i)=>({value:i,title:m.host,checked:i===mirror}))
        case "Таймер сна":
            return [0,15,30,45,60,90].map(n=>({value:n,title:n?n+" мин":"Выключить",checked:sleepMinutes===n}))
        default: return []
        }
    }
    function apply(value) {
        chooser.close()
        const at = engine.ready ? engine.position : resumePosition
        const stop = engine.ready ? engine.paused : resumePaused
        switch (pane) {
        case "Серии":
            if (value !== episodeIndex) openEpisode(value,playback.episodes[value].position,false)
            break
        case "Источник":
            if (!value) {
                pinned=null
                ++requestToken
                resetRace(true)
                if (engine.ready) save(false)
                resumePosition=at; resumePaused=stop
                selected=null; streamSet=null; engine.stop(); message=""
                startAvailable()
                break
            }
            value = choices.find(c=>c.source===value.source && c.dub===selected?.dub) || value
            chooseManually(value,at,stop)
            break
        case "Балансер":
            value = choices.find(c=>c.source===value.source && c.balancer===value.balancer && c.dub===selected?.dub) || value
            chooseManually(value,at,stop)
            break
        case "Озвучка": chooseManually(value,at,stop); break
        case "Качество": pickQuality(value); break
        case "Скорость": engine.setSpeed(value); break
        case "Субтитры": if (value===0) engine.toggleSubtitles(); else engine.nextSubtitle(); break
        case "Сервер": if (mirror!==value) { save(false);mirror=value;loadMirror(at,stop) } break
        case "Таймер сна":
            sleepClock.stop();sleepMinutes=value
            if (value) sleepClock.restart()
            break
        }
    }

    Timer {id:raceDelay;interval:650;onTriggered:fillRace()}
    Timer {id:hideControls;interval:3100;onTriggered:{if (engine.ready && !engine.paused && !chooser.opened && !docked) controlsVisible=false}}
    Timer {id:loadDeadline;interval:17000;onTriggered:if (!engine.ready) attemptRecovery("Сервер не успел открыть поток. Попробуйте другую озвучку.")}
    Timer {id:bufferDeadline;interval:18000;running: mode!=="closed" && !localFile && engine.ready && engine.waiting && !engine.paused
        onTriggered:attemptRecovery("Загрузка видео остановилась. Попробуйте другой сервер.")}
    Timer {interval:5000;repeat:true;running:mode!=="closed" && engine.ready && !engine.paused;onTriggered:save(false)}
    Timer {id:sleepClock;interval:Math.max(1,sleepMinutes)*60000;onTriggered:{if (!engine.paused) engine.toggle();sleepMinutes=0;setControls()}}

    Shortcut {sequence:"S";enabled:screen.visible&&!!marker&&!chooser.opened;onActivated:skipMarker()}
    Shortcut {sequence:"Space";enabled:screen.visible&&!chooser.opened;onActivated:{engine.toggle();setControls()}}
    Shortcut {sequence:"Left";enabled:screen.visible&&!chooser.opened;onActivated:{engine.seek(engine.position-10);setControls()}}
    Shortcut {sequence:"Right";enabled:screen.visible&&!chooser.opened;onActivated:{engine.seek(engine.position+10);setControls()}}
    Shortcut {sequences:["F","F11"];enabled:screen.visible&&!chooser.opened;onActivated:toggleFullscreen()}
    Shortcut {sequence:"Escape";enabled:screen.visible&&!chooser.opened;onActivated:{if (full) toggleFullscreen();else if (!docked) collapse();else close()}}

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
                        onClicked: if(index!==episodeIndex)openEpisode(index,modelData.position,false)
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
                        if (episodeIndex+1 < (playback?.episodes.length || 0)) {
                            engine.stop()
                            adjacent(1)
                        }
                        else if (!localFile) {message="Серия просмотрена";setControls()}
                    }
                    onPlaybackChanged: {
                        if (ready) {
                            loadDeadline.stop()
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
                            checkOpening()
                        }
                        if(paused && screen.visible) controlsVisible=true
                    }
                }
                MouseArea {
                    anchors.fill:parent; hoverEnabled:true
                    cursorShape: cursorHidden ? Qt.BlankCursor : Qt.ArrowCursor
                    onPositionChanged: setControls()
                    onEntered: setControls()
                    onClicked: {
                        if (docked) {mode="window";setControls()}
                        else if (!controlsVisible) setControls()
                        else {engine.toggle();setControls()}
                    }
                    onDoubleClicked: if (!docked) toggleFullscreen()
                }
                Item {
                    anchors.fill:parent
                    visible: opacity > 0
                    enabled: visible
                    opacity: !docked && (controlsVisible || !engine.ready || chooser.opened) ? 1 : 0
                    Behavior on opacity {NumberAnimation{duration:180}}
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
                            Text {Layout.fillWidth:true;color:"#d7d1dc";text:episode?"Серия "+episode.number+(selected?" · "+selected.dub:""):"";font.pixelSize:13;elide:Text.ElideRight}
                        }
                        FilmButton {glyph:"settings";text:"Картинка и звук";round:true;implicitWidth:43;onClicked:pick("Картинка и звук")}
                        FilmButton {glyph:"close";text:"Закрыть плеер";round:true;implicitWidth:43;onClicked:close()}
                    }
                    Row {
                        anchors.centerIn:parent
                        spacing:full?44:22
                        visible:engine.ready && !engine.waiting && !message
                        FilmButton {text:"↶ 10";round:true;width:54;height:54;anchors.verticalCenter:parent.verticalCenter;onClicked:{engine.seek(engine.position-10);setControls()}}
                        FilmButton {text:engine.paused?"Воспроизвести":"Пауза";glyph:engine.paused?"play":"pause";primary:true;round:true;width:72;height:72;onClicked:{engine.toggle();setControls()}}
                        FilmButton {text:"10 ↷";round:true;width:54;height:54;anchors.verticalCenter:parent.verticalCenter;onClicked:{engine.seek(engine.position+10);setControls()}}
                    }
                    Column {
                        anchors.centerIn:parent
                        width:Math.min(460,parent.width-46)
                        visible: !!message || resolving || engine.waiting || (!engine.ready && !localFile && !supplementsDone)
                        spacing:12
                        BusyIndicator {anchors.horizontalCenter:parent.horizontalCenter;running:!message;visible:running}
                        Text {
                            width:parent.width;color:ink;wrapMode:Text.Wrap;horizontalAlignment:Text.AlignHCenter;font.pixelSize:16
                            text:message || (resolving || !engine.ready ? "Открываем видео…" : "Буферизация…")
                        }
                        Row {
                            anchors.horizontalCenter:parent.horizontalCenter;spacing:8;visible:!!message && !localFile
                            FilmButton {text:"Повторить";onClicked:retry()}
                            FilmButton {text:"Другая озвучка";visible:choices.length>0;onClicked:pick("Озвучка")}
                            FilmButton {text:"Другой источник";visible:sets(choices,"source").length > 1;onClicked:pick("Источник")}
                        }
                    }
                    ColumnLayout {
                        anchors.bottom:parent.bottom; anchors.left:parent.left; anchors.right:parent.right; anchors.margins:14
                        spacing:7
                        FilmButton {Layout.alignment:Qt.AlignRight;text:marker?.opening?"Пропустить опенинг":"Пропустить эндинг";primary:true;visible:!!marker;onClicked:skipMarker()}
                        RowLayout {
                            Layout.fillWidth:true
                            Text {text:host.time(timeline.pressed?timeline.value:engine.position);color:ink;font.pixelSize:13;Layout.preferredWidth:43}
                            Slider {
                                id: timeline
                                Accessible.name:"Позиция видео"
                                Layout.fillWidth:true
                                from:0;to:Math.max(1,engine.duration)
                                value:engine.position
                                live:false
                                onPressedChanged: if(!pressed && engine.ready) {engine.seek(value);setControls()}
                                onMoved: if(!pressed){engine.seek(value);setControls()}
                                background:Rectangle {
                                    x:timeline.leftPadding;y:timeline.topPadding+(timeline.availableHeight-height)/2
                                    width:timeline.availableWidth;height:4;radius:2;color:"#6c6570"
                                    Rectangle {width:parent.width * Math.min(1,Math.max(0,engine.buffered / timeline.to));height:parent.height;color:"#a19aa6";radius:2}
                                    Rectangle {width:timeline.visualPosition*parent.width;height:parent.height;color:accent;radius:2}
                                }
                                handle:Rectangle {
                                    x:timeline.leftPadding+timeline.visualPosition*(timeline.availableWidth-width)
                                    y:timeline.topPadding+(timeline.availableHeight-height)/2
                                    implicitWidth:timeline.pressed?16:12;implicitHeight:implicitWidth
                                    radius:width/2;color:"#f9f8fb"
                                }
                            }
                            Text {text:engine.duration>0?host.time(engine.duration):"—:—";color:ink;font.pixelSize:13}
                            FilmButton {text:full?"Выйти из полноэкранного":"Во весь экран";glyph:full?"restore":"expand";round:true;implicitWidth:40;onClicked:toggleFullscreen()}
                        }
                        RowLayout {
                            visible:full
                            Layout.fillWidth:true
                            FilmButton {text:"Серии";glyph:"episodes";visible:!!playback;onClicked:pick("Серии")}
                            FilmButton {text:"Источник";visible:sets(choices,"source").length>1;onClicked:pick("Источник")}
                            FilmButton {text:"Озвучка";visible:!!playback;onClicked:pick("Озвучка")}
                            FilmButton {text:"Качество";visible:(streamSet?.qualities.length||0)>1;onClicked:pick("Качество")}
                            FilmButton {text:engine.speed+"×";onClicked:pick("Скорость")}
                            Item {Layout.fillWidth:true}
                            FilmButton {text:fill?"Вписать видео":"Заполнить экран";glyph:"expand";onClicked:{fill=!fill;engine.setFill(fill)}}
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
            Flickable {
                visible:!full && !docked
                Layout.fillWidth:true;Layout.preferredHeight:84
                contentWidth: chips.width + 24;contentHeight:height
                boundsBehavior:Flickable.StopAtBounds
                clip:true
                Row {
                    id: chips
                    x:12;y:11;spacing:8
                    Repeater {
                        model: [
                            {label:"Серии",value:episode?"Серия "+episode.number:"",show:!!episode},
                            {label:"Источник",value:selected?.provider || "",show:!!playback},
                            {label:"Балансер",value:selected?.balancer || "",show:!!playback},
                            {label:"Озвучка",value:selected?.dub || "",show:!!playback},
                            {label:"Качество",value:activeQuality?activeQuality+"p":"Авто",show:!!streamSet},
                            {label:"Скорость",value:engine.speed+"×",show:true},
                            {label:"Субтитры",value:engine.subtitles?"Вкл":"Выкл",show:true},
                            {label:"Сервер",value:activeMirror?.host || "",show:(streamSet?.mirrors.length || 0)>1},
                            {label:"Картинка и звук",value:"",show:true},
                            {label:"Таймер сна",value:sleepMinutes?sleepMinutes+" мин":"Выкл",show:true}
                        ]
                        delegate:ItemDelegate {
                            id:chip
                            required property var modelData
                            visible:modelData.show
                            hoverEnabled:true
                            height:58;width:Math.max(96,Math.min(201,Math.max(chipTitle.implicitWidth,chipValue.implicitWidth)+26))
                            background:Rectangle{radius:13;color:chip.hovered?"#2f2934":"#232126";border.width:chip.visualFocus?1:0;border.color:accent}
                            onClicked:pick(modelData.label)
                            contentItem:Column {
                                spacing:3
                                Text{id:chipTitle;text:chip.modelData.label;color:ink;font.pixelSize:13;font.weight:Font.DemiBold}
                                Text{id:chipValue;width:parent.width;text:chip.modelData.value;color:"#d997ad";font.pixelSize:12;elide:Text.ElideRight;visible:!!text}
                            }
                        }
                    }
                    FilmButton {glyph:"previous";text:"Предыдущая серия";round:true;implicitWidth:44;visible:!!episode;enabled:episodeIndex>0;anchors.verticalCenter:parent.verticalCenter;onClicked:adjacent(-1)}
                    FilmButton {glyph:"next";text:"Следующая серия";round:true;implicitWidth:44;visible:!!episode;enabled:episodeIndex+1<(playback?.episodes.length||0);anchors.verticalCenter:parent.verticalCenter;onClicked:adjacent(1)}
                }
                ScrollBar.horizontal: ScrollBar {policy:ScrollBar.AsNeeded}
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
        width: Math.min(430,host.width-38)
        height: Math.min(host.height-42, pane==="Картинка и звук"?365:430)
        padding: 14
        background:Rectangle {radius:18;color:"#201e26";border.color:"#514650";border.width:1}
        enter:Transition {NumberAnimation{property:"opacity";from:0;to:1;duration:150}}
        exit:Transition {NumberAnimation{property:"opacity";from:1;to:0;duration:130}}
        onClosed:setControls()
        contentItem:ColumnLayout {
            spacing:10
            RowLayout {
                Layout.fillWidth:true
                Text{Layout.fillWidth:true;text:pane;color:ink;font.pixelSize:22;font.weight:Font.Bold}
                FilmButton{glyph:"close";round:true;text:"Закрыть";implicitWidth:40;onClicked:chooser.close()}
            }
            Item {
                Layout.fillWidth:true;Layout.fillHeight:true
                ListView {
                    id: options
                    visible:pane!=="Картинка и звук"
                    anchors.fill:parent;clip:true;spacing:5
                    model:menuItems()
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
                    Text {anchors.centerIn:parent;visible:options.count===0;color:gray;text:"Варианты пока недоступны"}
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
        }
    }
}
