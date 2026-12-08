import QtQuick

Rectangle {
    id: card
    property string url: ""
    property bool wide: false
    property bool zoomed: false
    property bool crop: true
    readonly property string originalHost: url.replace(/^https:\/\/([^/]+).*$/, "$1")
    property int probe: 0
    readonly property var hosts: ["cover.cdnlibs.org", "cover.imglib.info", "cover.mangalib.me"].filter(h => h !== originalHost)
    onUrlChanged: probe = 0
    radius: 13
    color: "#1d1b25"
    layer.enabled: true
    clip: true
    gradient: Gradient {
        GradientStop { position: 0; color: "#322939" }
        GradientStop { position: 1; color: "#141319" }
    }
    Image {
        anchors.fill: parent
        source: card.probe === 0 ? card.url : card.url.replace(card.originalHost, card.hosts[card.probe - 1])
        sourceSize.width: card.wide ? 1000 : 360
        asynchronous: true
        cache: true
        fillMode: card.crop ? Image.PreserveAspectCrop : Image.PreserveAspectFit
        horizontalAlignment: Image.AlignHCenter
        verticalAlignment: card.wide ? Image.AlignVCenter : Image.AlignTop
        opacity: status === Image.Ready ? 1 : 0
        scale: card.zoomed ? 1.045 : 1
        Behavior on opacity { NumberAnimation { duration: 180 } }
        Behavior on scale { NumberAnimation { duration: 180 } }
        onStatusChanged: {
            if (status === Image.Error && card.probe < 2 && card.url.match(/^https:\/\/cover\.(cdnlibs\.org|imglib\.info|mangalib\.me)\/uploads\/anime\//))
                card.probe++
        }
    }
}
