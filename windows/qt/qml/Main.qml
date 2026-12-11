import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import QtQuick.Dialogs
import QtQuick.Window
import QtCore
import "DesktopState.js" as DesktopState

ApplicationWindow {
    id: root
    width: 1370
    height: 860
    minimumWidth: 820
    minimumHeight: 560
    visible: true
    title: "AnixQ"
    color:desktopPreferences.highContrast?"#050507":"#09090b"
    palette.windowText:ink
    palette.text:ink
    palette.highlight:pink
    onWidthChanged:if(windowReady && visibility===Window.Windowed && !player.full) geometryClock.restart()
    onHeightChanged:if(windowReady && visibility===Window.Windowed && !player.full) geometryClock.restart()
    onVisibilityChanged:if(windowReady && !player.full && (visibility===Window.Windowed || visibility===Window.Maximized))
        desktopPreferences.maximized=visibility===Window.Maximized
    property url initialVideo: ""
    property string tab: "home"
    property string source: "animelib"
    property string searchSource: "all"
    property var browseCache: ({})
    property var nextPages: ({})
    property string loadedBrowseKey: ""
    property var failedPages: ({})
    property var providerStates: ({})
    property string libraryOrder: "recent"
    property string episodeQuery: ""
    property bool windowReady: false
    property string libraryQuery: ""
    property int bookmarkFilter: 0
    property bool unwatched: false
    property bool reverseEpisodes: false
    property bool synopsisExpanded: false
    property string settingsPage: "Приложение"
    property bool pairing: false
    readonly property bool wideNavigation: width >= 1050
    readonly property int railWidth: wideNavigation ? 186 : 0
    readonly property int bottomInset: wideNavigation ? 0 : 64
    readonly property var visibleLibrary: DesktopState.libraryItems(library[shelf] || [], libraryQuery,
        shelf === "bookmarks" ? bookmarkFilter : 0, libraryOrder)
    readonly property var visibleEpisodes: DesktopState.episodeItems(detail?.episodes || [],unwatched,reverseEpisodes,episodeQuery)
    readonly property var preferences: desktopPreferences
    readonly property var searchHistory: DesktopState.readSearchHistory(desktopPreferences.savedSearches)

    Settings {
        id: desktopPreferences
        category: "WindowsDesktop"
        property bool heroRotation: true
        property int posterDensity: 0
        property bool autoNext: true
        property int seekStep: 10
        property int controlsTimeout: 3
        property string savedSearches:"[]"
        property int savedWidth:1370
        property int savedHeight:860
        property bool maximized:false
        property string startTab:"home"
        property bool highContrast:false
        property bool reduceMotion:false
        property bool autoPages:false
        property int resumeBack:0
        property bool autoSkipEnding:false
    }
    property string query: ""
    property string sort: "popular"
    property int filter: 0
    property int formatFilter: 0
    property int _browseId: 0
    property int _detailId: 0
    property int _hero: 0
    property string browseError: ""
    property bool busy: false
    property bool more: false
    property var titles: []
    property var home: []
    property var library: ({recent: [], bookmarks: [], volume: 80, quality: 0})
    property var accounts: ({})
    property bool syncing: false
    property string syncStatus: ""
    property double lastWriteSync: 0
    property bool syncScheduled: false
    property var detail: null
    property int detailRestore: 0
    property var seed: null
    property string detailError: ""
    property bool detailLoading: false
    property bool resumeWhenOpened: false
    property string shelf: "recent"
    property string pairImage: ""
    property string pairStatus: ""
    property string toastMessage: ""
    property var replies: ({})
    readonly property color ink: "#ffffff"
    readonly property color muted:desktopPreferences.highContrast?"#dedbe4":"#a6a4ae"
    readonly property color pink:desktopPreferences.highContrast?"#ff86a6":"#ff4d7a"
    readonly property color surface:desktopPreferences.highContrast?"#27232d":"#18181b"
    readonly property var sources: [
        {key:"animelib",name:"AnimeLib"},{key:"yummy",name:"YummyAnime"},
        {key:"shiki",name:"Шикимори"},{key:"libria",name:"AniLibria"}]
    readonly property var tabs: [
        {key:"home",name:"Главная",icon:"home"},{key:"catalog",name:"Каталог",icon:"catalog"},
        {key:"search",name:"Поиск",icon:"search"},{key:"library",name:"Медиатека",icon:"library"}]
    readonly property var orders: [
        {key:"popular",name:"Популярные"},{key:"updates",name:"Новые серии"},
        {key:"rating",name:"По рейтингу"},{key:"new",name:"Новинки"}]

    function rpc(method, args, callback) {
        const id = nativeService.request(method, args || {})
        if (callback) replies[id] = callback
        return id
    }
    function toast(message) {
        if (!message) return
        toastMessage = message
        toastClock.restart()
    }
    function nameOf(key) { return sources.find(x=>x.key===key)?.name || key }
    function time(seconds) {
        const n = Math.max(0, Math.floor(seconds || 0))
        const mm = n % 3600 / 60 | 0
        const ss = String(n % 60).padStart(2,"0")
        return n >= 3600 ? Math.floor(n / 3600) + ":" + String(mm).padStart(2,"0") + ":" + ss : mm + ":" + ss
    }

    function browseKey() {
        if (tab==="home") return "home:"+source
        if (tab==="catalog") return ["catalog",source,sort,filter,formatFilter].join(":")
        if (tab==="search") return ["search",searchSource,query.trim()].join(":")
        return ""
    }
    function cacheBrowse() {
        if (!loadedBrowseKey) return
        const old=browseCache[loadedBrowseKey]
        if (old) old.scroll=browser.contentY
    }
    function chooseTab(next) {
        searchDelay.stop()
        if (tab===next && !seed) return
        cacheBrowse()
        clearTitle()
        tab=next
        browser.contentY=0
        showBrowse()
        if (next==="search") Qt.callLater(() => { if (tab==="search" && !seed) searchInput.forceActiveFocus() })
    }
    function showBrowse() {
        const key=browseKey()
        const cached=browseCache[key]
        ++_browseId
        loadedBrowseKey=key
        busy=false; browseError=""; failedPages=({});providerStates=({})
        if (cached) {
            if (tab==="home") {home=cached.items;_hero=0}
            else titles=cached.items
            nextPages=cached.pages;more=Object.keys(nextPages).length>0
            failedPages=cached.failed;providerStates=cached.states
            if (Object.keys(failedPages).length) browseError="Часть каталогов недоступна"
            Qt.callLater(() => {if (loadedBrowseKey===key && !seed) browser.contentY=cached.scroll})
        } else {
            if(tab==="home") {home=[];_hero=0}
            titles=[];nextPages=({});more=false
            browser.contentY=0
            loadBrowse(true)
        }
    }
    function setSource(value) {
        searchDelay.stop()
        cacheBrowse()
        if (tab==="search") searchSource=value
        else if (source!==value) {
            source=value;filter=0;formatFilter=0
            rpc("source",{source:value})
        }
        showBrowse()
    }
    function chooseSearch(value, immediate) {
        cacheBrowse()
        query=value
        ++_browseId
        busy=false
        if (immediate) {searchDelay.stop();submitSearch()}
        else searchDelay.restart()
    }
    function submitSearch() {
        if (tab!=="search") return
        rememberQuery()
        showBrowse()
    }
    function rememberQuery() {
        desktopPreferences.savedSearches=JSON.stringify(DesktopState.recentQueries(searchHistory,query))
    }
    function resetFilters() {
        cacheBrowse()
        sort="popular";filter=0;formatFilter=0
        showBrowse()
    }
    function loadBrowse(reset, retryOnly) {
        if (tab==="library") {
            rpc("library",{},(data,error)=>{if(error) toast(error);else if(data) library=data})
            return
        }
        const currentTab=tab, key=browseKey()
        const term=currentTab==="search"?query.trim():""
        if (currentTab==="search" && term.length<2) return
        const keys=currentTab==="search" && searchSource==="all" ? sources.map(row=>row.key)
            : [currentTab==="search"?searchSource:source]
        const requested=retryOnly ? failedPages : reset ? {} : nextPages
        if (reset) for (const provider of keys) requested[provider]=1
        const active=Object.keys(requested)
        if (!active.length) return
        const previous=currentTab==="home"?home:titles
        const ticket=++_browseId
        loadedBrowseKey=key
        busy=true;browseError=""
        const errors=reset ? {} : Object.assign({},failedPages)
        const states=reset ? {} : Object.assign({},providerStates)
        const pages=retryOnly ? Object.assign({},nextPages) : {}
        let result=reset?[]:previous
        let pending=active.length
        let anySuccess=false
        let primaryMessage=""
        for (const provider of active) states[provider]="loading"
        providerStates=Object.assign({},states)
        function finish() {
            busy=false
            nextPages=pages
            more=currentTab!=="home" && Object.keys(pages).length>0
            failedPages=errors
            const failed=Object.keys(errors)
            if (failed.length)
                browseError=anySuccess || result.length ? "Каталоги недоступны · "+failed.map(nameOf).join(", ") : primaryMessage
            if (anySuccess || browseCache[key]) {
                delete browseCache[key]
                browseCache[key]={items:anySuccess?result:previous,pages:pages,failed:errors,states:states,scroll:Math.max(0,browser.contentY)}
                const cachedKeys=Object.keys(browseCache)
                if(cachedKeys.length>24) delete browseCache[cachedKeys[0]]
            }
        }
        for (const provider of active) {
            const target=requested[provider]
            rpc("catalog",{source:provider,search:term,page:target,sort:currentTab==="home"?"updates":sort,
                status:currentTab==="catalog"?filter:0,kind:currentTab==="catalog"?formatFilter:0},
                (data,error) => {
                    if (ticket!==_browseId || key!==browseKey()) return
                    if (error) {
                        states[provider]="error"
                        errors[provider]=target
                        primaryMessage=error
                    } else {
                        const items=data || []
                        anySuccess=true
                        states[provider]=items.length?"ready":"empty"
                        delete errors[provider]
                        if (currentTab!=="home" && items.length>=20) pages[provider]=target+1
                        result=currentTab==="search" && searchSource==="all"
                            ? DesktopState.preferredTitles(result,items,keys)
                            : DesktopState.mergeTitles(result,items)
                        if (currentTab==="home") {
                            home=result
                            if (_hero>=Math.min(home.length,5)) _hero=0
                        } else titles=result
                    }
                    providerStates=Object.assign({},states)
                    if (--pending===0) finish()
                })
        }
    }
    function refresh() { loadBrowse(true) }
    function updateLibrary(method,title,extra) {
        rpc(method,Object.assign({title:title},extra || {}),(data,error)=>{if(error) toast(error);else if(data) library=data})
    }
    function isPinned(title) { return !!title && (library.pins||[]).some(row=>row.title.key===title.key) }
    function resumeLast() {
        const last=library.recent[0]
        if(last) openTitle(last.title,true)
    }
    function shiftHero(step) {
        const count=Math.min(home.length,5)
        if (count) _hero=(_hero+step+count)%count
    }
    function clearTitle() {
        ++_detailId
        if(seed) {
            const restore=detailRestore, origin=tab
            Qt.callLater(()=>{if(!seed && tab===origin) browser.contentY=restore})
        }
        detail = null; seed = null; detailLoading = false; resumeWhenOpened = false
    }
    function openTitle(item, resume) {
        if (!item) return
        if(!seed) detailRestore=browser.contentY
        unwatched=false; synopsisExpanded=false;episodeQuery=""
        seed = item; detail = null; detailError = ""; detailLoading = true; resumeWhenOpened = !!resume
        detailsScroll.contentY = 0
        const ticket = ++_detailId
        rpc("detail", {title:item}, (data,error) => {
            if (ticket !== _detailId) return
            detailLoading = false
            if (error) { detailError = error; return }
            detail = data
            if (resumeWhenOpened && detail.episodes.length) playSuggested()
        })
    }
    function suggested() {
        if (!detail || !detail.episodes.length) return 0
        const last = library.recent.find(r => r.title.key === detail.title.key)
        if (!last) return 0
        const index = detail.episodes.findIndex(e=>Number(e.number)===Number(last.episode.number))
        return Math.max(0, Math.min(detail.episodes.length - 1, index + (last.finished ? 1 : 0)))
    }
    function playSuggested() { if (detail && detail.episodes.length) player.openTitle(detail,suggested()) }
    function syncLibrary(interactive) {
        if (!accounts.github || syncing) return
        syncScheduled=false
        syncing=true
        syncStatus="Синхронизация…"
        rpc("sync", {}, (data,error) => {
            syncing=false
            syncStatus=error || "Синхронизировано"
            if (error) {
                if (interactive) toast(error)
            } else if (data) {
                lastWriteSync=Date.now()
                library=data
            }
        })
    }
    function syncAfterPlayback() {
        if (!accounts.github || syncScheduled) return
        syncScheduled=true
        writeSyncClock.interval=Math.max(1000,60000-(Date.now()-lastWriteSync))
        writeSyncClock.start()
    }

    Connections {
        target: nativeService
        function onResponse(id, data, error) {
            const cb = root.replies[id]
            delete root.replies[id]
            if (cb) cb(data,error)
        }
        function onEvent(data) {
            if (data.event === "pair" && settings.opened) pairStatus = data.message
            if (data.event === "accounts") { accounts = data.data; pairImage = ""; syncLibrary() }
            player.serviceEvent(data)
        }
        function onProblem(message) { root.toast(message) }
    }
    Component.onCompleted: {
        width=Math.max(minimumWidth,Math.min(desktopPreferences.savedWidth,Screen.desktopAvailableWidth))
        height=Math.max(minimumHeight,Math.min(desktopPreferences.savedHeight,Screen.desktopAvailableHeight))
        tab=tabs.some(row=>row.key===desktopPreferences.startTab)?desktopPreferences.startTab:"home"
        if(desktopPreferences.maximized && !initialVideo.toString()) showMaximized()
        windowReady=true
        rpc("init", {}, (data,error) => {
            if (error) { toast(error); return }
            library = data.library; accounts = data.accounts
            source = library.source || "animelib"; searchSource = "all"
            player.setInitialVolume(library.volume)
            showBrowse()
            if (accounts.github) syncLibrary()
        })
        if (initialVideo.toString()) player.openFile(initialVideo)
    }
    onClosing:{saveWindowSize();player.save(false);nativeService.flush()}
    function saveWindowSize() {
        if(visibility===Window.Windowed && !player.full) {
            desktopPreferences.savedWidth=width;desktopPreferences.savedHeight=height
        }
    }
    Timer {id:geometryClock;interval:300;onTriggered:saveWindowSize()}
    Timer {id:pageClock;interval:330;onTriggered:if(desktopPreferences.autoPages && browser.atYEnd && !busy && more && !seed) loadBrowse(false)}
    Timer { id: searchDelay; interval: 310; onTriggered: {if(tab==="search") root.showBrowse()} }
    Timer { id: toastClock; interval: 4600; onTriggered: toastMessage = "" }
    Timer { id:writeSyncClock; onTriggered:{syncScheduled=false;syncLibrary(false)} }
    Timer { interval: 120000; running: accounts.github === true; repeat: true; onTriggered: syncLibrary() }
    Timer {
        interval: 8000; repeat: true; running: desktopPreferences.heroRotation && !desktopPreferences.reduceMotion && tab === "home" && !seed && !heroHover.hovered && home.length > 1 && player.mode !== "window"
        onTriggered: shiftHero(1)
    }
    Shortcut {
        sequence: "Escape"
        enabled: player.mode !== "window" && !settings.opened && !!seed
        onActivated: clearTitle()
    }

    Shortcut {sequence:"Ctrl+K";enabled:player.mode!=="window" && !settings.opened
        onActivated:{chooseTab("search");searchInput.forceActiveFocus();searchInput.selectAll()}}
    Shortcut {sequence:"Ctrl+,";enabled:!settings.opened && !help.opened && player.mode!=="window";onActivated:settings.open()}
    Shortcut {sequence:"F1";enabled:!settings.opened && !help.opened;onActivated:help.open()}
    Shortcut {sequence:"Ctrl+Shift+P";enabled:player.mode!=="window" && !settings.opened && !help.opened && !!library.recent.length;onActivated:resumeLast()}
    Shortcut {sequence:"Ctrl+O";enabled:!settings.opened;onActivated:filePicker.open()}
    Shortcut {sequence:"Ctrl+R";enabled:!seed && player.mode!=="window" && !settings.opened && !busy;onActivated:refresh()}
    Repeater {
        model:tabs
        Item {
            id:tabShortcut
            required property int index
            required property var modelData
            Shortcut {
                sequence:"Alt+"+(tabShortcut.index+1)
                enabled:player.mode!=="window" && !settings.opened
                onActivated:chooseTab(tabShortcut.modelData.key)
            }
        }
    }
    Flickable {
        id: browser
        anchors.fill: parent
        anchors.leftMargin:railWidth
        anchors.bottomMargin:bottomInset
        contentWidth: width
        contentHeight: body.implicitHeight + 34
        clip: true
        visible: !seed
        boundsBehavior: Flickable.StopAtBounds
        ScrollBar.vertical: ScrollBar { policy: ScrollBar.AsNeeded }
        onAtYEndChanged:if(atYEnd && (tab==="catalog" || tab==="search") && !seed
            && contentHeight>height && desktopPreferences.autoPages && more && !busy) pageClock.restart()
        Column {
            id: body
            x:(browser.width-width)/2
            width:Math.min(1600,browser.width-52)
            spacing: 20
            RowLayout {
                width: parent.width
                height: 68
                Text {
                    text: tab === "home" ? "AnixQ" : tabs.find(t=>t.key===tab)?.name || ""
                    color: ink; font.pixelSize: 33; font.weight: Font.Black
                    Layout.fillWidth: true
                }
                FilmButton {glyph:"play";text:"Продолжить";visible:tab==="home" && !!library.recent.length;onClicked:resumeLast()}
                FilmButton { glyph:"search"; text:"Поиск";visible:tab!=="search";onClicked:chooseTab("search") }
                FilmButton { glyph:"refresh"; text:"Обновить";round:true;enabled:!busy;onClicked:refresh() }
                FilmButton { glyph:"settings";text:"Настройки";visible:!wideNavigation;onClicked:settings.open() }
            }

            Item {
                id: spotlight
                width: parent.width
                height: Math.max(270, Math.min(410, root.height * .44))
                visible: tab === "home" && home.length > 0
                property var chosen: home[_hero] || null
                HoverHandler {id:heroHover}
                Poster { anchors.fill: parent; url: spotlight.chosen?.cover || ""; wide: true }
                FilmButton {z:2;glyph:"back";text:"Предыдущий тайтл";round:true;visible:home.length>1;anchors.left:parent.left;anchors.leftMargin:13;anchors.verticalCenter:parent.verticalCenter;onClicked:shiftHero(-1)}
                FilmButton {z:2;glyph:"chevron";text:"Следующий тайтл";round:true;visible:home.length>1;anchors.right:parent.right;anchors.rightMargin:13;anchors.verticalCenter:parent.verticalCenter;onClicked:shiftHero(1)}
                Rectangle {
                    anchors.fill: parent; radius: 14
                    gradient: Gradient {
                        GradientStop {position:0; color:"#24100d17"}
                        GradientStop {position:.30; color:"#11050509"}
                        GradientStop {position:1; color:"#f008080b"}
                    }
                }
                Column {
                    anchors.bottom: parent.bottom; anchors.horizontalCenter: parent.horizontalCenter
                    anchors.bottomMargin: 25; width: parent.width - 46; spacing: 8
                    Text { width: parent.width; text: spotlight.chosen?.provider || ""; color: "#ff9bb5"; font.pixelSize: 13; font.weight: Font.Bold; horizontalAlignment: Text.AlignHCenter }
                    Text {
                        width: parent.width
                        text: spotlight.chosen?.name || ""
                        color: ink; font.weight: Font.Black; font.pixelSize: root.width < 1020 ? 34 : 43
                        wrapMode: Text.Wrap; maximumLineCount: 2; horizontalAlignment: Text.AlignHCenter; elide: Text.ElideRight
                    }
                    Text { width: parent.width; text: [spotlight.chosen?.kind,spotlight.chosen?.year].filter(Boolean).join("  •  "); color: "#d8d1de"; font.pixelSize: 14; horizontalAlignment: Text.AlignHCenter }
                    FilmButton { anchors.horizontalCenter: parent.horizontalCenter; width: 164; primary: true; glyph: "play"; text: "Смотреть"; onClicked: root.openTitle(spotlight.chosen,false) }
                    Row {
                        anchors.horizontalCenter: parent.horizontalCenter; spacing: 5
                        Repeater {
                            model: Math.min(home.length, 5)
                            Rectangle {
                                required property int index
                                width: _hero === index ? 17 : 7; height: 7; radius: 4
                                color: _hero === index ? "#ffffff" : "#8e8793"
                                Behavior on width { NumberAnimation { duration: desktopPreferences.reduceMotion?0:160 } }
                                TapHandler { onTapped: _hero = parent.index }
                            }
                        }
                    }
                }
            }

            Column {
                width: parent.width
                spacing: 12
                visible: tab === "home" && library.recent.length > 0
                Text { text: "Продолжить просмотр"; color: ink; font.pixelSize: 24; font.weight: Font.Bold }
                Flow {
                    width: parent.width; spacing: 10
                    Repeater {
                        model: library.recent.slice(0,3)
                        delegate: Rectangle {
                            required property var modelData
                            width: (body.width - 20) / 3; height: 80; radius: 14; color: continueTap.hovered ? "#23232a" : surface
                            HoverHandler {id:continueTap}
                            TapHandler { onTapped: root.openTitle(modelData.title,true) }
                            Poster { x: 8; y: 8; width: 45; height: 64; url: modelData.title.cover || "" }
                            Column {
                                x: 65; y: 13; width: parent.width - 115; spacing: 5
                                Text { width: parent.width; text: modelData.title.name; font.pixelSize: 15; font.weight: Font.Bold; elide: Text.ElideRight; color: ink }
                                Text { width: parent.width; text: "Серия " + modelData.episode.number + " · " + time(modelData.position); font.pixelSize: 12; color: muted }
                                Rectangle { width: parent.width; height: 3; color: "#47424d"; radius: 2
                                    Rectangle { width: parent.width * Math.min(1, modelData.position / Math.max(1, modelData.duration)); height: parent.height; radius: 2; color: pink }
                                }
                            }
                            Glyph { anchors.right: parent.right; anchors.rightMargin: 14; anchors.verticalCenter: parent.verticalCenter; name: "play"; ink: pink }
                        }
                    }
                }
            }

            Column {
                visible: tab === "catalog" || tab === "search"
                width: parent.width; spacing: 10
                Rectangle {
                    visible: tab === "search"; width: parent.width; height: 48; radius: 14; color: surface
                    Glyph { anchors.left: parent.left; anchors.leftMargin: 13; anchors.verticalCenter: parent.verticalCenter; name: "search"; ink: pink }
                    TextField {
                        id: searchInput
                        x:48;width:parent.width-104;height:parent.height
                        placeholderText: "Название аниме"
                        placeholderTextColor: muted
                        color: ink; font.pixelSize: 16; selectByMouse: true
                        text: query
                        background: Item {}
                        onTextEdited:chooseSearch(text,false)
                        onAccepted:{searchDelay.stop();submitSearch()}
                    }
                    FilmButton {
                        anchors.right:parent.right;anchors.rightMargin:5;anchors.verticalCenter:parent.verticalCenter
                        glyph:"close";round:true;text:"Очистить поиск";visible:!!query
                        onClicked:{chooseSearch("",true);searchInput.forceActiveFocus()}
                    }
                }
                Flow {
                    visible:tab==="search" && searchInput.activeFocus && DesktopState.searchSuggestions(searchHistory,query).length>0
                    width:parent.width;spacing:7
                    Repeater {
                        model:DesktopState.searchSuggestions(searchHistory,query)
                        FilmButton {required property string modelData;text:modelData;onClicked:chooseSearch(modelData,true)}
                    }
                    FilmButton {text:"Очистить недавние";onClicked:desktopPreferences.savedSearches="[]"}
                }
                Flow {
                    width: parent.width; spacing: 8
                    Repeater {
                        model: tab==="search"?[{key:"all",name:"Все каталоги"}].concat(sources):sources
                        FilmButton { required property var modelData; text: modelData.name; chosen: (tab==="search" ? searchSource : source)===modelData.key; onClicked: setSource(modelData.key) }
                    }
                }
                Flow {
                    visible: tab === "catalog" && source !== "libria"
                    width: parent.width; spacing: 8
                    ComboBox {
                        id: sorting
                        model: orders.map(o=>o.name)
                        currentIndex: orders.findIndex(o=>o.key===sort)
                        implicitWidth: 172
                        palette.text: ink
                        background: Rectangle { radius: 11; color: surface }
                        onActivated:{cacheBrowse();sort=orders[currentIndex].key;showBrowse()}
                    }
                    ComboBox {
                        model: ["Все форматы","Сериалы","Фильмы","OVA","ONA","Спешлы"]
                        implicitWidth: 144
                        palette.text: ink
                        background: Rectangle { radius: 11; color: surface }
                        currentIndex: [0,16,17,20,21,19].indexOf(formatFilter)
                        onActivated:{cacheBrowse();formatFilter=[0,16,17,20,21,19][currentIndex];showBrowse()}
                    }
                    Repeater {
                        model: ["Онгоинги","Вышедшие","Анонсы"]
                        FilmButton {
                            required property int index
                            required property string modelData
                            text: modelData; chosen: filter === index + 1
                            onClicked:{cacheBrowse();filter=chosen?0:index+1;showBrowse()}
                        }
                    }
                    FilmButton {text:"Сбросить";visible:sort!=="popular" || filter!==0 || formatFilter!==0;onClicked:resetFilters()}
                }
                Flow {
                    width:parent.width;spacing:10;visible:tab==="search" && searchSource==="all" && Object.keys(providerStates).length>0
                    Repeater {
                        model:sources.filter(row=>providerStates[row.key])
                        Text {
                            required property var modelData
                            readonly property string providerState:providerStates[modelData.key]
                            text:modelData.name+" · "+({loading:"поиск",ready:"готово",empty:"пусто",error:"ошибка"})[providerState]
                            color:providerState==="error"?pink:muted;font.pixelSize:12
                        }
                    }
                }
                Text {
                    visible:tab==="search" && query.trim().length>=2 && titles.length>0
                    text:"Найдено "+titles.length+(more?" и ещё":"");color:muted;font.pixelSize:13
                }
            }

            RowLayout {
                width: parent.width
                visible: tab === "home" || tab === "library"
                Text {
                    Layout.fillWidth: true; text: tab === "home" ? "Новые серии" : "Моё"
                    color: ink; font.pixelSize: 24; font.weight: Font.Bold
                }
                FilmButton { visible: tab === "home"; text: "Весь каталог"; onClicked: chooseTab("catalog") }
                FilmButton {visible: tab === "library"; text: "История"; chosen: shelf === "recent"; onClicked: shelf = "recent"}
                FilmButton {visible: tab === "library"; text: "Закладки"; chosen: shelf === "bookmarks"; onClicked: shelf = "bookmarks"}
                FilmButton {visible: tab === "library"; text:"Закреплённые";chosen:shelf==="pins";onClicked:shelf="pins"}
                FilmButton {visible: tab === "library"; text:"Скрытые";chosen:shelf==="hidden";onClicked:shelf="hidden"}
            }

            RowLayout {
                width:parent.width;visible:tab==="library";spacing:12
                TextField {
                    Layout.fillWidth:true;placeholderText:"Найти в медиатеке";text:libraryQuery
                    onTextEdited:libraryQuery=text
                }
                ComboBox {
                    visible:shelf==="bookmarks"
                    model:["Все статусы","Смотрю","Запланировано","Просмотрено"]
                    currentIndex:[0,22,23,24].indexOf(bookmarkFilter)
                    onActivated:bookmarkFilter=[0,22,23,24][currentIndex]
                }
                ComboBox {model:["Недавние","По названию"];currentIndex:libraryOrder==="title"?1:0;onActivated:libraryOrder=currentIndex?"title":"recent"}
            }

            Column {
                visible: busy || !!browseError || ((tab === "search" || tab==="catalog") && !titles.length)
                    || (tab === "library" && !visibleLibrary.length)
                width: parent.width
                spacing: 9
                BusyIndicator { running: busy; visible: running; anchors.horizontalCenter: parent.horizontalCenter }
                Text {
                    visible: !busy
                    width: parent.width; wrapMode: Text.Wrap; horizontalAlignment: Text.AlignHCenter
                    color: muted; font.pixelSize: 14
                    text: browseError || (tab === "library" ? (libraryQuery || (shelf==="bookmarks" && bookmarkFilter) ? "Ничего не найдено" : "Здесь появятся сохранённые тайтлы") :
                        (tab==="search" && query.trim().length < 2 ? "Введите название тайтла" : "Ничего не найдено"))
                }
                FilmButton { visible: !!browseError; text: "Повторить"; anchors.horizontalCenter: parent.horizontalCenter; onClicked:loadBrowse(false,true) }
            }

            Grid {
                id: posters
                width: parent.width
                columns:Math.max(3,Math.floor(width/[178,144,222][desktopPreferences.posterDensity]))
                spacing: 14
                Repeater {
                    model:tab==="home"?home.slice(0,14).map(title=>({title:title}))
                        :tab==="library"?visibleLibrary:titles.map(title=>({title:title}))
                    delegate: ItemDelegate {
                        id: tile
                        required property var modelData
                        width: (posters.width - (posters.columns - 1) * posters.spacing) / posters.columns
                        height:cover.height+60
                        Accessible.name:modelData.title.name
                        hoverEnabled: true
                        background: Rectangle { radius: 13; color: tile.hovered ? "#19171e" : "transparent"; border.width: tile.visualFocus ? 1 : 0; border.color: pink }
                        onClicked:{
                            if(tab==="search") rememberQuery()
                            openTitle(modelData.title,false)
                        }
                        contentItem: Item {
                            Poster {
                                id: cover
                                width: tile.width; height: width * 1.39
                                url: tile.modelData.title.cover || ""; zoomed: tile.hovered
                                Rectangle {
                                    visible: Number(tile.modelData.title.rating)>0
                                    x:8;y:8;width:45;height:24;radius:7;color:"#e3141218"
                                    Text { anchors.centerIn: parent; text: Number(tile.modelData.title.rating).toFixed(1); font.pixelSize: 12; font.weight: Font.Bold; color: "#ffe19c" }
                                }
                                Rectangle {
                                    anchors.bottom:parent.bottom;width:parent.width;height:4;color:"#564350"
                                    visible:Number(tile.modelData.duration)>0
                                    Rectangle {height:parent.height;width:parent.width*Math.min(1,tile.modelData.position/Math.max(1,tile.modelData.duration));color:pink}
                                }
                            }
                            FilmButton {
                                anchors.right:cover.right;anchors.bottom:cover.bottom;anchors.margins:7
                                round:true;glyph:shelf==="hidden"?"restore":"play";text:shelf==="hidden"?"Вернуть в историю":"Продолжить"
                                visible:tab==="library" && (shelf==="recent" || shelf==="hidden")
                                onClicked:{
                                    if(shelf==="hidden") updateLibrary("restoreHistory",tile.modelData.title)
                                    else openTitle(tile.modelData.title,true)
                                }
                            }
                            Text {
                                x:3;y:cover.height + 5;width: tile.width-6; text: tile.modelData.title.name
                                wrapMode: Text.Wrap; maximumLineCount:2; elide:Text.ElideRight
                                color:ink;font.pixelSize:14;font.weight:Font.DemiBold
                            }
                            Text {
                                x:3;y:cover.height+42;width:tile.width-6;color:muted;font.pixelSize:12;elide:Text.ElideRight
                                text:tile.modelData.episode ? "Серия "+tile.modelData.episode.number+" · "+time(tile.modelData.position)
                                    :[tile.modelData.title.year,tile.modelData.title.kind,tab==="search"?tile.modelData.title.provider:""].filter(Boolean).join(" · ")
                            }
                        }
                    }
                }
            }
            FilmButton { visible: more && !busy && (tab==="catalog" || tab==="search"); text:"Загрузить ещё"; anchors.horizontalCenter: parent.horizontalCenter; onClicked: loadBrowse(false) }
        }
    }

    Flickable {
        id: detailsScroll
        anchors.fill: parent; anchors.leftMargin:railWidth
        anchors.bottomMargin:bottomInset
        visible: !!seed; clip: true
        contentWidth: width; contentHeight: titleBody.implicitHeight + 34
        boundsBehavior: Flickable.StopAtBounds
        ScrollBar.vertical: ScrollBar {}
        Column {
            id: titleBody
            x:(detailsScroll.width-width)/2;width:Math.min(1600,detailsScroll.width-52);spacing:17
            RowLayout {
                height:63;width:parent.width
                FilmButton {glyph:"back";text:"Назад";onClicked:clearTitle()}
                Item {Layout.fillWidth:true}
                FilmButton {text:"Скрыть из истории";visible:library.recent.some(row=>row.title.key===seed?.key);onClicked:updateLibrary("hideHistory",seed)}
                FilmButton {glyph:"pin";round:true;text:isPinned(seed)?"Открепить":"Закрепить";chosen:isPinned(seed)
                    onClicked:updateLibrary("pinTitle",seed,{enabled:!isPinned(seed)})}
                FilmButton {round:true;text:seed?.url?"Копировать ссылку":"Копировать название";glyph:"link";visible:!!seed
                    onClicked:{nativeService.copyText(seed.url || seed.name);toast(seed.url?"Ссылка скопирована":"Название скопировано")}}
            }
            Item {
                id: titleBanner
                width: parent.width; height: 274
                property var item: detail?.title || seed
                Poster { anchors.fill: parent; url: titleBanner.item?.cover || ""; wide: true }
                Rectangle {
                    anchors.fill: parent; radius: 14
                    gradient: Gradient {
                        GradientStop {position:0;color:"#80330d19"}
                        GradientStop {position:1;color:"#f50b0a10"}
                    }
                }
                Poster {
                    x: 19; y: 17; width: 159; height: 235
                    url: titleBanner.item?.cover || ""
                }
                Column {
                    id: titleSummary
                    x: 198; width: parent.width - x - 20
                    anchors.bottom: parent.bottom; anchors.bottomMargin: 22; spacing: 11
                    Text { color:"#f3a5bd";text:[titleBanner.item?.provider,titleBanner.item?.year,titleBanner.item?.kind,
                        titleBanner.item?.rating ? "★ "+Number(titleBanner.item.rating).toFixed(1) : "",
                        titleBanner.item?.age].filter(Boolean).join(" · ");font.pixelSize:14 }
                    Text { width:parent.width;color:ink;font.weight:Font.Black;font.pixelSize:34;text:titleBanner.item?.name || "";wrapMode:Text.Wrap;maximumLineCount:2;elide:Text.ElideRight }
                    FilmButton {text:"Копировать оригинальное название";visible:!!titleBanner.item?.original && titleBanner.item.original!==titleBanner.item.name
                        onClicked:{nativeService.copyText(titleBanner.item.original);toast("Название скопировано")}}
                    Flow {
                        width: parent.width; spacing: 8
                        FilmButton {
                            glyph: "play"; primary: true; enabled: !!detail?.episodes.length
                            text: !detail?.episodes.length ? "Смотреть" : (detail.episodes[suggested()].position > 1 && !detail.episodes[suggested()].finished ? "Продолжить · серия " : "Смотреть · серия ") + detail.episodes[suggested()].number
                            onClicked: playSuggested()
                        }
                        FilmButton { glyph:"library"; text: detail?.bookmark ? "В закладках" : "В закладки"; enabled: !!detail; onClicked: bookMenu.open() }
                    }
                }
            }
            BusyIndicator { running: detailLoading; visible: running; anchors.horizontalCenter: parent.horizontalCenter }
            Text {
                visible: !!detailError || !!detail?.issue
                width:parent.width; color:"#ffa4bc"; wrapMode:Text.Wrap
                text:detailError || detail?.issue || ""
            }
            FilmButton { visible: !!detailError; text:"Повторить"; onClicked: openTitle(seed,false) }
            Flow {
                width:parent.width; spacing:8
                Repeater {
                    model: detail?.title.genres || []
                    delegate: Rectangle {
                        required property string modelData
                        radius: 12; height: 28; width: genre.implicitWidth + 18; color:"#24222a"
                        Text { id:genre;anchors.centerIn:parent;color:"#e5dbe7";text:modelData;font.pixelSize:12 }
                    }
                }
            }
            RowLayout {
                width:parent.width;visible:!!detail?.episodes.length
                Text {
                    Layout.fillWidth:true;color:ink;font.pixelSize:22;font.weight:Font.Bold
                    text:"Эпизоды  ·  "+(detail?.episodes.filter(ep=>ep.finished).length || 0)+" из "+(detail?.episodes.length || 0)
                }
                FilmButton {text:"Непросмотренные";chosen:unwatched;onClicked:unwatched=!unwatched}
                FilmButton {text:reverseEpisodes?"Сначала новые":"Сначала старые";onClicked:reverseEpisodes=!reverseEpisodes}
            }
            RowLayout {
                width:parent.width;visible:!!detail?.episodes.length
                TextField {Layout.fillWidth:true;placeholderText:"Номер или название серии";text:episodeQuery;onTextEdited:episodeQuery=text}
                FilmButton {
                    text:"К непросмотренной серии";visible:detail?.episodes.some(ep=>!ep.finished) || false
                    onClicked:{
                        episodeQuery=""
                        const index=detail.episodes.findIndex(ep=>!ep.finished)
                        Qt.callLater(()=>{const card=episodeRepeater.itemAt(visibleEpisodes.findIndex(row=>row.index===index))
                            if(card){detailsScroll.contentY=Math.min(detailsScroll.contentHeight-detailsScroll.height,episodesGrid.y+card.y-12);card.forceActiveFocus()}})
                    }
                }
            }
            Text {text:"Нет подходящих серий";color:muted;visible:!!detail?.episodes.length && !visibleEpisodes.length}
            Grid {
                id: episodesGrid
                width:parent.width;spacing:8;columns:Math.max(3,Math.floor(width/166))
                Repeater {
                    id:episodeRepeater
                    model:visibleEpisodes
                    delegate: ItemDelegate {
                        required property var modelData
                        readonly property var episode:modelData.episode
                        width:(episodesGrid.width-(episodesGrid.columns-1)*8)/episodesGrid.columns;height:55
                        onClicked:player.openTitle(root.detail,modelData.index)
                        background:Rectangle {
                            radius:12;color:parent.hovered?"#302832":surface;border.color:pink;border.width:parent.visualFocus?1:0
                            Rectangle {anchors.bottom:parent.bottom;width:parent.width*Math.min(1,episode.finished?1:episode.position/Math.max(1,episode.duration));height:3;radius:2;color:pink}
                        }
                        contentItem: RowLayout {
                            spacing: 8
                            Text {text:"Серия "+episode.number;color:ink;font.pixelSize:14;font.weight:Font.DemiBold;Layout.fillWidth:true;elide:Text.ElideRight}
                            Text {text:episode.finished?"✓":(episode.position>0?time(episode.position):"");color:pink;font.pixelSize:12}
                        }
                    }
                }
            }
            Text {text:"О тайтле";color:ink;font.pixelSize:22;font.weight:Font.Bold;visible:!!detail?.title.synopsis}
            Text {
                id: synopsis
                width:parent.width;color:"#c4bec9";text:detail?.title.synopsis || "";font.pixelSize:16
                lineHeight:1.28;wrapMode:Text.Wrap;visible:!!text;textFormat:Text.PlainText
                maximumLineCount:synopsisExpanded?2147483647:5;elide:Text.ElideRight
            }
            FilmButton {text:synopsisExpanded?"Свернуть описание":"Читать полностью";visible:synopsis.visible && (synopsis.truncated || synopsisExpanded);onClicked:synopsisExpanded=!synopsisExpanded}
        }
    }

    FilmButton {
        anchors.right:parent.right;anchors.rightMargin:22
        anchors.bottom:parent.bottom;anchors.bottomMargin:bottomInset+17
        z:5;glyph:"up";text:"К началу";round:true
        visible:!seed && browser.contentY>browser.height && player.mode==="closed"
        onClicked:browser.contentY=0
    }

    Rectangle {
        id: bottomTabs
        visible:!wideNavigation
        anchors.bottom: parent.bottom; width:parent.width;height:64; color:"#161619"; z: 2
        Rectangle { width:parent.width;height:1;color:"#343039" }
        RowLayout {
            anchors.fill:parent; anchors.leftMargin:22; anchors.rightMargin:22; spacing:8
            Repeater {
                model: tabs
                ItemDelegate {
                    id: nav
                    required property var modelData
                    Layout.fillWidth:true; Layout.fillHeight:true
                    hoverEnabled:true
                    Accessible.name:modelData.name
                    onClicked:chooseTab(modelData.key)
                    background: Rectangle {radius:14;color:nav.hovered?"#25232b":"transparent";border.width:nav.visualFocus?1:0;border.color:pink}
                    contentItem: Column {
                        spacing:3; topPadding:4
                        Glyph {name:nav.modelData.icon;anchors.horizontalCenter:parent.horizontalCenter; width:23;height:23;ink:tab===nav.modelData.key?pink:muted}
                        Text {text:nav.modelData.name;anchors.horizontalCenter:parent.horizontalCenter;color:tab===nav.modelData.key?pink:muted;font.pixelSize:12;font.weight:Font.DemiBold}
                    }
                }
            }
        }
    }

    Rectangle {
        visible:wideNavigation
        anchors.left:parent.left;anchors.top:parent.top;anchors.bottom:parent.bottom;width:railWidth
        color:"#141216";z:2
        Rectangle {anchors.right:parent.right;width:1;height:parent.height;color:"#302832"}
        ColumnLayout {
            anchors.fill:parent;anchors.margins:13;spacing:6
            Text {text:"AnixQ";color:ink;font.pixelSize:25;font.weight:Font.Black;Layout.leftMargin:10;Layout.topMargin:10;Layout.bottomMargin:16}
            Repeater {
                model:tabs
                ItemDelegate {
                    id: railItem
                    required property var modelData
                    Layout.fillWidth:true;implicitHeight:48
                    Accessible.name:modelData.name
                    onClicked:chooseTab(modelData.key)
                    background:Rectangle {radius:12;color:tab===railItem.modelData.key?"#3b2232":railItem.hovered?"#252127":"transparent";border.width:railItem.visualFocus?1:0;border.color:pink}
                    contentItem:RowLayout {
                        spacing:10
                        Glyph {name:railItem.modelData.icon;ink:tab===railItem.modelData.key?pink:muted;width:20;height:20}
                        Text {text:railItem.modelData.name;color:tab===railItem.modelData.key?ink:muted;font.pixelSize:14;Layout.fillWidth:true}
                    }
                }
            }
            Item {Layout.fillHeight:true}
            FilmButton {Layout.fillWidth:true;glyph:"settings";text:"Настройки";onClicked:settings.open()}
        }
    }

    Dialog {
        id: bookMenu
        anchors.centerIn: parent
        title: "Закладки"
        modal: true
        width: 390
        palette.windowText: ink
        background: Rectangle { radius:18;color:"#201f25" }
        contentItem: Column {
            spacing: 7
            Repeater {
                model: [{id:22,name:"Смотрю"},{id:23,name:"Запланировано"},{id:24,name:"Просмотрено"},{id:null,name:"Убрать закладку"}]
                FilmButton {
                    required property var modelData
                    width:parent.width; text:modelData.name
                    onClicked: {
                        const status = modelData.id
                        rpc("bookmark",{title:detail.title,status:status},(data,error)=>{
                            if (error) toast(error)
                            else { library=data; if (detail) detail=Object.assign({},detail,{bookmark:status}) }
                        })
                        bookMenu.close()
                    }
                }
            }
        }
    }

    Dialog {
        id:help
        anchors.centerIn:parent
        title:"Клавиши AnixQ"
        modal:true;standardButtons:Dialog.Close
        width:Math.min(570,root.width-32);height:Math.min(485,root.height-52)
        palette.windowText:ink
        background:Rectangle {radius:19;color:surface}
        contentItem:ScrollView {
            contentWidth:availableWidth;clip:true
            Column {
                width:parent?parent.width:0;spacing:5
                Repeater {
                    model:[["Alt+1…4","Разделы"],["Ctrl+K","Поиск"],["Ctrl+Shift+P","Продолжить последнее"],["Ctrl+,","Настройки"],
                        ["Ctrl+R","Обновить"],["Ctrl+O","Открыть файл"],["Пробел","Пауза"],["← / →","Перемотка"],["Ctrl+Z","Отмена перемотки"],
                        ["Home / End","Начало / последние 15 секунд"],["Alt+← / →","Предыдущая / следующая серия"],["S","Пропустить фрагмент"],
                        ["M","Звук"],["Ctrl+I","Сведения о воспроизведении"],["F11","Полный экран"]]
                    RowLayout {
                        width:parent.width;spacing:10
                        required property var modelData
                        Text {text:modelData[0];color:pink;Layout.preferredWidth:154;font.pixelSize:13}
                        Text {text:modelData[1];color:ink;Layout.fillWidth:true;wrapMode:Text.Wrap;font.pixelSize:13}
                    }
                }
            }
        }
    }

    Dialog {
        id:settings
        anchors.centerIn:parent
        title:"Настройки AnixQ"
        modal:true;width:Math.min(620,root.width-32);height:Math.min(565,root.height-42)
        standardButtons:Dialog.Close
        palette.windowText:ink
        background:Rectangle {radius:19;color:"#201c24"}
        onClosed:{if (pairing || pairImage) rpc("cancelPair");pairing=false;pairImage="";pairStatus=""}
        contentItem:ColumnLayout {
            spacing:13
            RowLayout {
                Layout.fillWidth:true
                Repeater {
                    model:["Приложение","Плеер","Аккаунты"]
                    FilmButton {required property string modelData;Layout.fillWidth:true;text:modelData;chosen:settingsPage===modelData;onClicked:settingsPage=modelData}
                }
            }
            ScrollView {
                Layout.fillWidth:true;Layout.fillHeight:true
                contentWidth:availableWidth;clip:true
                Column {
                    width:parent?parent.width:0
                    spacing:12
                    Column {
                        width:parent.width;spacing:10;visible:settingsPage==="Приложение"
                        Text {text:"AnixQ "+appVersion;color:ink;font.pixelSize:22;font.weight:Font.Bold}
                        RowLayout {
                            width:parent.width
                            Text {text:"Размер постеров";color:ink;Layout.fillWidth:true}
                            ComboBox {model:["Обычный","Компактный","Крупный"];currentIndex:desktopPreferences.posterDensity;onActivated:desktopPreferences.posterDensity=currentIndex}
                        }
                        RowLayout {
                            width:parent.width
                            Text {text:"Открывать при запуске";color:ink;Layout.fillWidth:true}
                            ComboBox {model:tabs.map(row=>row.name);currentIndex:tabs.findIndex(row=>row.key===desktopPreferences.startTab)
                                onActivated:desktopPreferences.startTab=tabs[currentIndex].key}
                        }
                        Switch {text:"Повышенный контраст";checked:desktopPreferences.highContrast;onToggled:desktopPreferences.highContrast=checked}
                        Switch {text:"Сократить анимации";checked:desktopPreferences.reduceMotion;onToggled:desktopPreferences.reduceMotion=checked}
                        Switch {text:"Подгружать страницы при прокрутке";checked:desktopPreferences.autoPages;onToggled:desktopPreferences.autoPages=checked}
                        Switch {text:"Листать витрину автоматически";checked:desktopPreferences.heroRotation;onToggled:desktopPreferences.heroRotation=checked}
                        Row {
                            spacing:8
                            FilmButton {text:"Открыть видеофайл";onClicked:{settings.close();filePicker.open()}}
                            FilmButton {text:"Клавиши";onClicked:{settings.close();help.open()}}
                        }
                        Row {
                            spacing:8;visible:appUpdater.supported
                            FilmButton {text:"Проверить обновления";enabled:!appUpdater.busy;onClicked:appUpdater.check()}
                            FilmButton {text:"Установить "+appUpdater.availableVersion;primary:true;visible:!!appUpdater.availableVersion;enabled:!appUpdater.busy;onClicked:{player.save(false);appUpdater.install()}}
                        }
                        Text {width:parent.width;visible:!!text;text:appUpdater.status;color:muted;wrapMode:Text.Wrap}
                        ProgressBar {width:parent.width;visible:appUpdater.busy && appUpdater.progress>0;value:appUpdater.progress}
                    }
                    Column {
                        width:parent.width;spacing:9;visible:settingsPage==="Плеер"
                        Switch {text:"Следующая серия автоматически";checked:desktopPreferences.autoNext;onToggled:desktopPreferences.autoNext=checked}
                        Switch {
                            text:"Автоматически пропускать опенинг";checked:!!library.autoSkipOpening
                            onToggled:{
                                const old=!!library.autoSkipOpening
                                library=Object.assign({},library,{autoSkipOpening:checked})
                                rpc("autoSkipOpening",{enabled:checked},(_,error)=>{
                                    if(error){library=Object.assign({},library,{autoSkipOpening:old});toast(error)}
                                })
                            }
                        }
                        Switch {text:"Автоматически пропускать эндинг";checked:desktopPreferences.autoSkipEnding;onToggled:desktopPreferences.autoSkipEnding=checked}
                        RowLayout {
                            width:parent.width
                            Text {text:"Отступ при продолжении";color:ink;Layout.fillWidth:true}
                            ComboBox {model:["Точный таймкод","5 секунд назад","10 секунд назад","20 секунд назад"];currentIndex:[0,5,10,20].indexOf(desktopPreferences.resumeBack)
                                onActivated:desktopPreferences.resumeBack=[0,5,10,20][currentIndex]}
                        }
                        RowLayout {
                            width:parent.width
                            Text {text:"Шаг перемотки";color:ink;Layout.fillWidth:true}
                            ComboBox {model:["5 секунд","10 секунд","15 секунд","30 секунд"];currentIndex:[5,10,15,30].indexOf(desktopPreferences.seekStep)
                                onActivated:desktopPreferences.seekStep=[5,10,15,30][currentIndex]}
                        }
                        RowLayout {
                            width:parent.width
                            Text {text:"Скрывать кнопки";color:ink;Layout.fillWidth:true}
                            ComboBox {model:["Никогда","Через 3 секунды","Через 5 секунд","Через 8 секунд"];currentIndex:[0,3,5,8].indexOf(desktopPreferences.controlsTimeout)
                                onActivated:desktopPreferences.controlsTimeout=[0,3,5,8][currentIndex]}
                        }
                    }
                    Column {
                        width:parent.width;spacing:10;visible:settingsPage==="Аккаунты"
                        Text {text:"Подключить телефон";color:ink;font.pixelSize:20;font.weight:Font.Bold}
                        Text {width:parent.width;text:"Отсканируйте QR-код в настройках AnixQ на Android.";color:muted;wrapMode:Text.Wrap}
                        FilmButton {
                            text:pairImage?"Новый QR-код":"Показать QR";primary:true;enabled:!pairing
                            onClicked:{
                                pairing=true;pairStatus="Открываем канал…"
                                rpc("pair",{},(data,error)=>{
                                    if(!settings.opened){rpc("cancelPair");return}
                                    pairing=false
                                    if(error) pairStatus=error
                                    else pairImage=data.image
                                })
                            }
                        }
                        Image {source:pairImage;visible:!!pairImage;width:210;height:210;anchors.horizontalCenter:parent.horizontalCenter}
                        Text {width:parent.width;text:pairStatus;color:muted;wrapMode:Text.Wrap;visible:!!text}
                        Text {
                            width:parent.width;color:ink;wrapMode:Text.Wrap
                            text:["GitHub","AnimeLib","YummyAnime","Шикимори"].filter((_,i)=>[accounts.github,accounts.animelib,accounts.yummy,accounts.shiki][i]).join(" · ") || "Аккаунты не подключены"
                        }
                        Text {width:parent.width;text:syncStatus;color:muted;wrapMode:Text.Wrap;visible:!!text}
                        Text {text:lastWriteSync?"Последняя синхронизация "+new Date(lastWriteSync).toLocaleTimeString(Qt.locale(),"HH:mm"):"";color:muted;visible:!!text}
                        FilmButton {text:"Синхронизировать";enabled:!!accounts.github&&!syncing;onClicked:syncLibrary(true)}
                    }
                }
            }
        }
    }
    FileDialog {id:filePicker;title:"Открыть видеофайл";nameFilters:["Видео (*.mp4 *.mkv *.webm *.mov *.ts)","Все файлы (*)"];onAccepted:player.openFile(selectedFile)}

    PlayerPage {
        id: player
        host: root
    }
    Rectangle {
        z: 100
        visible: !!toastMessage
        width: Math.min(500,root.width - 40); height: toastText.implicitHeight + 25
        anchors.right: parent.right; anchors.rightMargin:20; anchors.bottom:parent.bottom; anchors.bottomMargin:bottomInset+14
        radius: 13;color:"#35313b"
        Text {id:toastText;anchors.centerIn:parent;width:parent.width-24;text:toastMessage;color:ink;wrapMode:Text.Wrap}
    }
}
