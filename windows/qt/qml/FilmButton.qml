import QtQuick
import QtQuick.Controls

Button {
    id: control
    property string glyph: ""
    property bool primary: false
    property bool chosen: false
    property bool round: false
    property color accent: "#ff4d7a"
    implicitHeight: 42
    implicitWidth: Math.max(42, row.implicitWidth + (round ? 20 : 26))
    padding: round ? 6 : 12
    focusPolicy: Qt.StrongFocus
    Accessible.name: text
    hoverEnabled: true
    scale: down ? .975 : 1
    Behavior on scale { NumberAnimation { duration: 100 } }
    background: Rectangle {
        radius: control.round ? height / 2 : 13
        color: control.primary ? "#ff4d7a" : control.chosen ? "#402333"
            : control.hovered ? "#39393d" : "#232326"
        border.width: control.visualFocus || control.chosen ? 1 : 0
        border.color: control.accent
        opacity: control.enabled ? 1 : .45
        gradient: control.primary ? mainGradient : null
        Gradient {
            id: mainGradient
            orientation: Gradient.Horizontal
            GradientStop { position: 0; color: "#ff4d7a" }
            GradientStop { position: 1; color: "#8c52ff" }
        }
        Behavior on color { ColorAnimation { duration: 125 } }
    }
    contentItem: Item {
        implicitWidth: row.implicitWidth
        implicitHeight: row.implicitHeight
        Row {
            id: row
            anchors.centerIn: parent
            spacing: 7
            Glyph { width: 19; height: 19; name: control.glyph; visible: !!control.glyph; ink: control.chosen ? control.accent : "#ffffff" }
            Text { text: control.text; visible: !control.round || !control.glyph; color: control.chosen ? control.accent : "#f9f8fb"; font.pixelSize: 14; font.weight: Font.DemiBold }
        }
    }
}
