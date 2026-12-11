import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

FocusScope {
    id: cinema
    required property var host
    readonly property var cards: host.tab==="shiki" ? host.visibleShiki.map(row=>({title:row.title}))
        : host.tab==="library" ? host.visibleLibrary
        : host.tab==="catalog" || host.tab==="search" ? host.titles.map(title=>({title:title}))
        : host.home.map(title=>({title:title}))
    readonly property var featured: cards[grid.currentIndex]?.title || cards[0]?.title
    readonly property var sections: [{key:"home",label:"Главная"},{key:"catalog",label:"Каталог"},
        {key:"library",label:"Медиатека"},{key:"shiki",label:"Шикимори"},{key:"search",label:"Поиск"}]
    readonly property int inset: Math.max(28, Math.round(width*.045))
    readonly property int heroHeight: Math.round(Math.max(103, Math.min(290, height * (tabHasFilters ? .27 : .31))))
    readonly property bool tabHasFilters:host.tab!=="home"
    readonly property color ink: "#fff5ed"
    readonly property color accent: "#fcaf94"
    property real heroReveal: 1
    onFeaturedChanged:if(visible && !host.preferences.reduceMotion) heroMotion.restart()
    NumberAnimation {id:heroMotion;target:cinema;property:"heroReveal";from:.42;to:1;duration:240;easing.type:Easing.OutCubic}

    function cycle(direction) {
        const previous=sections.findIndex(row=>row.key===host.tab)
        const next=sections[(Math.max(0,previous)+direction+sections.length)%sections.length].key
        host.chooseTab(next)
        grid.currentIndex=0
        if(next==="search") focusSearch()
        else if(cards.length) grid.forceActiveFocus()
        else firstAction.forceActiveFocus()
    }
    function focusSearch() {searchField.forceActiveFocus()}
    function activate(index) {
        const row=cards[index]
        if(row) host.openTitle(row.title,false)
    }
    onVisibleChanged:if(visible) Qt.callLater(()=>{if(visible){if(cards.length) grid.forceActiveFocus();else firstAction.forceActiveFocus()}})
    Shortcut {sequence:"PageUp";enabled:cinema.visible;onActivated:cycle(-1)}
    Shortcut {sequence:"PageDown";enabled:cinema.visible;onActivated:cycle(1)}

    Rectangle {anchors.fill:parent;color:"#100d13"}
    Poster {
        anchors.top:parent.top;anchors.left:parent.left;anchors.right:parent.right
        height:Math.round(parent.height*.65);url:featured?.cover || "";wide:true;opacity:.38*heroReveal
    }
    Rectangle {
        anchors.fill:parent
        gradient:Gradient {
            GradientStop {position:0;color:"#df110d17"}
            GradientStop {position:.30;color:"#7a120c18"}
            GradientStop {position:.68;color:"#f1100d13"}
            GradientStop {position:1;color:"#100d13"}
        }
    }

    ColumnLayout {
        anchors.fill:parent;anchors.leftMargin:inset;anchors.rightMargin:inset
        anchors.topMargin:Math.max(19,cinema.height*.028);anchors.bottomMargin:Math.max(13,cinema.height*.022)
        spacing:Math.max(8,Math.min(18,cinema.height*.018))
        RowLayout {
            Layout.fillWidth:true;spacing:9
            Text {text:"AnixQ";color:ink;font.pixelSize:Math.max(23,Math.min(35,cinema.width/38));font.weight:Font.Black;Layout.rightMargin:10}
            Repeater {
                model:sections
                FilmButton {
                    required property var modelData
                    text:modelData.label;chosen:host.tab===modelData.key;accent:cinema.accent
                    onClicked:{
                        host.chooseTab(modelData.key)
                        grid.currentIndex=0
                        if(modelData.key==="search") focusSearch()
                        else if(cards.length) grid.forceActiveFocus()
                    }
                }
            }
            Item {Layout.fillWidth:true}
            FilmButton {glyph:"restore";text:"Обычное окно";round:cinema.width<1080;onClicked:host.toggleCinema()}
        }
        RowLayout {
            Layout.fillWidth:true
            Layout.minimumHeight:cinema.heroHeight
            Layout.preferredHeight:cinema.heroHeight
            Layout.maximumHeight:cinema.heroHeight
            spacing:20
            Poster {
                Layout.preferredWidth:Math.round(cinema.heroHeight*.68)
                Layout.minimumHeight:0;Layout.preferredHeight:cinema.heroHeight;Layout.fillHeight:true
                url:featured?.cover || "";visible:!!featured && cinema.height>=620
            }
            ColumnLayout {
                Layout.fillWidth:true;spacing:8;opacity:heroReveal
                Text {
                    Layout.fillWidth:true;text:featured?[featured.provider,featured.year,featured.kind].filter(Boolean).join("  ·  "):""
                    color:accent;font.pixelSize:Math.max(14,Math.min(21,cinema.width/82));elide:Text.ElideRight
                }
                Text {
                    Layout.fillWidth:true;text:featured?.name || (host.tab==="shiki"?"Шикимори":"Выберите раздел")
                    color:ink;font.weight:Font.Black;font.pixelSize:Math.max(24,Math.min(55,cinema.width/31))
                    wrapMode:Text.Wrap;maximumLineCount:2;elide:Text.ElideRight
                }
                RowLayout {
                    Layout.fillWidth:true
                    FilmButton {id:firstAction;primary:true;glyph:"play";accent:cinema.accent;text:featured?"Открыть тайтл":"Медиатека"
                        onClicked:{if(featured) activate(Math.max(0,grid.currentIndex));else host.chooseTab("library")}}
                    FilmButton {glyph:"settings";text:"Настройки";onClicked:host.openDesktopSettings()}
                }
            }
        }
        TextField {
            id:searchField
            visible:host.tab==="search";Layout.fillWidth:true
            placeholderText:"Название аниме";text:host.query;selectByMouse:true
            color:cinema.ink;placeholderTextColor:"#c4b5c1";leftPadding:14
            background:Rectangle {radius:12;color:"#231d26";border.color:searchField.activeFocus?cinema.accent:"#493744"}
            onTextEdited:host.chooseSearch(text,false)
            onAccepted:host.chooseSearch(text,true)
            Keys.onDownPressed:if(grid.count) grid.forceActiveFocus()
        }
        Flow {
            Layout.fillWidth:true;spacing:7
            visible:host.tab!=="home"
            Repeater {
                model:host.tab==="search"?[{key:"all",name:"Все каталоги"}].concat(host.sources):
                    host.tab==="shiki"?host.shikiStatuses:host.tab==="catalog"?host.sources:
                    [{key:"recent",name:"История"},{key:"bookmarks",name:"Закладки"},{key:"pins",name:"Закреплённые"},{key:"hidden",name:"Скрытые"}]
                FilmButton {
                    required property var modelData
                    text:modelData.name;chosen:host.tab==="search"?host.searchSource===modelData.key:
                        host.tab==="catalog"?host.source===modelData.key:
                        host.tab==="shiki"?host.shikiFilter===modelData.key:host.shelf===modelData.key
                    onClicked:{
                        if(host.tab==="catalog" || host.tab==="search")host.setSource(modelData.key)
                        else if(host.tab==="shiki")host.shikiFilter=modelData.key
                        else host.shelf=modelData.key
                        grid.currentIndex=0
                    }
                }
            }
        }
        Item {
            Layout.fillWidth:true;Layout.fillHeight:true
            GridView {
                id:grid
                anchors.fill:parent;clip:true
                model:cinema.cards
                keyNavigationEnabled:true
                boundsBehavior:Flickable.StopAtBounds
                cellWidth:width/Math.max(4,Math.min(9,Math.floor(width/166)))
                cellHeight:Math.max(70,Math.min(height,cellWidth*1.35))
                highlightMoveDuration:host.preferences.reduceMotion?0:145
                onCountChanged:if(count && currentIndex<0) currentIndex=0
                Keys.onReturnPressed:cinema.activate(currentIndex)
                Keys.onEnterPressed:cinema.activate(currentIndex)
                Keys.onSpacePressed:cinema.activate(currentIndex)
                delegate:ItemDelegate {
                    id:card
                    required property int index
                    required property var modelData
                    width:grid.cellWidth-10;height:grid.cellHeight-7
                    hoverEnabled:true
                    Accessible.name:modelData.title.name
                    onHoveredChanged:if(hovered) grid.currentIndex=index
                    onClicked:{grid.currentIndex=index;cinema.activate(index)}
                    padding:6
                    scale:grid.currentIndex===index?1:.976
                    Behavior on scale {NumberAnimation{duration:host.preferences.reduceMotion?0:145;easing.type:Easing.OutCubic}}
                    background:Rectangle {
                        radius:13;color:grid.currentIndex===card.index?"#46303b":"#251d27"
                        border.width:grid.currentIndex===card.index?2:0;border.color:cinema.accent
                    }
                    contentItem:ColumnLayout {
                        spacing:5
                        Poster {Layout.fillWidth:true;Layout.fillHeight:true;Layout.minimumHeight:0;Layout.preferredHeight:0;url:card.modelData.title.cover || "";zoomed:card.hovered}
                        Text {Layout.fillWidth:true;color:cinema.ink;text:card.modelData.title.name;elide:Text.ElideRight;font.pixelSize:Math.max(13,Math.min(20,cinema.width/84))}
                    }
                }
                ScrollBar.vertical:ScrollBar {}
            }
            Text {
                anchors.centerIn:parent;visible:!grid.count;width:parent.width-30;color:ink
                horizontalAlignment:Text.AlignHCenter;wrapMode:Text.Wrap;font.pixelSize:18
                text:host.tab==="shiki" ? (host.accounts.shiki ? (host.shikiError || (host.shikiBusy?"Загружаем списки…":"Список пуст")) : "Подключите Шикимори в настройках аккаунтов")
                    : host.tab==="search" && host.query.trim().length<2 ? "Введите название аниме"
                    : host.busy ? "Загрузка…" : (host.browseError || (host.tab==="search"?"Ничего не найдено":"Здесь пока пусто"))
            }
        }
        RowLayout {
            Layout.fillWidth:true
            Text {text:"PgUp / PgDn · разделы      Enter · открыть      Esc · выйти";color:"#cab9c4";font.pixelSize:13;Layout.fillWidth:true}
            FilmButton {
                text:host.tab==="shiki" && host.shikiError?"Повторить":"Загрузить ещё"
                visible:((host.tab==="catalog" || host.tab==="search") && host.more) || (host.tab==="shiki" && !!(host.shikiMore || host.shikiError))
                enabled:!host.busy && !host.shikiBusy;onClicked:host.tab==="shiki"?host.loadShiki(false):host.loadBrowse(false)
            }
        }
    }
}
