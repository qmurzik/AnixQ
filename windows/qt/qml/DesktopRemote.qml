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
    property string connectionMode: "internet"
    property bool online: false
    property real waitSeconds: 0
    property bool busy: false
    property int missedUpdates: 0
    property string publishingUrl: ""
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

    onAboutToShow: {addresses=nativeService.localAddresses();if(host.accounts.id)connectionMode="internet"}
    function start() {
        busy=true
        error=""
        host.rpc("remoteStart",{mode:connectionMode,address:address.currentText},(data,problem)=>{
            busy=false
            if(problem || !data){error=problem || "Пульт недоступен";return}
            waitSeconds=0
            missedUpdates=0
            url=data.url
            qr=data.qr
            publish()
        })
    }
    function stop() {
        host.rpc("remoteStop",{})
        url=""
        qr=""
        online=false
        waitSeconds=0
    }
    function publish() {
        if (!url || publishingUrl===url) return
        const current=url
        publishingUrl=current
        host.rpc("remoteState",viewer.remoteState(),(active,problem)=>{
            if (publishingUrl===current) publishingUrl=""
            if (url!==current) return
            if (problem) {
                ++missedUpdates
                if (missedUpdates>=3) online=false
                return
            }
            missedUpdates=0
            online=!!active?.online
            if (online) waitSeconds=0
            else waitSeconds += .4
            if (!active?.active) {
                qr="";url="";error="Сеанс закончился. Создайте новый QR-код."
            }
        })
    }

    Timer {interval:400;repeat:true;running:!!remote.url;onTriggered:remote.publish()}

    contentItem: ColumnLayout {
        spacing: 12
        Text {
            text:remote.host.accounts.id ? "AnixQ ID: откройте пульт с телефона и войдите в тот же аккаунт или подтвердите код." : remote.connectionMode==="internet" ? "Телефон и компьютер могут быть в разных сетях. Наведите камеру телефона на QR-код."
                : "Подключите телефон к той же сети, что и ПК, и наведите камеру на QR-код."
            color:remote.host.muted;wrapMode:Text.WordWrap;Layout.fillWidth:true
        }
        RowLayout {
            Layout.fillWidth:true;visible:!remote.url
            FilmButton {text:"Через интернет";Layout.fillWidth:true;chosen:remote.connectionMode==="internet"
                enabled:!remote.busy;onClicked:{remote.connectionMode="internet";remote.error=""}}
            FilmButton {text:"По Wi-Fi";visible:!remote.host.accounts.id;Layout.fillWidth:true;chosen:remote.connectionMode==="local"
                enabled:!remote.busy;onClicked:{remote.connectionMode="local";remote.error=""}}
        }
        RowLayout {
            visible:!remote.url;Layout.fillWidth:true
            ComboBox {id:address;model:remote.addresses;Layout.fillWidth:true;visible:remote.connectionMode==="local"}
            FilmButton {text:"Включить пульт";primary:true;Layout.fillWidth:remote.connectionMode==="internet"
                enabled:!remote.busy && (remote.connectionMode==="internet" || address.count>0);onClicked:remote.start()}
        }
        Text {
            visible:!!remote.error || remote.connectionMode==="local" && !remote.addresses.length && !remote.url
            text:remote.error || "Локальный IPv4-адрес недоступен."
            color:"#ffb2c5";wrapMode:Text.WordWrap;Layout.fillWidth:true
        }
        Text {
            visible:!!remote.url && remote.connectionMode==="internet"
            text:remote.online?"Ретранслятор подключён":remote.waitSeconds>=8?"Ретранслятор пока недоступен. Повторяем подключение…":"Подключаемся к ретранслятору…"
            color:remote.host.muted;wrapMode:Text.WordWrap;Layout.fillWidth:true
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
        FilmButton {
            text:"Перейти на Wi-Fi"
            visible:!remote.host.accounts.id && !!remote.url && remote.connectionMode==="internet" && !remote.online && remote.waitSeconds>=8
            Layout.alignment:Qt.AlignHCenter
            onClicked:{remote.stop();remote.connectionMode="local"}
        }
    }
}
