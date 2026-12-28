package ru.mazda3bl.diagnostic

// Kinematic estimate only. Retain a confirmed ratio through moderate converter slip.
internal class MotionGear {
    private var last:Int?=null
    private var streak=0
    private var stamp=-1L
    fun update(rpm:Double?, speed:Double?, now:Long):String? {
        val continuous=now-stamp in 1L..1500L
        stamp=now
        if(!continuous || speed==null || rpm==null || speed<12 || rpm<950) {
            last=null
            streak=0
        }
        if(speed==null || rpm==null || speed<12 || rpm<950) return null
        val candidate=MazdaBL.forward.indices.singleOrNull { i ->
            val ratio=rpm/MazdaBL.shaftRpm(speed,MazdaBL.forward[i])
            val range=if(last==i && streak>=3) 0.91..1.21 else 0.94..1.17
            ratio in range && (i!=0 || speed>=16)
        }
        streak=if(last==candidate) streak+1 else 1
        last=candidate
        return candidate?.takeIf { streak>=3 || (streak==2 && speed>=25 && rpm/MazdaBL.shaftRpm(speed,MazdaBL.forward[it]) in 0.98..1.04) }?.let { "≈${it+1}" }
    }
}

internal class StopWindow {
    private var since=-1L
    private var previous=-1L
    fun update(t:Long, speed:Double?, rpm:Double?):Boolean {
        if(t-previous !in 1L..2000L || speed!=0.0 || rpm==null || rpm<500) since=-1L
        previous=t
        if(speed!=0.0 || rpm==null || rpm<500) return false
        if(since<0) since=t
        return t-since>=8000
    }
}
