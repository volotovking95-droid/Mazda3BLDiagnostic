package ru.mazda3bl.diagnostic

internal fun advice30(reply:String)=buildList<String> {
    if(reply.contains("U0164",true)) add("U0164 • потеря связи с блоком климата. Сохраните статус, проверьте работу панели климата и повторите чтение после следующего запуска. Прямой опрос HVAC на MS-CAN не выполнен.")
    if(reply.contains("U0164-00 [08]",true)) add("Статус 08 • код сохранён. Без поддержки бита текущего сбоя активность неизвестна.")
    if(reply.contains("NRC 11",true)) add("NRC 11 • блок отклонил запрошенную службу. Список ошибок не получен. Для SRS нужна проверка совместимым сканером.")
}.joinToString("\n")

internal class Review30 {
    private var low=0
    private var readings=0
    private var minV=Double.POSITIVE_INFINITY
    private var context=""
    private var last=-1L
    private var rate=0.0
    private var source=""
    private var ms=0L
    private var weighted=0.0
    private var peak=Double.NEGATIVE_INFINITY
    private var rear=0
    fun resetPair(){last=-1L}
    fun observe(t:Long,v:Map<String,Double>){
        val rpm=v["rpm"] ?: 0.0
        val speed=v["speed"]
        v["catalystB1S1"]?.let{peak=maxOf(peak,it)}
        if("o2B1S2" in v) rear++
        if(rpm>=500) v["ecuVoltage"]?.takeIf{it>0}?.let{
            readings++
            if(it<13)low++
            if(it<minV){
                minV=it
                context="${rpm.toInt()} об/мин • ${speed?.toInt() ?: "—"} км/ч"
            }
        }
        if(speed!=0.0 || rpm<500){resetPair();return}
        val key=if("fuelRate" in v)"fuelRate" else "estimatedLph"
        val next=v[key]?.takeIf{it>=0} ?: return
        val dt=t-last
        if(last>=0 && dt in 1L..2000L && source==key){
            weighted+=(rate+next)*dt/2
            ms+=dt
        }
        rate=next
        last=t
        source=key
    }
    fun report()=buildList<String>{
        if(readings>0)add("ЭБУ при ≥500 об/мин • ниже 13 В: $low из $readings замеров • минимум %.2f В".format(minV)+" • $context. Порог для наблюдения, отдельные замеры не показывают длительность.")
        if(ms>0)add("На месте при ≥500 об/мин • %.2f л/ч за %.1f мин (PID или оценка MAF)".format(weighted/ms,ms/60000.0))
        if(peak.isFinite() || rear>0)add("Катализатор B1S1 • пик ${if(peak.isFinite())peak.toInt() else "—"} °C • замеров заднего зонда: $rear. Для оценки эффективности проверьте готовность и результат Mode 06 MID 21 в разделе «Данные».")
    }.joinToString("\n")
}
