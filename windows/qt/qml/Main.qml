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
    minimumWidth: 700
    minimumHeight: 490
    visible: true
    title: "AnixQ"
    color:desktopPreferences.highContrast?"#050507":"#09090b"
    palette.window:surface
    palette.base:surface
    palette.button:desktopPreferences.highContrast?"#342e3b":"#27242c"
    palette.alternateBase:"#252129"
    palette.mid:"#463d4b"
    palette.dark:muted
    palette.light:"#493e4e"
    palette.buttonText:ink
    palette.windowText:ink
    palette.text:ink
    palette.placeholderText:muted
    palette.highlight:pink
    palette.highlightedText:"#151019"
    palette.toolTipBase:surface
    palette.toolTipText:ink
    onWidthChanged:if(windowReady && visibility===Window.Windowed && !player.full && !cinema) geometryClock.restart()
    onHeightChanged:if(windowReady && visibility===Window.Windowed && !player.full && !cinema) geometryClock.restart()
    onVisibilityChanged:if(windowReady && !player.full && !cinema && (visibility===Window.Windowed || visibility===Window.Maximized))
        desktopPreferences.maximized=visibility===Window.Maximized
    property url initialVideo: ""
    property string tab: "home"
    property var resumeOffer: null
    property var restoredBrowse: null
    property real restoredDetailY: -1
    property bool cinema: false
    property bool cinemaWasMaximized: false
    property var shikiRows: []
    property string shikiFilter: ""
    property string shikiQuery: ""
    property string shikiOrder: ""
    property string shikiError: ""
    property bool shikiBusy: false
    property bool shikiMore: false
    property int shikiPage: 0
    property int shikiTicket: 0
    property bool shikiSaving: false
    readonly property var shikiStatuses: [{key:"",name:"Все"},{key:"planned",name:"Запланировано"},
        {key:"watching",name:"Смотрю"},{key:"completed",name:"Просмотрено"},{key:"rewatching",name:"Пересматриваю"},
        {key:"on_hold",name:"Отложено"},{key:"dropped",name:"Брошено"}]
    readonly property var visibleShiki: DesktopState.filterShiki(shikiRows,shikiFilter,shikiQuery,shikiOrder)
    readonly property bool compact: width<930
    readonly property bool compactNavigation: desktopPreferences.compactNav || compact
    property string recentFilter: "all"
    property var cardSelection: null
    function openPastedTitle(value) {
        const link=DesktopState.publicTitle(value)
        if(!link){toast("Поддерживаются ссылки на тайтлы AnimeLib и Шикимори.");return}
        linkDialog.close()
        if(cinema) toggleCinema()
        if(tab==="shiki") chooseTab("library")
        const url=link.source==="shiki"?"https://shikimori.io/animes/"+link.id:"https://anilib.me/ru/anime/"+link.slug
        openTitle(Object.assign(link,{name:"Загрузка тайтла…",original:"",kind:"",age:"",genres:[],synopsis:"",
            shiki:link.source==="shiki"?link.id:null,key:link.source+":"+link.id,url:url}),false)
    }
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
    readonly property bool wideNavigation: !compactNavigation && width>=1030
    readonly property int railWidth: wideNavigation ? (width>=1250?186:145) : 0
    readonly property int bottomInset: wideNavigation ? 0 : compact ? 55 : 64
    readonly property var visibleLibrary: DesktopState.libraryItems(library[shelf] || [], libraryQuery,
        shelf === "bookmarks" ? bookmarkFilter : 0, libraryOrder).filter(row=>shelf!=="recent" || recentFilter==="all" || (recentFilter==="complete"?row.finished:!row.finished))
    readonly property var visibleEpisodes: DesktopState.episodeItems(detail?.episodes || [],unwatched,reverseEpisodes,episodeQuery)
    readonly property var preferences: desktopPreferences
    readonly property var searchHistory: DesktopState.readSearchHistory(desktopPreferences.savedSearches)

    Settings {
        id: desktopPreferences
        category: "WindowsDesktop"
        property bool heroRotation: true
        property int posterDensity: 0
        property bool autoNext: true
        property bool timelinePreview: true
        property string savedSession: ""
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
        property bool compactNav:false
        property string tint:"rose"
        property string initialShelf:"recent"
        property string defaultSearch:"all"
        property string savedLibraryOrder:"recent"
        property int savedBookmarkFilter:0
        property bool rememberSpeed:false
        property real savedSpeed:1
        property int startVolume:-1
        property int subtitleScale:100
        property int miniCorner:1
        property int preferredCache:18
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
    property bool idBusy: false
    property string idMessage: ""
    property string idRecovery: ""
    property var idPairPreview: null
    property string idPairVerifiedCode: ""
    property var idProviderRows: []
    property var idSessions: []
    property bool idRecoverMode:false
    function loadIdSessions(){
        idSessions=[]
        if(!accounts.id)return
        const current=accounts.idSession
        rpc("idSessions",{},(data,error)=>{
            if(!accounts.id||accounts.idSession!==current||error||!Array.isArray(data?.sessions))return
            idSessions=data.sessions
        })
    }
    function loadIdProviders() {
        idProviderRows=[]
        if(!accounts.id) return
        const username=accounts.idName
        rpc("idProviders",{},(data,error)=>{
            if(!accounts.id||accounts.idName!==username||error||!Array.isArray(data?.providers))return
            idProviderRows=data.providers
        })
    }
    onSettingsPageChanged: if(settingsPage==="Аккаунты") {loadIdProviders();loadIdSessions()}
    readonly property bool cloudSyncEnabled: !!accounts.id || !!accounts.github
    property bool syncing: false
    property string syncStatus: ""
    property double lastWriteSync: 0
    property bool syncScheduled: false
    property int libraryChanges: 0
    property int syncFailures: 0
    property var detail: null
    property var titleTrail: []
    property var titleShelves: ({})
    property var shelfErrors: ({})
    readonly property var shelfSections: [{key:"franchise",name:"Порядок просмотра"},{key:"related",name:"Связанные"},{key:"similar",name:"Похожие тайтлы"}]
    readonly property var franchiseCards: (titleShelves.franchise || []).map(entry=>{
        if(!entry.title.shiki || entry.title.source!=="shiki") return entry
        const catalogTitle=(titleShelves.related || []).find(row=>row.title.source==="animelib" && row.title.shiki===entry.title.shiki)
        if(!catalogTitle) return entry
        return {relation:entry.relation,title:Object.assign({},catalogTitle.title,{
            cover:catalogTitle.title.cover || entry.title.cover,
            year:catalogTitle.title.year || entry.title.year
        })}
    })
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
    readonly property color pink:desktopPreferences.highContrast?"#ffb1c9":desktopPreferences.tint==="iris"?"#af9bff":desktopPreferences.tint==="mint"?"#70d6b3":"#ff4d7a"
    readonly property color surface:desktopPreferences.highContrast?"#27232d":"#18181b"
    readonly property var sources: [
        {key:"animelib",name:"AnimeLib"},{key:"yummy",name:"YummyAnime"},
        {key:"shiki",name:"Шикимори"},{key:"libria",name:"AniLibria"}]
    readonly property var tabs: [
        {key:"home",name:"Главная",icon:"home"},{key:"catalog",name:"Каталог",icon:"catalog"},
        {key:"search",name:"Поиск",icon:"search"},{key:"library",name:"Медиатека",icon:"library"},{key:"shiki",name:"Шикимори",icon:"list"}]
    readonly property var orders: [
        {key:"popular",name:"Популярные"},{key:"updates",name:"Новые серии"},
        {key:"rating",name:"По рейтингу"},{key:"new",name:"Новинки"}]

    function rpc(method, args, callback) {
        const id = nativeService.request(method, args || {})
        if (callback) replies[id] = callback
        return id
    }
    function copyDesktopText(value) {nativeService.copyText(value);toast("Скопировано")}
    function toast(message) {
        if (!message) return
        toastMessage = message
        toastClock.restart()
    }
    function openDesktopSettings(section) {
        if(section) settingsPage=section
        settings.open()
    }
    function openRemote() {remotePanel.open()}
    function toggleCinema() {
        if(player.mode==="window") return
        if(!cinema) {
            saveWindowSize()
            cinemaWasMaximized=visibility===Window.Maximized
            if(seed) clearTitle()
            if(tab==="search") chooseTab("home")
            cinema=true
            showFullScreen()
        } else {
            if(cinemaWasMaximized) showMaximized()
            else showNormal()
            cinema=false
        }
    }
    function cinemaSearch() {
        chooseTab("search")
        if(cinema) cinemaView.focusSearch()
        else searchInput.forceActiveFocus()
    }
    function shikiLabel(key) { return shikiStatuses.find(row=>row.key===key)?.name || key }
    function loadShiki(reset) {
        if (!accounts.shiki) return
        if (shikiBusy && !reset) return
        const ticket=++shikiTicket
        if(reset) shikiPage=0
        const page=shikiPage+1
        shikiBusy=true;shikiError=""
        rpc("shikiList",{page:page},(data,error)=>{
            if(ticket!==shikiTicket) return
            shikiBusy=false
            if(error){shikiError=error;return}
            shikiRows=DesktopState.mergeRates(reset || page===1 ? []:shikiRows,data.items || [])
            shikiPage=page
            shikiMore=!!data.more && page<50
            if(shikiMore && tab==="shiki") shikiClock.restart()
        })
    }
    function changeShikiStatus(key) {
        const title=detail?.title || seed
        if(!title?.shiki || shikiSaving) return
        shikiSaving=true
        rpc("shikiStatus",{id:title.shiki,status:key},(data,error)=>{
            shikiSaving=false
            if(error){toast(error);return}
            shikiRows=DesktopState.mergeRates(shikiRows,[{title:title,status:data.status || key,watched:data.episodes || 0,
                total:shikiRows.find(row=>row.title.key===title.key)?.total || 0,score:data.score || 0}])
            if(shikiBusy) {++shikiTicket;shikiBusy=false}
            toast("Шикимори · "+shikiLabel(data.status || key))
        })
    }
    function shelfLabel(key,label) {
        return label+" ("+(library[key] || []).length+")"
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
    function saveSession() {
        if(!windowReady || resumeOffer) return
        const video=player.sessionCheckpoint()
        if(!video && !seed && !cinema && tab===desktopPreferences.startTab && browser.contentY<48) {
            desktopPreferences.savedSession=""
            return
        }
        desktopPreferences.savedSession=JSON.stringify({
            version:1,tab:tab,source:source,sort:sort,filter:filter,format:formatFilter,
            query:query,searchSource:searchSource,shelf:shelf,cinema:cinema,
            browseY:Math.round(seed ? detailRestore : browser.contentY),
            seed:seed,detailY:Math.round(detailsScroll.contentY),video:video
        })
    }
    function applyBrowseAnchor() {
        const anchor=restoredBrowse
        if(!anchor || anchor.key!==browseKey()) return
        const available=Math.max(0,browser.contentHeight-browser.height)
        const y=Math.min(available,anchor.y)
        browser.contentY=y
        if(seed) detailRestore=y
        if(!busy && (available>=anchor.y || !more || !anchor.pages)) restoredBrowse=null
        else if(!busy && more && !restorePages.running) restorePages.start()
    }
    function applyDetailAnchor() {
        if(!seed || restoredDetailY<0) return
        const available=Math.max(0,detailsScroll.contentHeight-detailsScroll.height)
        detailsScroll.contentY=Math.min(available,restoredDetailY)
        if(available>=restoredDetailY) restoredDetailY=-1
    }
    function restoreSession() {
        const saved=resumeOffer
        if(!saved) return
        resumeOffer=null
        cacheBrowse()
        clearTitle()
        if(saved.cinema && !cinema) toggleCinema()
        tab=saved.tab
        if(sources.some(row=>row.key===saved.source)) source=saved.source
        if(orders.some(row=>row.key===saved.sort)) sort=saved.sort
        filter=Number(saved.filter)||0
        formatFilter=Number(saved.format)||0
        query=typeof saved.query==="string" ? saved.query : ""
        if(saved.searchSource==="all" || sources.some(row=>row.key===saved.searchSource)) searchSource=saved.searchSource
        if(["recent","bookmarks","pins","hidden"].includes(saved.shelf)) shelf=saved.shelf
        showBrowse()
        if(saved.browseY>0 && (busy || (browseCache[browseKey()] && browseKey()))) {
            restoredBrowse={key:browseKey(),y:saved.browseY,pages:6}
            Qt.callLater(applyBrowseAnchor)
        }
        const video=saved.video
        const sameTitle=video?.title?.key && video.title.key===saved.seed?.key
        if(saved.seed) {
            openTitle(saved.seed,false,false,false,sameTitle ? details=>player.restoreEpisode(details,video) : null)
            restoredDetailY=saved.detailY
        }
        if(video?.file) {
            if(nativeService.localFileExists(video.file)) player.openFile(video.file,video)
            else toast("Локальный видеофайл из прошлого сеанса недоступен")
        } else if(video?.title && !sameTitle) {
            const ticket=_detailId
            rpc("detail",{title:video.title},(data,error)=>{
                if(ticket!==_detailId || player.mode!=="closed") return
                if(error) toast(error)
                else if(data) player.restoreEpisode(data,video)
            })
        }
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
        restoredBrowse=null
        clearTitle()
        tab=next
        if(next==="shiki" && shikiPage>0 && shikiMore) shikiClock.restart()
        browser.contentY=0
        showBrowse()
        if (next==="search") Qt.callLater(() => {
            if (tab==="search" && !seed) {
                if(cinema) cinemaView.focusSearch()
                else searchInput.forceActiveFocus()
            }
        })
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
        if(tab==="shiki") {if(shikiPage===0 && !shikiBusy) loadShiki(true);return}
        if (tab==="library") {
            rpc("library",{},(data,error)=>{if(error) toast(error);else if(data) {library=data;syncAfterPlayback()}})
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
            if(restoredBrowse) Qt.callLater(applyBrowseAnchor)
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
        restoredDetailY=-1
        if(seed) {
            const restore=detailRestore, origin=tab
            Qt.callLater(()=>{if(!seed && tab===origin) browser.contentY=restore})
        }
        detail = null; seed = null; detailLoading = false; resumeWhenOpened = false
        titleTrail=[];titleShelves=({});shelfErrors=({})
    }
    function fetchShelf(title, key, ticket) {
        rpc("titleShelf",{title:title,shelf:key},(rows,error)=>{
            if(ticket!==_detailId) return
            titleShelves=Object.assign({},titleShelves,{[key]:rows || []})
            shelfErrors=Object.assign({},shelfErrors,{[key]:!!error})
        })
    }
    function backFromTitle() {
        if(!titleTrail.length){clearTitle();return}
        const previous=titleTrail[titleTrail.length-1]
        titleTrail=titleTrail.slice(0,-1)
        const ticket=++_detailId
        seed=previous.seed;detail=previous.detail;detailError=previous.error;detailLoading=false
        titleShelves=previous.shelves;shelfErrors=previous.shelfErrors
        const title=detail?.title || seed
        for(const section of shelfSections)
            if(titleShelves[section.key]===undefined) fetchShelf(title,section.key,ticket)
        Qt.callLater(()=>{if(ticket===_detailId) detailsScroll.contentY=previous.y})
    }
    function openShelfTitle(item) {
        const preferAnimeLib=(detail?.title || seed).source==="animelib" && item.source==="shiki"
        titleTrail=titleTrail.concat([{seed:seed,detail:detail,error:detailError,shelves:titleShelves,shelfErrors:shelfErrors,y:detailsScroll.contentY}])
        openTitle(item,false,true,preferAnimeLib)
    }
    function openTitle(item, resume, keepTrail, preferAnimeLib, afterLoad) {
        if (!item) return
        restoredDetailY=-1
        if(!seed) detailRestore=browser.contentY
        if(!keepTrail) titleTrail=[]
        unwatched=false; synopsisExpanded=false;episodeQuery=""
        seed = item; detail = null; detailError = ""; detailLoading = true; resumeWhenOpened = !!resume
        titleShelves=({});shelfErrors=({})
        detailsScroll.contentY = 0
        const ticket = ++_detailId
        function loadTitle(target, fallback) {
            rpc("detail", {title:target}, (data,error) => {
                if (ticket !== _detailId) return
                if (error && fallback) {loadTitle(fallback);return}
                detailLoading = false
                detailError=error || ""
                detail=data
                const title=data?.title || target
                for(const section of shelfSections) fetchShelf(title,section.key,ticket)
                if(data && afterLoad) afterLoad(data)
                if (resumeWhenOpened && detail?.episodes.length) playSuggested()
            })
        }
        if(preferAnimeLib) {
            rpc("shelfTitle",{title:item},(data,error)=>{
                if(ticket===_detailId) loadTitle(data || item,data?.source==="animelib"?item:null)
            })
        } else loadTitle(item)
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
        if (!cloudSyncEnabled || syncing) return
        writeSyncClock.stop()
        syncScheduled=false
        const revision=libraryChanges
        const identity=accounts.id ? "id:"+accounts.idName : "github"
        syncing=true
        syncStatus="Синхронизация…"
        rpc("sync", {}, (data,error) => {
            syncing=false
            if(identity!==(accounts.id ? "id:"+accounts.idName : "github")) return
            if (error) {
                ++syncFailures
                syncStatus="Обновление в облаке отложено. " + error
                if (interactive) toast(error)
                scheduleSync(Math.min(120000, 5000 * Math.pow(2,Math.min(syncFailures-1,5))))
            } else if (data) {
                syncFailures=0
                syncStatus="Синхронизировано в " + Qt.formatTime(new Date(), "hh:mm")
                lastWriteSync=Date.now()
                library=data
                if (libraryChanges !== revision) scheduleSync(1500)
            }
        })
    }
    function scheduleSync(delay) {
        if (!cloudSyncEnabled || syncing || syncScheduled) return
        syncScheduled=true
        writeSyncClock.interval=delay
        writeSyncClock.start()
    }
    function syncAfterPlayback() {
        ++libraryChanges
        scheduleSync(accounts.id ? 1200 : Math.max(1000,60000-(Date.now()-lastWriteSync)))
    }

    Connections {
        target: nativeService
        function onResponse(id, data, error) {
            const cb = root.replies[id]
            delete root.replies[id]
            if (cb) cb(data,error)
        }
        function onEvent(data) {
            if(data.event==="remote" && remotePanel.url) player.remoteCommand(data.command)
            if(data.event==="idLive" && accounts.id && (data.ready===true || data.revision!==undefined)) {
                ++libraryChanges
                if(!syncing) scheduleSync(300)
            }
            if (data.event === "pair" && settings.opened) pairStatus = data.message
            if (data.event === "accounts") {
                accounts=data.data;pairImage=""
                ++shikiTicket;shikiRows=[];shikiPage=0;shikiBusy=false;shikiMore=false
                if(tab==="shiki") loadShiki(true)
                syncLibrary()
            }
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
            source=library.source || "animelib";searchSource=desktopPreferences.defaultSearch
            shelf=desktopPreferences.initialShelf
            libraryOrder=desktopPreferences.savedLibraryOrder
            bookmarkFilter=desktopPreferences.savedBookmarkFilter
            player.setInitialVolume(desktopPreferences.startVolume<0?library.volume:desktopPreferences.startVolume)
            if(!initialVideo.toString()) resumeOffer=DesktopState.readSession(desktopPreferences.savedSession)
            showBrowse()
            if (cloudSyncEnabled) syncLibrary()
        })
        if (initialVideo.toString()) player.openFile(initialVideo)
    }
    onClosing:{saveWindowSize();saveSession();desktopPreferences.sync();player.save(false);nativeService.flush()}
    function saveWindowSize() {
        if(visibility===Window.Windowed && !player.full && !cinema) {
            desktopPreferences.savedWidth=width;desktopPreferences.savedHeight=height
        }
    }
    Timer {id:geometryClock;interval:300;onTriggered:saveWindowSize()}
    Timer {interval:5000;repeat:true;running:windowReady;onTriggered:saveSession()}
    Timer {
        id:restorePages;interval:120
        onTriggered:if(restoredBrowse && restoredBrowse.key===browseKey() && !busy && more) {
            --restoredBrowse.pages
            loadBrowse(false)
        }
    }
    Timer {id:pageClock;interval:330;onTriggered:if(desktopPreferences.autoPages && browser.atYEnd && !busy && more && !seed) loadBrowse(false)}
    Timer {id:shikiClock;interval:540;onTriggered:if(tab==="shiki" && shikiMore && !shikiBusy) loadShiki(false)}
    Timer { id: searchDelay; interval: 310; onTriggered: {if(tab==="search") root.showBrowse()} }
    Timer { id: toastClock; interval: 4600; onTriggered: toastMessage = "" }
    Timer { id:writeSyncClock; onTriggered:{syncScheduled=false;syncLibrary(false)} }
    Timer { interval: 120000; running: cloudSyncEnabled; repeat: true; onTriggered: syncLibrary() }
    Timer {
        interval: 8000; repeat: true; running: desktopPreferences.heroRotation && !desktopPreferences.reduceMotion && tab === "home" && !seed && !heroHover.hovered && home.length > 1 && player.mode !== "window"
        onTriggered: shiftHero(1)
    }
    Shortcut {sequence:"F10";enabled:!settings.opened && !help.opened && player.mode!=="window";onActivated:toggleCinema()}
    Shortcut {sequence:"Ctrl+Shift+R";enabled:!settings.opened && !help.opened;onActivated:openRemote()}
    Shortcut {sequence:"Escape";enabled:(cinema || !!seed) && player.mode!=="window" && !settings.opened && !help.opened && !linkDialog.opened
        && !cardMenu.opened && !shikiStatusMenu.opened && !bookMenu.opened;onActivated:seed ? backFromTitle() : toggleCinema()}
    Shortcut {sequence:"Alt+Backspace";enabled:!!seed && player.mode!=="window";onActivated:backFromTitle()}
    Shortcut {sequence:"Ctrl+Shift+O";enabled:player.mode!=="window";onActivated:linkDialog.open()}
    Shortcut {sequence:"/";enabled:player.mode!=="window" && tab!=="search" && !settings.opened && !linkDialog.opened && !help.opened;onActivated:cinemaSearch()}
    Shortcut {sequence:"Ctrl+K";enabled:player.mode!=="window" && !settings.opened
        onActivated:{cinemaSearch();if(!cinema)searchInput.selectAll()}}
    Shortcut {sequence:"Ctrl+,";enabled:!settings.opened && !help.opened && player.mode!=="window";onActivated:settings.open()}
    Shortcut {sequence:"F1";enabled:!settings.opened && !help.opened;onActivated:help.open()}
    Shortcut {sequence:"Ctrl+Shift+P";enabled:player.mode!=="window" && !settings.opened && !help.opened && !!library.recent.length;onActivated:resumeLast()}
    Shortcut {sequence:"Ctrl+O";enabled:!settings.opened;onActivated:filePicker.open()}
    Shortcut {sequence:"Ctrl+Shift+O";enabled:!settings.opened && !publicVideoDialog.opened;onActivated:publicVideoDialog.open()}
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
        onContentHeightChanged:if(restoredBrowse) Qt.callLater(applyBrowseAnchor)
        onMovementStarted:restoredBrowse=null
        clip: true
        visible:!seed && !cinema && tab!=="shiki"
        boundsBehavior: Flickable.StopAtBounds
        ScrollBar.vertical: ScrollBar { policy: ScrollBar.AsNeeded }
        onAtYEndChanged:if(atYEnd && (tab==="catalog" || tab==="search") && !seed
            && contentHeight>height && desktopPreferences.autoPages && more && !busy) pageClock.restart()
        Column {
            id: body
            x:(browser.width-width)/2
            width:Math.min(1600,browser.width-(compact?32:52))
            spacing:compact?13:20
            RowLayout {
                width: parent.width
                height: 68
                Text {
                    text: tab === "home" ? "AnixQ" : tabs.find(t=>t.key===tab)?.name || ""
                    color: ink; font.pixelSize: 33; font.weight: Font.Black
                    Layout.fillWidth: true
                }
                FilmButton {glyph:"play";text:"Продолжить";visible:tab==="home" && !!library.recent.length;onClicked:resumeLast()}
                FilmButton {glyph:"expand";text:"Кинозал";round:compact;onClicked:toggleCinema()}
                FilmButton { glyph:"search"; text:"Поиск";round:compact;visible:tab!=="search";onClicked:chooseTab("search") }
                FilmButton { glyph:"refresh"; text:"Обновить";round:true;enabled:!busy;onClicked:refresh() }
                FilmButton { glyph:"settings";text:"Настройки";visible:!wideNavigation;onClicked:settings.open() }
            }

            Item {
                id: spotlight
                width: parent.width
                height:Math.max(compact?204:246,Math.min(410,root.height*.43))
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
                        color: ink; font.weight: Font.Black; font.pixelSize: compact?26:root.width<1120?34:43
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
                FilmButton {visible: tab === "library"; text:shelfLabel("recent","История");chosen:shelf==="recent"; onClicked: shelf = "recent"}
                FilmButton {visible: tab === "library"; text:shelfLabel("bookmarks","Закладки");chosen:shelf==="bookmarks"; onClicked: shelf = "bookmarks"}
                FilmButton {visible: tab === "library"; text:shelfLabel("pins","Закреплённые");chosen:shelf==="pins";onClicked:shelf="pins"}
                FilmButton {visible: tab === "library"; text:shelfLabel("hidden","Скрытые");chosen:shelf==="hidden";onClicked:shelf="hidden"}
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
                    onActivated:{bookmarkFilter=[0,22,23,24][currentIndex];desktopPreferences.savedBookmarkFilter=bookmarkFilter}
                }
                ComboBox {visible:shelf==="recent";model:["Вся история","Не закончено","Завершено"];currentIndex:["all","continue","complete"].indexOf(recentFilter)
                    onActivated:recentFilter=["all","continue","complete"][currentIndex]}
                ComboBox {model:["Недавние","По названию"];currentIndex:libraryOrder==="title"?1:0
                    onActivated:{libraryOrder=currentIndex?"title":"recent";desktopPreferences.savedLibraryOrder=libraryOrder}}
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
                columns:Math.max(2,Math.floor(width/[178,144,222][desktopPreferences.posterDensity]))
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
                        TapHandler {acceptedButtons:Qt.RightButton;onTapped:{cardSelection=tile.modelData.title;cardMenu.open()}}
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
        anchors.fill: parent; anchors.leftMargin:cinema?0:railWidth
        anchors.bottomMargin:cinema?0:bottomInset
        visible: !!seed; clip: true
        contentWidth: width; contentHeight: titleBody.implicitHeight + 34
        onContentHeightChanged:if(restoredDetailY>=0) Qt.callLater(applyDetailAnchor)
        onMovementStarted:restoredDetailY=-1
        boundsBehavior: Flickable.StopAtBounds
        ScrollBar.vertical: ScrollBar {}
        Column {
            id: titleBody
            x:(detailsScroll.width-width)/2;width:Math.min(1600,detailsScroll.width-(compact?32:52));spacing:compact?12:17
            RowLayout {
                height:63;width:parent.width
                FilmButton {glyph:"back";text:"Назад";onClicked:backFromTitle()}
                Item {Layout.fillWidth:true}
                FilmButton {text:"Скрыть из истории";visible:library.recent.some(row=>row.title.key===seed?.key);onClicked:updateLibrary("hideHistory",seed)}
                FilmButton {glyph:"pin";round:true;text:isPinned(seed)?"Открепить":"Закрепить";chosen:isPinned(seed)
                    onClicked:updateLibrary("pinTitle",seed,{enabled:!isPinned(seed)})}
                FilmButton {round:true;glyph:"external";text:"Открыть в браузере";visible:!!(detail?.title || seed)?.url
                    onClicked:Qt.openUrlExternally((detail?.title || seed).url)}
                FilmButton {round:true;text:seed?.url?"Копировать ссылку":"Копировать название";glyph:"link";visible:!!seed
                    onClicked:{nativeService.copyText(seed.url || seed.name);toast(seed.url?"Ссылка скопирована":"Название скопировано")}}
            }
            Item {
                id: titleBanner
                width:parent.width;height:compact?234:278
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
                    x:16;y:18;width:compact?119:159;height:parent.height-36
                    url: titleBanner.item?.cover || ""
                }
                Column {
                    id: titleSummary
                    x:compact?151:198;width:parent.width-x-18
                    anchors.bottom: parent.bottom; anchors.bottomMargin: 22; spacing: 11
                    Text { color:"#f3a5bd";text:[titleBanner.item?.provider,titleBanner.item?.year,titleBanner.item?.kind,
                        titleBanner.item?.rating ? "★ "+Number(titleBanner.item.rating).toFixed(1) : "",
                        titleBanner.item?.age].filter(Boolean).join(" · ");font.pixelSize:14 }
                    Text { width:parent.width;color:ink;font.weight:Font.Black;font.pixelSize:compact?25:34;text:titleBanner.item?.name || "";wrapMode:Text.Wrap;maximumLineCount:2;elide:Text.ElideRight }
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
                        FilmButton {
                            text:shikiLabel(shikiRows.find(row=>row.title.key===seed?.key)?.status) || "Список Шикимори"
                            visible:!!accounts.shiki && !!(detail?.title || seed)?.shiki;enabled:!shikiSaving
                            onClicked:shikiStatusMenu.open()
                        }
                    }
                }
            }
            BusyIndicator { running: detailLoading; visible: running; anchors.horizontalCenter: parent.horizontalCenter }
            Text {
                visible: !!detailError || !!detail?.issue
                width:parent.width; color:"#ffa4bc"; wrapMode:Text.Wrap
                text:detailError || detail?.issue || ""
            }
            Rectangle {
                visible: !!detail?.title && !!seed && detail.title.source !== seed.source
                width: parent.width
                height: fallbackMessage.implicitHeight + 24
                radius: 12
                color: root.surface
                Text {
                    id: fallbackMessage
                    anchors.fill: parent
                    anchors.margins: 12
                    text: "Эпизоды из " + (detail?.title.provider || detail?.title.source || "")
                    color: root.muted
                    wrapMode: Text.Wrap
                }
            }
            FilmButton { visible: !!detailError; text:"Повторить"; onClicked: openTitle(seed,false,true) }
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
            Repeater {
                model:shelfSections
                TitleShelf {
                    required property var modelData
                    width:titleBody.width
                    host:root
                    heading:modelData.name
                    entries:ordered ? franchiseCards : (titleShelves[modelData.key] || [])
                    ordered:modelData.key==="franchise"
                    currentKey:(detail?.title || seed)?.key || ""
                    failed:!!shelfErrors[modelData.key]
                    onOpenTitle:title=>root.openShelfTitle(title)
                    onRetry:{
                        shelfErrors=Object.assign({},shelfErrors,{[modelData.key]:false})
                        fetchShelf(detail?.title || seed,modelData.key,_detailId)
                    }
                }
            }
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
        visible:!wideNavigation && !cinema
        anchors.bottom: parent.bottom; width:parent.width;height:bottomInset; color:"#161619"; z: 2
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
        visible:wideNavigation && !cinema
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

    DesktopRemote {id:remotePanel;host:root;viewer:player}
    Rectangle {
        visible:!!resumeOffer && player.mode==="closed"
        z:12
        anchors.bottom:parent.bottom;anchors.bottomMargin:bottomInset+17
        anchors.horizontalCenter:parent.horizontalCenter
        width:Math.min(600,root.width-32);height:resumeRow.implicitHeight+22
        radius:15;color:surface;border.color:pink
        RowLayout {
            id:resumeRow
            anchors.fill:parent;anchors.margins:11
            Text {text:"Восстановить прошлый сеанс?";color:ink;wrapMode:Text.WordWrap;Layout.fillWidth:true}
            FilmButton {text:"Восстановить";primary:true;onClicked:restoreSession()}
            FilmButton {text:"Не сейчас";onClicked:{resumeOffer=null;desktopPreferences.savedSession=""}}
        }
    }
    CinemaMode {id:cinemaView;anchors.fill:parent;host:root;visible:cinema && !seed && player.mode!=="window";z:4}
    ShikiShelf {
        anchors.fill:parent;anchors.leftMargin:railWidth;anchors.bottomMargin:bottomInset
        host:root;visible:tab==="shiki" && !seed && !cinema
    }
    Menu {
        id:cardMenu
        MenuItem {text:isPinned(cardSelection)?"Открепить":"Закрепить";onTriggered:updateLibrary("pinTitle",cardSelection,{enabled:!isPinned(cardSelection)})}
        MenuItem {text:"Копировать название";onTriggered:{nativeService.copyText(cardSelection.name);toast("Название скопировано")}}
        MenuItem {text:"Открыть в браузере";visible:!!cardSelection?.url;onTriggered:Qt.openUrlExternally(cardSelection.url)}
    }
    Dialog {
        id:linkDialog
        anchors.centerIn:parent;modal:true;width:Math.min(480,root.width-32);title:"Открыть тайтл по ссылке"
        standardButtons:Dialog.Cancel
        background:Rectangle {radius:18;color:surface}
        onOpened:{titleLink.text="";titleLink.forceActiveFocus()}
        contentItem:ColumnLayout {
            TextField {id:titleLink;Layout.fillWidth:true;placeholderText:"Ссылка AnimeLib или Шикимори";onAccepted:openPastedTitle(text)}
            FilmButton {text:"Открыть";enabled:!!titleLink.text.trim();onClicked:openPastedTitle(titleLink.text)}
        }
    }
    Dialog {
        id:shikiStatusMenu
        anchors.centerIn:parent;modal:true;title:"Список Шикимори";width:340
        background:Rectangle {radius:18;color:surface}
        contentItem:Column {
            spacing:7
            Repeater {
                model:shikiStatuses.slice(1)
                FilmButton {
                    required property var modelData
                    width:parent.width;text:modelData.name
                    onClicked:{shikiStatusMenu.close();changeShikiStatus(modelData.key)}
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
                            else { library=data; syncAfterPlayback(); if (detail) detail=Object.assign({},detail,{bookmark:status}) }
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
                    model:[["Alt+1…5","Разделы"],["F10","Кинозал"],["/","Поиск из разделов"],["Ctrl+Shift+O","Тайтл по ссылке"],["Ctrl+K","Поиск"],["Ctrl+Shift+P","Продолжить последнее"],["Ctrl+,","Настройки"],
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
        onOpened: if(settingsPage==="Аккаунты") {loadIdProviders();loadIdSessions()}
        onClosed:{if (pairing || pairImage) rpc("cancelPair");pairing=false;pairImage="";pairStatus="";idPass.clear();idRecoveryInput.clear();idRecoverMode=false;idRecovery="";idPairPreview=null;idPairVerifiedCode=""}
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
                        RowLayout {
                            width:parent.width
                            Text {text:"Цвет акцента";color:ink;Layout.fillWidth:true}
                            ComboBox {model:["Розовый","Сиреневый","Мятный"];currentIndex:["rose","iris","mint"].indexOf(desktopPreferences.tint)
                                onActivated:desktopPreferences.tint=["rose","iris","mint"][currentIndex]}
                        }
                        RowLayout {
                            width:parent.width
                            Text {text:"Стартовая полка медиатеки";color:ink;Layout.fillWidth:true}
                            ComboBox {model:["История","Закладки","Закреплённые","Скрытые"];currentIndex:["recent","bookmarks","pins","hidden"].indexOf(desktopPreferences.initialShelf)
                                onActivated:desktopPreferences.initialShelf=["recent","bookmarks","pins","hidden"][currentIndex]}
                        }
                        RowLayout {
                            width:parent.width
                            Text {text:"Каталог поиска по умолчанию";color:ink;Layout.fillWidth:true}
                            ComboBox {
                                readonly property var options:[{key:"all",name:"Все каталоги"}].concat(sources)
                                model:options.map(option=>option.name);currentIndex:options.findIndex(option=>option.key===desktopPreferences.defaultSearch)
                                onActivated:desktopPreferences.defaultSearch=options[currentIndex].key
                            }
                        }
                        Switch {text:"Всегда показывать навигацию внизу";checked:desktopPreferences.compactNav;onToggled:desktopPreferences.compactNav=checked}
                        Switch {text:"Повышенный контраст";checked:desktopPreferences.highContrast;onToggled:desktopPreferences.highContrast=checked}
                        Switch {text:"Сократить анимации";checked:desktopPreferences.reduceMotion;onToggled:desktopPreferences.reduceMotion=checked}
                        Switch {text:"Подгружать страницы при прокрутке";checked:desktopPreferences.autoPages;onToggled:desktopPreferences.autoPages=checked}
                        Switch {text:"Листать витрину автоматически";checked:desktopPreferences.heroRotation;onToggled:desktopPreferences.heroRotation=checked}
                        Flow {
                            width:parent.width
                            spacing:8
                            FilmButton {text:"Видео по ссылке";onClicked:{settings.close();publicVideoDialog.open()}}
                            FilmButton {text:"Открыть видеофайл";onClicked:{settings.close();filePicker.open()}}
                            FilmButton {text:"Клавиши";onClicked:{settings.close();help.open()}}
                            FilmButton {text:"Пульт с телефона";onClicked:{settings.close();openRemote()}}
                            FilmButton {text:"Тайтл по ссылке";onClicked:{settings.close();linkDialog.open()}}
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
                        Switch {text:"Запоминать скорость воспроизведения";checked:desktopPreferences.rememberSpeed;onToggled:desktopPreferences.rememberSpeed=checked}
                        Switch {text:"Превью на полосе перемотки";checked:desktopPreferences.timelinePreview;onToggled:desktopPreferences.timelinePreview=checked}
                        RowLayout {
                            width:parent.width
                            Text {text:"Громкость при запуске";color:ink;Layout.fillWidth:true}
                            ComboBox {model:["Последняя","25%","50%","75%","100%"];currentIndex:[-1,25,50,75,100].indexOf(desktopPreferences.startVolume)
                                onActivated:desktopPreferences.startVolume=[-1,25,50,75,100][currentIndex]}
                        }
                        RowLayout {
                            width:parent.width
                            Text {text:"Положение мини-плеера";color:ink;Layout.fillWidth:true}
                            ComboBox {model:["Слева внизу","Справа внизу","Слева вверху","Справа вверху"];currentIndex:desktopPreferences.miniCorner;onActivated:desktopPreferences.miniCorner=currentIndex}
                        }
                        RowLayout {
                            width:parent.width
                            Text {text:"Предзагрузка видео";color:ink;Layout.fillWidth:true}
                            ComboBox {model:["8 секунд","18 секунд","35 секунд"];currentIndex:[8,18,35].indexOf(desktopPreferences.preferredCache)
                                onActivated:desktopPreferences.preferredCache=[8,18,35][currentIndex]}
                        }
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
                        Text {text:"AnixQ ID";color:ink;font.pixelSize:20;font.weight:Font.Bold}
                        Text {width:parent.width;text:accounts.id ? "Аккаунт: "+accounts.idName : "Облачная история и пульт на ваших устройствах.";color:muted;wrapMode:Text.Wrap}
                        Text {width:parent.width;visible:!accounts.idAvailable;text:"Сервер AnixQ ID ещё не настроен в этой сборке.";color:"#ffb2c5";wrapMode:Text.Wrap}
                        Column {
                            visible:!accounts.id && !!accounts.idAvailable
                            width:parent.width;spacing:8
                            TextField {id:idName;width:parent.width;placeholderText:"Имя пользователя";maximumLength:40;enabled:!idBusy}
                            TextField {id:idPass;width:parent.width;placeholderText:idRecoverMode?"Новый пароль (от 12 символов)":"Пароль (для нового аккаунта от 12 символов)";echoMode:TextInput.Password;maximumLength:512;enabled:!idBusy}
                            TextField {id:idRecoveryInput;visible:idRecoverMode;width:parent.width;placeholderText:"Код восстановления";echoMode:TextInput.Password;maximumLength:128;enabled:!idBusy}
                            FilmButton {text:idRecoverMode?"Назад ко входу":"Не помню пароль";enabled:!idBusy;onClicked:{idRecoverMode=!idRecoverMode;idPass.clear();idRecoveryInput.clear()}}
                            CheckBox {id:idMigrate;text:"Импортировать текущую историю и приватный GitHub Gist";checked:false;enabled:!idBusy;width:parent.width}
                            Text {width:parent.width;text:"Старый Gist и локальные данные останутся без изменений. Без выбора импорта будет отдельная медиатека.";color:muted;wrapMode:Text.Wrap}
                            RowLayout {
                                width:parent.width
                                function sign(register) {
                                    idBusy=true;idMessage="Подключаемся…";idRecovery=""
                                    const credentials={username:idName.text.trim(),password:idPass.text,migrate:idMigrate.checked}
                                    if(idRecoverMode)credentials.recoveryCode=idRecoveryInput.text.trim()
                                    idPass.clear();idRecoveryInput.clear()
                                    rpc(idRecoverMode?"idRecover":register?"idRegister":"idLogin",credentials,(data,error)=>{
                                        idBusy=false
                                        if(error||!data){idMessage=error||"Не удалось подключиться.";return}
                                        idRecovery=data.recoveryCode||""
                                        if(data.error){idMessage=data.error;return}
                                        accounts=data.accounts;library=data.library;idMessage="AnixQ ID подключён";idRecoverMode=false;loadIdProviders();loadIdSessions()
                                        remotePanel.stop()
                                        syncLibrary(true)
                                    })
                                }
                                FilmButton {text:idRecoverMode?"Восстановить":"Войти";primary:true;Layout.fillWidth:true;enabled:!idBusy && !!idName.text.trim() && (idRecoverMode ? idPass.text.length>=12&&!!idRecoveryInput.text.trim() : !!idPass.text);onClicked:parent.sign(false)}
                                FilmButton {visible:!idRecoverMode;text:"Создать аккаунт";Layout.fillWidth:true;enabled:!idBusy && !!idName.text.trim() && idPass.text.length>=12;onClicked:parent.sign(true)}
                            }
                        }
                        Column {
                            width:parent.width;visible:!!idRecovery;spacing:6
                            Text {width:parent.width;wrapMode:Text.Wrap;color:ink;text:"Сохраните код восстановления сейчас. Он показывается один раз."}
                            Text {width:parent.width;wrapMode:Text.WrapAnywhere;text:idRecovery;color:"#ffb2c5";font.family:"monospace"}
                            FilmButton {text:"Копировать код";onClicked:copyDesktopText(idRecovery)}
                        }
                        Column {
                            visible:!!accounts.id;width:parent.width;spacing:8
                            FilmButton {text:"Выйти из AnixQ ID";enabled:!idBusy;onClicked:{
                                idBusy=true;idMessage="Выход…"
                                rpc("idLogout",{},(data,error)=>{
                                    idBusy=false
                                    if(error||!data){idMessage=error||"Не удалось выйти.";return}
                                    accounts=data.accounts;library=data.library;idRecovery="";idMessage="Вы вышли";idProviderRows=[];idSessions=[]
                                    remotePanel.stop();syncLibrary()
                                })
                            }}
                            Text {text:"Активные устройства";color:ink;font.pixelSize:15;font.weight:Font.DemiBold}
                            Repeater {
                                model:idSessions
                                RowLayout {
                                    required property var modelData
                                    width:parent.width
                                    Text {Layout.fillWidth:true;wrapMode:Text.Wrap;color:muted;text:modelData.device+(modelData.id===accounts.idSession?" · это устройство":"")}
                                    FilmButton {visible:modelData.id!==accounts.idSession;text:"Отключить";enabled:!idBusy;onClicked:{
                                        idBusy=true
                                        rpc("idRevoke",{sessionId:modelData.id},(data,error)=>{
                                            idBusy=false
                                            if(error){idMessage=error;return}
                                            idSessions=data.sessions||[];idMessage="Сеанс отключён"
                                        })
                                    }}
                                }
                            }
                            Text {text:"Подключить пульт или другое устройство";color:ink;font.pixelSize:15;font.weight:Font.DemiBold}
                            TextField {id:idDeviceCode;width:parent.width;placeholderText:"Код с другого устройства";maximumLength:20;enabled:!idBusy;onTextChanged:{idPairPreview=null;idPairVerifiedCode=""}}
                            FilmButton {text:"Проверить код";enabled:!idBusy&&!!idDeviceCode.text.trim();onClicked:{
                                const code=idDeviceCode.text.trim();idBusy=true;idPairPreview=null
                                rpc("idPairInspect",{code},(data,error)=>{
                                    idBusy=false
                                    if(error){idMessage=error;return}
                                    if(code!==idDeviceCode.text.trim())return
                                    idPairPreview=data;idPairVerifiedCode=code;idMessage=""
                                })
                            }}
                            Text {width:parent.width;visible:!!idPairPreview;color:ink;wrapMode:Text.Wrap;text:idPairPreview ? "Разрешить вход: "+idPairPreview.device+" · "+idPairPreview.role+"?" : ""}
                            FilmButton {text:"Подтвердить вход";visible:!!idPairPreview;primary:true;enabled:!idBusy&&idPairVerifiedCode===idDeviceCode.text.trim();onClicked:{
                                idBusy=true
                                rpc("idPairConfirm",{code:idPairVerifiedCode},(data,error)=>{
                                    idBusy=false
                                    if(error){idMessage=error;return}
                                    idDeviceCode.clear();idPairPreview=null;idMessage="Вход устройства подтверждён"
                                })
                            }}
                        }
                        Text {width:parent.width;text:idMessage;color:muted;wrapMode:Text.Wrap;visible:!!text}
                        Text {text:"Привязки сервисов";color:ink;font.pixelSize:20;font.weight:Font.Bold}
                        Text {width:parent.width;text:accounts.id ? "Уже подключённые сервисы продолжают работать локально. Новый способ привязки сервисов пока не перенесён." : "Старый QR доступен для существующих аккаунтов провайдеров.";color:muted;wrapMode:Text.Wrap}
                        Repeater {
                            model:accounts.id ? idProviderRows : []
                            Text {
                                required property var modelData
                                width:parent.width;wrapMode:Text.Wrap;color:muted
                                text:({shikimori:"Шикимори",yummy:"YummyAnime",animelib:"AnimeLib"}[modelData.provider]||modelData.provider)+": "+
                                     (modelData.local_connected?"подключено на этом устройстве":modelData.reauth_required?"нужен вход на этом устройстве":modelData.configured?"настроено в аккаунте":"не подключено")
                            }
                        }
                        FilmButton {
                            visible:!accounts.id
                            text:pairImage?"Новый QR-код":"Показать старый QR";primary:true;enabled:!pairing&&!idBusy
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
                        Image {source:pairImage;visible:!!pairImage&&!accounts.id;width:210;height:210;anchors.horizontalCenter:parent.horizontalCenter}
                        Text {width:parent.width;text:pairStatus;color:muted;wrapMode:Text.Wrap;visible:!!text&&!accounts.id}
                        Text {
                            width:parent.width;color:ink;wrapMode:Text.Wrap
                            text:["GitHub","AnimeLib","YummyAnime","Шикимори"].filter((_,i)=>[accounts.github,accounts.animelib,accounts.yummy,accounts.shiki][i]).join(" · ") || "Сервисы не подключены"
                        }
                        Text {width:parent.width;text:syncStatus;color:muted;wrapMode:Text.Wrap;visible:!!text}
                        Text {text:lastWriteSync?"Последняя синхронизация "+new Date(lastWriteSync).toLocaleTimeString(Qt.locale(),"HH:mm"):"";color:muted;visible:!!text}
                        FilmButton {text:"Синхронизировать";enabled:cloudSyncEnabled&&!syncing&&!idBusy;onClicked:syncLibrary(true)}
                    }
                }
            }
        }
    }
    Dialog {
        id: publicVideoDialog
        anchors.centerIn: parent
        width: Math.min(490, root.width-32)
        modal: true
        title: "Видео по ссылке"
        property var variants: []
        property string problem: ""
        property bool loading: false
        property int generation: 0
        onOpened: videoAddress.forceActiveFocus()
        onClosed: {
            ++generation
            loading=false
            variants=[]
            problem=""
            videoAddress.clear()
        }
        function findVideo() {
            if (loading || !videoAddress.text.trim()) return
            loading=true
            problem=""
            variants=[]
            const ticket=++generation
            rpc("publicVideo",{address:videoAddress.text.trim()},(data,error)=>{
                if (ticket!==generation) return
                variants=data || []
                problem=error || ""
                loading=false
            })
        }
        contentItem: ColumnLayout {
            spacing: 10
            TextField {
                id: videoAddress
                Layout.fillWidth: true
                placeholderText: "Ссылка OK Видео или прямого потока"
                selectByMouse: true
                enabled: !publicVideoDialog.loading
                onTextEdited: {publicVideoDialog.variants=[];publicVideoDialog.problem=""}
                onAccepted: publicVideoDialog.findVideo()
            }
            ComboBox {
                id: hostedQuality
                Layout.fillWidth: true
                model: publicVideoDialog.variants
                textRole: "label"
                visible: count>0
                onCountChanged: currentIndex=count ? 0 : -1
            }
            Text {
                Layout.fillWidth: true
                visible: !!publicVideoDialog.problem
                text: publicVideoDialog.problem
                color: "#ffa4bc"
                wrapMode: Text.Wrap
            }
            RowLayout {
                Layout.fillWidth: true
                Item {Layout.fillWidth:true}
                FilmButton {text:"Закрыть";onClicked:publicVideoDialog.close()}
                FilmButton {
                    text: publicVideoDialog.loading ? "Проверяем…" : hostedQuality.count ? "Смотреть" : "Проверить ссылку"
                    enabled: !publicVideoDialog.loading && !!videoAddress.text.trim()
                    primary: true
                    onClicked: {
                        const video=publicVideoDialog.variants[hostedQuality.currentIndex]
                        if (!video) {publicVideoDialog.findVideo();return}
                        const variants=publicVideoDialog.variants
                        publicVideoDialog.close()
                        player.openFile(video.url,null,video,variants)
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
