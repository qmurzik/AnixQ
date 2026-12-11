import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

Dialog {
    id: remote
    required property var host
    required property var viewer
    property string url: ""
    property string qr: ""
    property string error: ""
    property bool busy: false
    property var addresses: []
    anchors.centerIn: parent
    width: Math.min(440,host.width-32)
    modal: true
    title: "Пульт с телефона"
    background: Rectangle { radius: 19; color: remote.host.surface }
    footer: RowLayout {
        Item {Layout.fillWidth:true}
        FilmButton {text:"Закрыть";Layout.rightMargin:12;Layout.bottomMargin:12;onClicked:remote.close()}
    }

    onAboutToShow: addresses=nativeService.localAddresses()
    function start() {
        busy=true
        error=""
        host.rpc("remoteStart",{address:address.currentText},(data,problem)=>{
            busy=false
            if(problem || !data){error=problem || "Пульт недоступен";return}
            url=data.url
            qr=data.qr
            publish()
        })
    }
    function stop() {
        host.rpc("remoteStop",{})
        url=""
        qr=""
    }
    function publish() {
        if(!url) return
        const current=url
        host.rpc("remoteState",viewer.remoteState(),(active,problem)=>{
            if(url===current && (!active || problem)) {
                qr="";url="";error=problem || "Сеанс закончился. Создайте новый QR-код."
            }
        })
    }
    Timer {interval:1000;repeat:true;running:!!remote.url;onTriggered:remote.publish()}

    contentItem: ColumnLayout {
        spacing: 12
        Text {
            text:"Подключите телефон к той же сети, что и ПК, и наведите камеру на QR-код."
            color:remote.host.muted;wrapMode:Text.WordWrap;Layout.fillWidth:true
        }
        RowLayout {
            visible:!remote.url;Layout.fillWidth:true
            ComboBox {id:address;model:remote.addresses;Layout.fillWidth:true}
            FilmButton {text:"Включить пульт";primary:true;enabled:!remote.busy && address.count>0;onClicked:remote.start()}
        }
        Text {
            visible:!!remote.error || !remote.addresses.length && !remote.url
            text:remote.error || "Локальный IPv4-адрес недоступен."
            color:"#ffb2c5";wrapMode:Text.WordWrap;Layout.fillWidth:true
        }
        Image {
            visible:!!remote.qr;source:remote.qr;smooth:false
            Layout.preferredWidth:196;Layout.preferredHeight:196;Layout.alignment:Qt.AlignHCenter
        }
        RowLayout {
            visible:!!remote.url;Layout.fillWidth:true
            FilmButton {text:"Копировать ссылку";Layout.fillWidth:true;onClicked:remote.host.copyDesktopText(remote.url)}
            FilmButton {text:"Отключить";Layout.fillWidth:true;onClicked:remote.stop()}
        }
    }
}
