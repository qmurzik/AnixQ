import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import QtQuick.Dialogs

ApplicationWindow {
    id: root
    width: 1370
    height: 860
    minimumWidth: 820
    minimumHeight: 560
    visible: true
    title: "AnixQ"
    color: "#09090b"
    property url initialVideo: ""
    property string tab: "home"
    property string source: "animelib"
    property string searchSource: "animelib"
    property string query: ""
    property string sort: "popular"
    property int filter: 0
    property int formatFilter: 0
    property int page: 1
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
    readonly property color muted: "#a6a4ae"
    readonly property color pink: "#ff4d7a"
    readonly property color surface: "#18181b"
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

    function chooseTab(next) {
        if (tab === next && !seed) return
        clearTitle()
        tab = next
        browser.contentY = 0
        loadBrowse(true)
    }
    function setSource(value) {
        if (tab === "search") searchSource = value
        else if (source !== value) {
            source = value; filter = 0; formatFilter = 0; home = []
            rpc("source", {source: value})
        }
        loadBrowse(true)
    }
    function loadBrowse(reset) {
        if (tab === "library") {
            busy = false; browseError = ""
            rpc("library", {}, (v,e) => { if (!e && v) library = v })
            return
        }
        const currentTab = tab
        const searchTerm = currentTab === "search" ? query.trim() : ""
        if (currentTab === "search" && searchTerm.length < 2) {
            _browseId++; titles = []; busy = false; browseError = ""; more = false; return
        }
        if (reset) {
            page = 1
            if (currentTab !== "home") titles = []
        }
        const targetPage = reset ? 1 : page + 1
        const ticket = ++_browseId
        busy = true; browseError = ""
        rpc("catalog", {source: currentTab === "search" ? searchSource : source,
            search: searchTerm, page: targetPage, sort: currentTab === "home" ? "updates" : sort,
            status: currentTab === "catalog" ? filter : 0, kind: currentTab === "catalog" ? formatFilter : 0},
            (data,error) => {
                if (ticket !== _browseId || currentTab !== tab) return
                busy = false
                if (error) { browseError = error; return }
                if (currentTab === "home") {
                    home = data || []
                    _hero = 0
                } else {
                    if (reset) titles = data || []
                    else { const keys = new Set(titles.map(t=>t.key)); titles = titles.concat((data || []).filter(t=>!keys.has(t.key))) }
                    page = targetPage
                    more = (data || []).length >= 20
                }
            })
    }
    function clearTitle() {
        ++_detailId
        detail = null; seed = null; detailLoading = false; resumeWhenOpened = false
    }
    function openTitle(item, resume) {
        if (!item) return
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
        rpc("init", {}, (data,error) => {
            if (error) { toast(error); return }
            library = data.library; accounts = data.accounts
            source = library.source || "animelib"; searchSource = source
            player.setInitialVolume(library.volume)
            loadBrowse(true)
            if (accounts.github) syncLibrary()
        })
        if (initialVideo.toString()) player.openFile(initialVideo)
    }
    onClosing: { player.save(false); nativeService.flush() }
    Timer { id: searchDelay; interval: 310; onTriggered: root.loadBrowse(true) }
    Timer { id: toastClock; interval: 4600; onTriggered: toastMessage = "" }
    Timer { id:writeSyncClock; onTriggered:{syncScheduled=false;syncLibrary(false)} }
    Timer { interval: 120000; running: accounts.github === true; repeat: true; onTriggered: syncLibrary() }
    Timer {
        interval: 8000; repeat: true; running: tab === "home" && !seed && home.length > 1 && player.mode !== "window"
        onTriggered: _hero = (_hero + 1) % Math.min(home.length,5)
    }
    Shortcut {
        sequence: "Escape"
        enabled: player.mode === "closed" && !settings.opened && !!seed
        onActivated: clearTitle()
    }

    Flickable {
        id: browser
        anchors.fill: parent
        anchors.bottomMargin: 65
        contentWidth: width
        contentHeight: body.implicitHeight + 34
        clip: true
        visible: !seed
        boundsBehavior: Flickable.StopAtBounds
        ScrollBar.vertical: ScrollBar { policy: ScrollBar.AsNeeded }
        Column {
            id: body
            x: 28
            width: parent.width - 56
            spacing: 20
            RowLayout {
                width: parent.width
                height: 68
                Text {
                    text: tab === "home" ? "AnixQ" : tabs.find(t=>t.key===tab)?.name || ""
                    color: ink; font.pixelSize: 33; font.weight: Font.Black
                    Layout.fillWidth: true
                }
                FilmButton { glyph: "settings"; text: "Настройки"; onClicked: settings.open() }
            }

            Item {
                id: spotlight
                width: parent.width
                height: Math.max(270, Math.min(410, root.height * .44))
                visible: tab === "home" && home.length > 0
                property var chosen: home[_hero] || null
                Poster { anchors.fill: parent; url: spotlight.chosen?.cover || ""; wide: true }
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
                                Behavior on width { NumberAnimation { duration: 160 } }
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
                        x: 48; width: parent.width - 62; height: parent.height
                        placeholderText: "Название аниме"
                        placeholderTextColor: muted
                        color: ink; font.pixelSize: 16; selectByMouse: true
                        text: query
                        background: Item {}
                        onTextEdited: { query = text; searchDelay.restart() }
                        onAccepted: { searchDelay.stop(); loadBrowse(true) }
                    }
                }
                Flow {
                    width: parent.width; spacing: 8
                    Repeater {
                        model: sources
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
                        onActivated: { sort=orders[currentIndex].key; loadBrowse(true) }
                    }
                    ComboBox {
                        model: ["Все форматы","Сериалы","Фильмы","OVA","ONA","Спешлы"]
                        implicitWidth: 144
                        palette.text: ink
                        background: Rectangle { radius: 11; color: surface }
                        currentIndex: [0,16,17,20,21,19].indexOf(formatFilter)
                        onActivated: { formatFilter=[0,16,17,20,21,19][currentIndex];loadBrowse(true) }
                    }
                    Repeater {
                        model: ["Онгоинги","Вышедшие","Анонсы"]
                        FilmButton {
                            required property int index
                            required property string modelData
                            text: modelData; chosen: filter === index + 1
                            onClicked: { filter = chosen ? 0 : index + 1; loadBrowse(true) }
                        }
                    }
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
            }

            Column {
                visible: busy || !!browseError || (tab === "search" && !titles.length)
                    || (tab === "library" && !library[shelf].length)
                width: parent.width
                spacing: 9
                BusyIndicator { running: busy; visible: running; anchors.horizontalCenter: parent.horizontalCenter }
                Text {
                    visible: !busy
                    width: parent.width; wrapMode: Text.Wrap; horizontalAlignment: Text.AlignHCenter
                    color: muted; font.pixelSize: 14
                    text: browseError || (tab === "library" ? "Здесь появятся сохранённые тайтлы" :
                        (query.trim().length < 2 ? "Введите название тайтла" : "Ничего не найдено"))
                }
                FilmButton { visible: !!browseError; text: "Повторить"; anchors.horizontalCenter: parent.horizontalCenter; onClicked: loadBrowse(true) }
            }

            Grid {
                id: posters
                width: parent.width
                columns: Math.max(4, Math.floor(width / 178))
                spacing: 14
                Repeater {
                    model: tab === "home" ? home.slice(0,14) : tab === "library" ? library[shelf].map(item=>item.title) : titles
                    delegate: ItemDelegate {
                        id: tile
                        required property var modelData
                        width: (posters.width - (posters.columns - 1) * posters.spacing) / posters.columns
                        height: cover.height + 59
                        hoverEnabled: true
                        background: Rectangle { radius: 13; color: tile.hovered ? "#19171e" : "transparent"; border.width: tile.visualFocus ? 1 : 0; border.color: pink }
                        onClicked: openTitle(modelData,false)
                        contentItem: Item {
                            Poster {
                                id: cover
                                width: tile.width; height: width * 1.39
                                url: tile.modelData.cover || ""; zoomed: tile.hovered
                                Rectangle {
                                    visible: Number(tile.modelData.rating)>0
                                    x:8;y:8;width:45;height:24;radius:7;color:"#e3141218"
                                    Text { anchors.centerIn: parent; text: Number(tile.modelData.rating).toFixed(1); font.pixelSize: 12; font.weight: Font.Bold; color: "#ffe19c" }
                                }
                            }
                            Text {
                                x:3;y:cover.height + 5;width: tile.width-6; text: tile.modelData.name
                                wrapMode: Text.Wrap; maximumLineCount:2; elide:Text.ElideRight
                                color:ink;font.pixelSize:14;font.weight:Font.DemiBold
                            }
                            Text {
                                x:3;y:cover.height+42;width:tile.width-6;color:muted;font.pixelSize:12;elide:Text.ElideRight
                                text:[tile.modelData.year,tile.modelData.kind].filter(Boolean).join(" · ")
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
        anchors.fill: parent; anchors.bottomMargin: 65
        visible: !!seed; clip: true
        contentWidth: width; contentHeight: titleBody.implicitHeight + 34
        boundsBehavior: Flickable.StopAtBounds
        ScrollBar.vertical: ScrollBar {}
        Column {
            id: titleBody
            x: 28; width: parent.width - 56; spacing: 17
            RowLayout {
                height: 63; width: parent.width
                FilmButton {glyph:"back";text:"Назад";onClicked:clearTitle()}
                Item { Layout.fillWidth: true }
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
                    Text { color:"#f3a5bd";text:[titleBanner.item?.provider,titleBanner.item?.year,titleBanner.item?.kind].filter(Boolean).join(" · ");font.pixelSize:14 }
                    Text { width:parent.width;color:ink;font.weight:Font.Black;font.pixelSize:34;text:titleBanner.item?.name || "";wrapMode:Text.Wrap;maximumLineCount:2;elide:Text.ElideRight }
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
            Text {text:"Эпизоды  ·  "+(detail?.episodes.length || 0);color:ink;font.pixelSize:23;font.weight:Font.Bold;visible:!!detail?.episodes.length}
            Grid {
                id: episodesGrid
                width:parent.width;spacing:8;columns:Math.max(3,Math.floor(width/166))
                Repeater {
                    model: detail?.episodes || []
                    delegate: ItemDelegate {
                        required property var modelData
                        required property int index
                        width:(episodesGrid.width-(episodesGrid.columns-1)*8)/episodesGrid.columns;height:55
                        onClicked:player.openTitle(root.detail,index)
                        background:Rectangle {radius:12;color:parent.hovered?"#302832":surface;border.color:pink;border.width:parent.visualFocus?1:0}
                        contentItem: RowLayout {
                            spacing: 8
                            Text {text:"Серия "+modelData.number;color:ink;font.pixelSize:14;font.weight:Font.DemiBold;Layout.fillWidth:true;elide:Text.ElideRight}
                            Text {text:modelData.finished?"✓":(modelData.position>0?time(modelData.position):"");color:pink;font.pixelSize:12}
                        }
                    }
                }
            }
            Text {text:"О тайтле";color:ink;font.pixelSize:22;font.weight:Font.Bold;visible:!!detail?.title.synopsis}
            Text {width:parent.width;color:"#c4bec9";text:detail?.title.synopsis || ""; font.pixelSize:16;lineHeight:1.28; wrapMode:Text.Wrap;visible:!!text;textFormat:Text.PlainText}
        }
    }

    Rectangle {
        id: bottomTabs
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
        id: settings
        anchors.centerIn: parent
        title: "Настройки AnixQ"
        modal: true
        width: 482
        palette.windowText: ink
        background: Rectangle { radius:19;color:"#201f25" }
        onClosed: { if (pairImage) rpc("cancelPair"); pairImage=""; pairStatus="" }
        contentItem: Column {
            spacing: 12
            Text {text:"Подключить телефон";color:ink;font.pixelSize:20;font.weight:Font.Bold}
            Text {width:parent.width;text:"Отсканируйте QR-код в настройках AnixQ на Android.";color:muted;wrapMode:Text.Wrap}
            FilmButton {
                text:"Показать QR";primary:true
                onClicked: {
                    pairStatus = "Открываем канал…"
                    rpc("pair",{},(data,error)=>{if(!settings.opened){rpc("cancelPair");return}if(error) pairStatus=error;else pairImage=data.image})
                }
            }
            Image {source:pairImage;visible:!!pairImage;width:210;height:210;anchors.horizontalCenter:parent.horizontalCenter}
            Text {width:parent.width;text:pairStatus;color:muted;wrapMode:Text.Wrap;visible:!!text}
            Text {width:parent.width;color:ink;wrapMode:Text.Wrap
                text:["GitHub","AnimeLib","YummyAnime","Шикимори"].filter((_,i)=>[accounts.github,accounts.animelib,accounts.yummy,accounts.shiki][i]).join(" · ")}
            Text {width:parent.width;text:syncStatus;color:muted;wrapMode:Text.Wrap;visible:!!text}
            Switch {
                text:"Автоматически пропускать опенинг"
                checked:!!library.autoSkipOpening
                onToggled:{
                    library=Object.assign({},library,{autoSkipOpening:checked})
                    rpc("autoSkipOpening",{enabled:checked},(_,error)=>{if(error) toast(error)})
                }
            }
            Row {
                spacing:8
                FilmButton {text:"Синхронизировать";enabled:!!accounts.github && !syncing;onClicked:syncLibrary(true)}
                FilmButton {text:"Открыть видеофайл";onClicked:{settings.close();filePicker.open()}}
            }
            Row {
                spacing:8; visible:appUpdater.supported
                FilmButton {text:"Проверить обновления";enabled:!appUpdater.busy;onClicked:appUpdater.check()}
                FilmButton {text:"Установить "+appUpdater.availableVersion;primary:true;visible:!!appUpdater.availableVersion
                    enabled:!appUpdater.busy;onClicked:{player.save(false);appUpdater.install()}}
            }
            Text {width:parent.width;visible:!!text;text:appUpdater.status;color:muted;wrapMode:Text.Wrap}
            ProgressBar {width:parent.width;visible:appUpdater.busy && appUpdater.progress>0;value:appUpdater.progress}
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
        anchors.right: parent.right; anchors.rightMargin:20; anchors.bottom:parent.bottom; anchors.bottomMargin:78
        radius: 13;color:"#35313b"
        Text {id:toastText;anchors.centerIn:parent;width:parent.width-24;text:toastMessage;color:ink;wrapMode:Text.Wrap}
    }
}
