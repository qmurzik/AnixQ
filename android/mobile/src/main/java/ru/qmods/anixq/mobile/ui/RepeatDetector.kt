package ru.qmods.anixq.mobile.ui

import ru.qmods.anixq.tv.ui.AudioPattern
import ru.qmods.anixq.tv.data.Segment

/** Learns from watched, provider-marked sections of the same title for this player session. */
internal class RepeatDetector {
    private data class Mark(val episode:Int,val kind:String,val remaining:Double,val bins:IntArray)
    private val marks=mutableListOf<Mark>()
    private var sampled:IntArray?=null
    fun check(ep:Int,pos:Double,dur:Double,parts:List<Segment>,pattern:AudioPattern):Segment? {
        pattern.enabled=pos<480 || (dur>0 && dur-pos<300)
        if(!pattern.enabled) return null
        val bins=pattern.recent ?: return null
        if(sampled===bins) return null
        sampled=bins
        val part=parts.firstOrNull { pos-it.from in 7.0..12.0 && it.to-pos>5 && it.to-it.from<=180 }
        if(part!=null && marks.count { it.kind==part.kind && it.episode==ep }<2) {
            marks.add(Mark(ep,part.kind,part.to-pos,bins))
            if(marks.size>36) marks.removeAt(0)
        }
        val mark=marks.firstOrNull { it.episode!=ep && parts.none { s -> s.kind==it.kind } &&
            AudioPattern.matches(it.bins,bins) } ?: return null
        if(pos+mark.remaining>dur || dur<=0) return null
        return Segment(mark.kind,pos,pos+mark.remaining)
    }
}

/** Only apply an offset when both boundaries of the same opening moved together. */
internal fun alignedPosition(at:Double, old:List<Segment>, fresh:List<Segment>):Double {
    val a=old.singleOrNull { it.isOpening } ?: return at
    val b=fresh.singleOrNull { it.isOpening } ?: return at
    val delta=b.from-a.from
    if(a.to-a.from !in 30.0..180.0 || kotlin.math.abs(delta) !in .5..25.0 ||
        kotlin.math.abs((b.to-a.to)-delta)>1.0 || at<a.from) return at
    return (at+delta).coerceAtLeast(0.0)
}
