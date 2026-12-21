package ru.qmods.anixq.tv.ui

import java.nio.ByteBuffer
import kotlin.math.*

/** A short rolling loudness envelope. Never stores audio samples. */
class AudioPattern {
    @Volatile var enabled=false
    private var count=0
    private var sum=0.0
    private val bins=IntArray(60)
    private var next=0
    @Volatile var recent:IntArray?=null
        private set
    fun flush() { count=0; sum=0.0; next=0; recent=null }
    fun feed(b:ByteBuffer,rate:Int,channels:Int) {
        if(!enabled || rate<1000) return
        var offset=b.position()
        while(offset+1<b.limit()) {
            val x=b.getShort(offset).toDouble()
            sum+=x*x
            offset+=channels*8
            if(++count>=rate/40) {
                bins[next%bins.size]=(10*log10(1+sum/count)).roundToInt()
                next++
                if(next>=bins.size) recent=IntArray(bins.size) { bins[(next+it)%bins.size] }
                count=0
                sum=0.0
            }
        }
    }
    companion object {
        fun matches(a:IntArray,b:IntArray):Boolean {
            if(a.size!=60 || b.size!=60) return false
            val ma=a.average(); val mb=b.average()
            var aa=0.0; var bb=0.0; var ab=0.0
            for(i in a.indices) {
                val x=a[i]-ma; val y=b[i]-mb
                aa+=x*x; bb+=y*y; ab+=x*y
            }
            return min(aa,bb)>400 && ab/sqrt(aa*bb)>.94
        }
    }
}
