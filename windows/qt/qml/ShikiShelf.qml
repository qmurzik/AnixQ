import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

Item {
    id:shelf
    required property var host
    readonly property int inset:width<960?18:28
    ColumnLayout {
        anchors.fill:parent;anchors.margins:inset;spacing:10
        RowLayout {
            Layout.fillWidth:true
            Text {text:"Шикимори";color:host.ink;font.pixelSize:28;font.weight:Font.Bold;Layout.fillWidth:true}
            FilmButton {glyph:"refresh";text:"Обновить";round:shelf.width<800;enabled:!!host.accounts.shiki && !host.shikiBusy;onClicked:host.loadShiki(true)}
            FilmButton {glyph:"expand";text:"Кинозал";onClicked:host.toggleCinema()}
        }
        Flow {
            Layout.fillWidth:true;spacing:7
            visible:!!host.accounts.shiki
            Repeater {
                model:host.shikiStatuses
                FilmButton {
                    required property var modelData
                    text:modelData.name;chosen:host.shikiFilter===modelData.key
                    onClicked:{host.shikiFilter=modelData.key;grid.positionViewAtBeginning()}
                }
            }
        }
        RowLayout {
            Layout.fillWidth:true;visible:!!host.accounts.shiki
            TextField {
                id:listSearch
                Layout.fillWidth:true;placeholderText:"Найти в списках Шикимори";text:host.shikiQuery;onTextEdited:host.shikiQuery=text
                color:host.ink;placeholderTextColor:host.muted;leftPadding:12
                background:Rectangle {radius:10;color:host.surface;border.color:listSearch.activeFocus?host.pink:"#3d3540"}
            }
            ComboBox {model:["Порядок списка","По названию","По оценке","По прогрессу"]
                currentIndex:["","title","score","progress"].indexOf(host.shikiOrder)
                palette.text:host.ink;palette.buttonText:host.ink
                background:Rectangle {radius:10;color:host.surface}
                onActivated:host.shikiOrder=["","title","score","progress"][currentIndex]}
        }
        Item {
            Layout.fillWidth:true;Layout.fillHeight:true
            GridView {
                id:grid
                anchors.fill:parent;clip:true
                model:host.visibleShiki
                keyNavigationEnabled:true
                boundsBehavior:Flickable.StopAtBounds
                cellWidth:width/Math.max(3,Math.floor(width/164))
                cellHeight:cellWidth*1.35+38
                delegate:ItemDelegate {
                    id:card
                    required property var modelData
                    width:grid.cellWidth-10;height:grid.cellHeight-8
                    Accessible.name:modelData.title.name
                    onClicked:host.openTitle(modelData.title,false)
                    background:Rectangle {radius:12;color:card.hovered?"#302432":host.surface;border.color:host.pink;border.width:card.visualFocus?1:0}
                    contentItem:ColumnLayout {
                        spacing:5
                        Poster {Layout.fillWidth:true;Layout.fillHeight:true;Layout.minimumHeight:0;Layout.preferredHeight:0;url:card.modelData.title.cover || "";zoomed:card.hovered}
                        Text {Layout.fillWidth:true;text:card.modelData.title.name;color:host.ink;elide:Text.ElideRight;font.weight:Font.DemiBold}
                        Text {
                            Layout.fillWidth:true;color:host.muted;font.pixelSize:12;elide:Text.ElideRight
                            text:[host.shikiLabel(card.modelData.status),card.modelData.total?card.modelData.watched+" / "+card.modelData.total:"",card.modelData.score?"★ "+card.modelData.score:""].filter(Boolean).join(" · ")
                        }
                    }
                }
                ScrollBar.vertical:ScrollBar {}
            }
            Column {
                anchors.centerIn:parent;width:Math.min(480,parent.width-30);spacing:10
                visible:grid.count===0
                BusyIndicator {running:host.shikiBusy;visible:running;anchors.horizontalCenter:parent.horizontalCenter}
                Text {
                    width:parent.width;color:host.muted;wrapMode:Text.Wrap;horizontalAlignment:Text.AlignHCenter
                    text:!host.accounts.shiki?"Подключите Шикимори через QR в настройках аккаунтов.":host.shikiError||
                        (host.shikiBusy?"Загружаем списки…":"В этой категории пока пусто")
                }
                FilmButton {text:"Подключить аккаунт";visible:!host.accounts.shiki;anchors.horizontalCenter:parent.horizontalCenter;onClicked:host.openDesktopSettings("Аккаунты")}
            }
        }
        RowLayout {
            Layout.fillWidth:true
            Text {Layout.fillWidth:true;color:host.muted;wrapMode:Text.Wrap;text:host.shikiError || (host.shikiRows.length?"Загружено тайтлов: "+host.shikiRows.length:"")}
            FilmButton {text:host.shikiError?"Повторить":"Загрузить ещё";visible:!!host.accounts.shiki && !!(host.shikiMore || host.shikiError)
                enabled:!host.shikiBusy;onClicked:host.loadShiki(false)}
        }
    }
}
