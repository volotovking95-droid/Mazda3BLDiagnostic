package ru.mazda3bl.diagnostic

// Only a kinematic estimate in forward motion. A slipping converter can mimic another gear.
internal class MotionGear {
    private var last:Int?=null
    private var streak=0
    private var stamp=-1L
    fun update(rpm:Double?, speed:Double?, now:Long):String? {
        val candidate=if(speed==null || rpm==null || speed<12 || rpm<1000) null
        else MazdaBL.forward.indices.singleOrNull {
            val expected=MazdaBL.shaftRpm(speed,MazdaBL.forward[it])
            rpm/expected in 0.94..1.12 && (it!=0 || speed>=16)
        }
        streak=if(last==candidate && now-stamp in 1L..1500L) streak+1 else 1
        stamp=now
        last=candidate
        return candidate?.takeIf { streak>=3 }?.let { "≈${it+1}" }
    }
}
