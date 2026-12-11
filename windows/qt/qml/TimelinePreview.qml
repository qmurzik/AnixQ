import QtQuick
import AnixQ.Native

Item {
    id: preview
    required property var host
    property string url: ""
    property string referer: ""
    property real targetTime: 0
    property string loadedUrl: ""
    property real requestedTime: -1
    property bool failed: false
    property int frameTicket: 0
    property int capturedTicket: -1
    property string imageData: ""
    property bool imageFailed: false
    readonly property bool frameReady: engine.ready && !engine.waiting
        && Math.abs(requestedTime-targetTime)<2 && Math.abs(engine.position-requestedTime)<2
    implicitWidth: 180
    implicitHeight: 127

    function request() {
        if (!url || !visible || failed) return
        if(loadedUrl!==url) {
            loadedUrl=url
            failed=false
            requestedTime=targetTime
            ++frameTicket
            imageData="";imageFailed=false
            engine.load(url,referer,targetTime,true,[])
        } else if(engine.ready && Math.abs(targetTime-requestedTime)>=1) {
            requestedTime=targetTime
            ++frameTicket
            imageData="";imageFailed=false
            engine.seek(targetTime)
        }
    }
    function queueFrame() {
        if(visible && frameReady && capturedTicket!==frameTicket && !snapshot.running) snapshot.start()
    }
    onTargetTimeChanged: if(visible) throttle.restart()
    onVisibleChanged: {
        if(visible) {throttle.restart();queueFrame()}
        else {throttle.stop();snapshot.stop()}
    }
    onUrlChanged: {
        engine.stop()
        loadedUrl=""
        requestedTime=-1
        imageData=""
        imageFailed=false
        ++frameTicket
        failed=false
        if(visible) throttle.restart()
    }
    Timer {id:throttle;interval:180;onTriggered:preview.request()}
    Timer {
        id:snapshot;interval:180
        onTriggered:if(preview.frameReady) {
            preview.capturedTicket=preview.frameTicket
            engine.requestPreview(preview.frameTicket)
        }
    }
    Rectangle {anchors.fill:parent;color:"#17131c";radius:10;border.color:"#645769"}
    Video {
        id:engine
        x:6;y:6;width:2;height:2
        Component.onCompleted:setAuxiliary("preview")
        onFailed: preview.failed=true
        onPlaybackChanged: {
            if(ready && Math.abs(preview.targetTime-preview.requestedTime)>=2 && preview.visible && !throttle.running) throttle.start()
            preview.queueFrame()
        }
        onPreviewAvailable:(ticket,image)=>{
            if(ticket!==preview.frameTicket) return
            preview.imageData=image
            preview.imageFailed=!image
        }
    }
    Rectangle {
        x:6;y:6;width:preview.width-12;height:94;color:"#221b27"
        Image {anchors.fill:parent;source:preview.imageData;fillMode:Image.PreserveAspectFit;cache:false}
        Text {
            anchors.centerIn:parent;color:preview.host.muted;font.pixelSize:12;visible:!preview.imageData
            text:preview.failed || preview.imageFailed?"Кадр недоступен":"Загружаем кадр…"
        }
    }
    Text {
        anchors.horizontalCenter:parent.horizontalCenter;anchors.bottom:parent.bottom;anchors.bottomMargin:5
        text:preview.host.time(preview.targetTime);color:preview.host.ink;font.pixelSize:13
    }
}
