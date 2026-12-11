import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

Column {
    id: shelf
    required property var host
    required property string heading
    property var entries: []
    property bool ordered: false
    property bool failed: false
    property string currentKey: ""
    signal openTitle(var title)
    signal retry()
    spacing: 9
    visible: entries.length > 0 || failed

    RowLayout {
        width: parent.width
        Column {
            Layout.fillWidth: true
            Text { text: shelf.heading; color: shelf.host.ink; font.pixelSize: 22; font.weight: Font.Bold }
            Text { text: "Франшиза · по дате выхода"; color: shelf.host.muted; visible: shelf.ordered && !shelf.failed }
        }
        FilmButton { text: "Повторить"; visible: shelf.failed; onClicked: shelf.retry() }
        FilmButton {
            text: "Предыдущие"; glyph: "back"; round: true
            visible: strip.contentWidth > strip.width
            enabled: !strip.atXBeginning
            onClicked: strip.slide(-1)
        }
        FilmButton {
            text: "Следующие"; glyph: "next"; round: true
            visible: strip.contentWidth > strip.width
            enabled: !strip.atXEnd
            onClicked: strip.slide(1)
        }
    }

    ListView {
        id: strip
        width: parent.width
        height: visible ? (shelf.host.compact ? 221 : 250) : 0
        visible: shelf.entries.length > 0
        orientation: ListView.Horizontal
        boundsBehavior: Flickable.StopAtBounds
        clip: true
        spacing: 10
        model: shelf.entries
        keyNavigationEnabled: true
        onModelChanged: positionViewAtBeginning()
        function slide(direction) {
            const target = Math.max(0, Math.min(count-1, indexAt(contentX+1, 4)+direction*Math.max(1, Math.floor(width/148)-1)))
            positionViewAtIndex(target, ListView.Beginning)
        }
        delegate: ItemDelegate {
            id: card
            required property int index
            required property var modelData
            readonly property bool here: modelData.title.key === shelf.currentKey
            width: shelf.host.compact ? 124 : 142
            height: strip.height - 11
            padding: 7
            hoverEnabled: true
            Accessible.name: modelData.title.name + (here ? " · Вы здесь" : "")
            onClicked: if (!here) shelf.openTitle(modelData.title)
            background: Rectangle {
                radius: 12
                color: card.hovered ? "#312632" : shelf.host.surface
                border.color: shelf.host.pink
                border.width: card.here || card.visualFocus ? 1 : 0
            }
            contentItem: ColumnLayout {
                spacing: 4
                Poster {
                    url: card.modelData.title.cover || ""
                    Layout.fillWidth: true; Layout.fillHeight: true
                    Layout.minimumHeight: 0; Layout.preferredHeight: 0
                    zoomed: card.hovered && !shelf.host.preferences.reduceMotion
                }
                Text {
                    text: card.modelData.title.name; Layout.fillWidth: true
                    wrapMode: Text.Wrap; maximumLineCount: 2; elide: Text.ElideRight
                    color: shelf.host.ink; font.weight: Font.DemiBold
                }
                Text {
                    Layout.fillWidth: true; elide: Text.ElideRight
                    text: card.here ? "Вы здесь" : [
                        shelf.ordered ? card.index+1 : "",
                        card.modelData.relation || card.modelData.title.kind,
                        card.modelData.title.year
                    ].filter(Boolean).join(" · ")
                    color: card.here ? shelf.host.pink : shelf.host.muted
                    font.pixelSize: 12
                }
            }
        }
        ScrollBar.horizontal: ScrollBar {}
    }
}
