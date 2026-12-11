import QtQuick

Canvas {
    id: icon
    property string name: ""
    property color ink: "#ffffff"
    implicitWidth: 24
    implicitHeight: 24
    onNameChanged: requestPaint()
    onInkChanged: requestPaint()
    onWidthChanged: requestPaint()
    onHeightChanged: requestPaint()
    onPaint: {
        const c = getContext("2d")
        c.reset()
        c.scale(width / 24, height / 24)
        c.strokeStyle = ink; c.fillStyle = ink; c.lineWidth = 1.8
        c.lineCap = "round"; c.lineJoin = "round"
        function line(points) {
            c.beginPath(); c.moveTo(points[0], points[1])
            for (let i=2;i<points.length;i+=2) c.lineTo(points[i], points[i+1])
            c.stroke()
        }
        function circle(x,y,r) { c.beginPath(); c.arc(x,y,r,0,Math.PI*2); c.stroke() }
        function rect(x,y,w,h) { c.strokeRect(x,y,w,h) }
        function polygon(values) {
            c.beginPath(); c.moveTo(values[0],values[1])
            for(let i=2;i<values.length;i+=2)c.lineTo(values[i],values[i+1])
            c.closePath();c.fill()
        }
        switch (name) {
        case "home": rect(3,6,18,14); line([7,3,17,3]); polygon([10,10,10,17,16,13.5]); break
        case "catalog": for (let y of [4,14]) for (let x of [4,14]) rect(x,y,6,6); break
        case "search": circle(10,10,6); line([14.5,14.5,21,21]); break
        case "library": line([7,4,19,4,19,21,13,16,7,21,7,4]); line([4,7,4,19]); break
        case "play": polygon([8,4,8,20,20,12]); break
        case "pause": c.fillRect(6,5,4,14);c.fillRect(14,5,4,14);break
        case "previous": c.fillRect(5,5,2,14);polygon([18,5,8,12,18,19]);break
        case "next": polygon([6,5,16,12,6,19]);c.fillRect(17,5,2,14);break
        case "back": line([20,12,4,12,11,5]);line([4,12,11,19]);break
        case "close": line([5,5,19,19]);line([19,5,5,19]);break
        case "minimize": line([4,9,12,17,20,9]);break
        case "expand": line([4,9,4,4,9,4]);line([15,4,20,4,20,9]);line([20,15,20,20,15,20]);line([9,20,4,20,4,15]);break
        case "restore": line([4,9,9,9,9,4]);line([15,4,15,9,20,9]);line([20,15,15,15,15,20]);line([9,20,9,15,4,15]);break
        case "settings": circle(12,12,4);for(let i=0;i<8;i++){const a=i*Math.PI/4;line([12+Math.cos(a)*7,12+Math.sin(a)*7,12+Math.cos(a)*10,12+Math.sin(a)*10])}break
        case "episodes": for(let y of [5,12,19]) {line([8,y,21,y]);c.fillRect(3,y-1,2,2)} break
        case "external": line([14,4,20,4,20,10]);line([20,4,11,13]);line([10,5,4,5,4,20,19,20,19,14]);break
        case "list": line([7,6,21,6]);line([7,12,21,12]);line([7,18,21,18]);c.fillRect(3,5,2,2);c.fillRect(3,11,2,2);c.fillRect(3,17,2,2);break
        case "up": line([4,15,12,7,20,15]);break
        case "pin": line([8,4,16,4,15,9,18,14,18,15,6,15,6,14,9,9,8,4]);line([12,15,12,21]);break
        case "refresh": c.beginPath();c.arc(12,12,7,.35,5.5);c.stroke();line([18,4,19,9,14,9]);break
        case "link": line([10,14,14,10]);line([8,17,5,20,3,18,3,15,8,10,11,10]);line([13,14,16,14,21,9,21,6,19,4,16,7]);break
        case "stream": rect(3,5,18,14);polygon([10,8,10,16,16,12]);break
        case "muted": line([3,9,6,9,11,5,11,19,6,15,3,15,3,9]);line([15,9,21,15]);line([21,9,15,15]);break
        case "speaker": line([3,9,6,9,11,5,11,19,6,15,3,15,3,9]);line([15,8,18,12,15,16]);line([18,5,22,12,18,19]);break
        case "check": line([4,12,10,18,20,6]);break
        case "chevron": line([9,5,16,12,9,19]);break
        default: circle(5,12,1);circle(12,12,1);circle(19,12,1)
        }
    }
}
