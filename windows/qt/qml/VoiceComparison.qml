import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import AnixQ.Native

Dialog {
    id: sample
    required property var host
    property var choices: []
    property var initialChoice: null
    property int episodeGroup: 0
    property real at: 0
    property real volume: 70
    property string status: ""
    property int ticket: 0
    property var selected: null
    property string listening: ""
    signal finished(var choice)

    anchors.centerIn: parent
    width: Math.min(host.width-32,570)
    title: "Сравнение озвучек"
    modal: true
    background: Rectangle { radius: 19; color: sample.host.surface }
    footer: RowLayout {
        Item {Layout.fillWidth:true}
        FilmButton {text:"Отмена";Layout.rightMargin:12;Layout.bottomMargin:12;onClicked:sample.close()}
    }
    onOpened: {
        selected=null
        const first=choices.findIndex(choice=>choice.index===initialChoice?.index)
        a.currentIndex=Math.max(0,first)
        b.currentIndex=choices.findIndex((choice,index)=>index!==a.currentIndex && choice.dub!==choices[a.currentIndex]?.dub)
        if(b.currentIndex<0) b.currentIndex=a.currentIndex===0?1:0
        status=""
    }
    onClosed: {
        ++ticket
        deadline.stop()
        engine.stop()
        finished(selected)
    }
    function listen(index) {
        const voice=choices[index]
        if(!voice || !episodeGroup) return
        const request=++ticket
        engine.stop()
        listening=voice.dub
        status="Открываем · "+listening
        deadline.restart()
        host.rpc("resolve",{group:episodeGroup,index:voice.index,quality:360,race:false},(data,error)=>{
            if(request!==ticket || !opened) return
            const mirror=data?.mirrors?.[0]
            if(error || !mirror){deadline.stop();status=error || "Озвучка недоступна";return}
            engine.setVolume(volume)
            engine.load(mirror.url,mirror.referer || "",Math.max(0,at),false,[])
        })
    }
    function stopClip() {
        ++ticket
        deadline.stop()
        engine.stop()
        status=""
        listening=""
    }
    function applyChoice(index) {
        selected=choices[index]
        close()
    }
    Timer {
        id:deadline ;interval:20000
        onTriggered:{sample.stopClip();sample.status="Озвучка не успела загрузиться"}
    }

    contentItem: ColumnLayout {
        spacing: 10
        Text {Layout.fillWidth:true;wrapMode:Text.WordWrap;color:sample.host.muted
            text:"Фрагмент с "+sample.host.time(sample.at)+" · до 10 секунд"}
        RowLayout {
            Layout.fillWidth:true
            ComboBox {id:a;model:sample.choices.map(row=>row.dub+" · "+row.balancer);Layout.fillWidth:true;Layout.minimumWidth:95}
            FilmButton {text:"Слушать A";onClicked:sample.listen(a.currentIndex)}
            FilmButton {text:"Выбрать A";onClicked:sample.applyChoice(a.currentIndex)}
        }
        RowLayout {
            Layout.fillWidth:true
            ComboBox {id:b;model:a.model;Layout.fillWidth:true;Layout.minimumWidth:95}
            FilmButton {text:"Слушать B";onClicked:sample.listen(b.currentIndex)}
            FilmButton {text:"Выбрать B";onClicked:sample.applyChoice(b.currentIndex)}
        }
        RowLayout {
            Layout.fillWidth:true
            Text {text:sample.status;color:sample.host.ink;Layout.fillWidth:true;wrapMode:Text.WordWrap}
            FilmButton {text:"Стоп";enabled:!!sample.status;onClicked:sample.stopClip()}
        }
        Video {
            id:engine
            Layout.preferredWidth:1;Layout.preferredHeight:1
            Component.onCompleted:setAuxiliary("audio")
            onPlaybackChanged: {
                if(!ready || waiting) return
                deadline.stop()
                if(position>=sample.at+10) sample.stopClip()
                else sample.status="Слушаем · "+sample.listening
            }
            onEnded:sample.stopClip()
            onFailed:error=>{sample.stopClip();sample.status=error}
        }
    }
}
