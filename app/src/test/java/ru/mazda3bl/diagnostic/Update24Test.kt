package ru.mazda3bl.diagnostic
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.Assert.*

class Update24Test {
 @Test fun ready(){
    val r=readiness24(listOf(0,0x11,0x21,0x1))
    assertTrue(r.contains("завершено: лямбда-зонды"))
    assertTrue(r.contains("Не завершено: пропуски, катализатор"))
    assertTrue(readiness24(emptyList()).contains("не получена"))
 }
 @Test fun frames(){
    val single="46210102000300010007"
    val split="00A\r0: 46 21 01 02 00 03\r1:00 01 00 07"
    assertEquals(mode24("21",single),mode24("21",split))
    assertTrue(mode24("21",single).contains("0003 [0001…0007]"))
    assertTrue(mode24("21",split.replace("1:","2:")).contains("нет однозначного"))
 }
 @Test fun rejectAmbiguous(){
    assertTrue(payload24("41 0D 00\r41 0D 32","410D").isEmpty())
    assertTrue(payload24("NO DATA","410D").isEmpty())
    assertTrue(mode24("01","46210102000300010007").contains("нет однозначного"))
 }
 @Test fun stationary()=runBlocking{
    val asked=mutableListOf<String>()
    inspect24{asked.add(it);"410D21"}
    assertEquals(listOf("010D"),asked)
 }
 @Test fun probe()=runBlocking{
    val r=inspect24{when(it){
        "010D"->"410D00"
        "0101"->"410100070101"
        "ATDPN"->"A6"
        "0600"->"460000000001"
        "0620"->"462080000000"
        "0621"->"46210102000300010007"
        "0100"->"410000000000"
        else->error(it)
    }}
    assertTrue(r.contains("MID 21 TID 01"))
 }
 @Test fun freeze(){
    assertTrue(frameHint24("P0171",mapOf("0C" to 820.0,"0D" to 0.0,"06" to 11.0,"07" to 8.0)).contains("впуска"))
 }
 @Test fun money(){
    assertEquals(12345L,price24("123,45")!!)
    assertNull(price24("-1"))
    assertNull(price24("0.001"))
 }
 @Test fun maintenance(){
    val day=LocalDate.of(2024,2,29)
    val w=Work24("ТО",day,10000,5000,5000,12,"")
    assertTrue(w.due(day,15000).startsWith("Срок"))
    assertTrue(w.due(LocalDate.of(2025,2,28),null).startsWith("Срок"))
    assertFalse(w.due(day,11000).startsWith("Срок"))
 }
 @Test fun existingBook(){
    val s=parseWork24("2025-01-01\tМасло\t10000 км\tСледующее ТО при 15000 км\t100.5 ₽")!!
    assertEquals(5000,s.interval)
    assertEquals(10050L,s.cost)
    assertEquals(0,s.months)
 }
 @Test fun taggedBook(){
    val s=parseWork24("2025-01-01\tСвечи • комплект [мес=12]\t10000 км\t123.45 ₽")!!
    assertEquals("Свечи",s.title)
    assertEquals(12,s.months)
    assertEquals(12345L,s.cost)
 }
 @Test fun evidence(){
    val r=Review23()
    repeat(4){r.sample(it*500L,mapOf("speed" to 70.0,"rpm" to 2000.0,"motionGear" to 4.0),false)}
    assertTrue(r.shaftLine().contains("нужны пары"))
    repeat(4){r.sample(3000L+it*500,mapOf("speed" to 70.0,"rpm" to 2000.0,"gearEstimate" to 4.0),false)}
    assertTrue(r.shaftLine().contains("пар 3"))
 }
 @Test fun baseline(){
    fun profile(x:Double):Review23{
        val r=Review23()
        repeat(12){r.sample(it*500L,mapOf("speed" to 0.0,"rpm" to 800.0,"coolant" to 86.0,"ltft" to x),true)}
        return r
    }
    val r=profile(9.0).profile24(listOf(profile(4.0),profile(3.0),profile(1.0)))
    assertTrue(r.contains("медиана"))
    assertTrue(r.contains("растёт"))
 }
}