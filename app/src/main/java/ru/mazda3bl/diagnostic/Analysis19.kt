package ru.mazda3bl.diagnostic

import kotlin.math.abs

internal class Analysis19 {
    private var temp:Double?=null
    private var tempAt=-1L
    private var prior=-1L
    private var gear=0
    private var speed=0.0
    private var peak=0.0
    private var pairs=0
    private var launch:String?=null
    private var waiting:Double?=null
    private var waitingAt=-1L
    private var warmN=0
    private var warmSum=0.0
    private var positive=0
    private var negative=0

    fun reset() {
        temp=null
        prior=-1
        gear=0
        waiting=null
    }

    fun sample(t:Long,v:Map<String,Double>,started:Boolean,closed:Boolean) {
        v["coolant"]?.takeIf { it in -40.0..215.0 }?.let { temp=it; tempAt=t }
        val c=temp?.takeIf { t-tempAt in 0L..15000L }
        val rpm=v["rpm"] ?: -1.0
        val s=v["speed"] ?: -1.0
        if(rpm==0.0 && s==0.0) { waiting=c; waitingAt=t }
        if(started) {
            val before=waiting?.takeIf { t-waitingAt in 1L..30000L }
            launch=before?.let {
                "ОЖ перед последним запуском %.0f °C".format(it) +
                    if(it<0) " • морозный запуск. Сравните время запуска и минимум напряжения с записями при похожей температуре." else ""
            }
            waiting=null
        }
        if(closed && c!=null && c>=80 && rpm in 550.0..1000.0 && s==0.0) {
            v["ltft"]?.takeIf { it in -100.0..100.0 }?.let {
                warmN++
                warmSum+=it
                if(it>15) positive++
                if(it< -15) negative++
            }
        }
        // Only fresh A4 observations. A gear inferred from rpm would bias the residual.
        val g=v["gearEstimate"]?.takeIf { it in listOf(1.0,2.0,3.0,4.0) }?.toInt() ?: 0
        if(s in 30.0..255.0 && rpm in 500.0..8000.0 && g>0 && g==gear && prior>=0 && t-prior in 1L..2000L && abs(s-speed)<=2) {
            val expected=MazdaBL.shaftRpm(s,MazdaBL.forward[g-1])
            peak=maxOf(peak,abs(rpm/expected-1)*100)
            pairs++
        }
        if(g>0 && s in 30.0..255.0 && rpm in 500.0..8000.0) {
            prior=t; gear=g; speed=s
        } else if("gearEstimate" in v || s !in 30.0..255.0 || rpm !in 500.0..8000.0) gear=0
    }

    fun lines()=buildList<String> {
        launch?.let { add(it) }
        if(warmN>0) add("LTFT на прогретой стоянке при 550–1000 об/мин • %+.1f%% (%d замеров, режим P/N не проверен)".format(warmSum/warmN,warmN))
        if(warmN>=5 && maxOf(positive,negative)>=warmN*0.8) {
            add("LTFT за ориентиром ±15% в большинстве замеров. Повторите в P/N. " +
                if(positive>negative) "Возможен подсос воздуха. Сравните коррекции на разных оборотах."
                else "Возможна богатая смесь. Проверьте показания ДМРВ и топливные коррекции.")
        }
        add(if(pairs>0) "АКПП • пик расхождения оборотов с расчётом по A4 %.1f%% (%d пар). Возможны разблокировка гидротрансформатора и погрешность скорости. Пробуксовка не подтверждена.".format(peak,pairs)
            else "АКПП • для оценки расхождения оборотов нужны повторные данные A4 на одной передаче при ровной скорости от 30 км/ч.")
    }

    fun compare(ref:Analysis19):String {
        if(warmN<5 || ref.warmN<5) return "Для сравнения LTFT нужно от 5 замеров в каждой поездке на прогретой стоянке с замкнутым контуром."
        val a=warmSum/warmN
        val b=ref.warmSum/ref.warmN
        return "LTFT на прогретой стоянке • открытая %+.1f%%, выбранная %+.1f%%. Изменение отклонения от нуля %+.1f п. п.".format(a,b,abs(a)-abs(b))
    }
}
