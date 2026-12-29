package ru.mazda3bl.diagnostic
import org.junit.Test
import org.junit.Assert.*
import java.io.File
import java.nio.file.Files
class Review37Test {
 @Test fun timing(){
    val e=Evidence36()
    e.add("ATSH7E0",40,"OK",100)
    e.pairs.sample(100,"rpm",800.0)
    e.pairs.sample(100,"speed",30.0)
    e.pairs.sample(100,"coolant",90.0)
    e.add("221E12",50,"621E1203",2100)
    e.add("221E12",50,"621E1203",2101)
    e.reset()
    e.add("ATSH7E0",40,"OK",2200)
    e.add("221E12",50,"621E1203",2300)
    assertTrue(e.report().contains("в движении 1, без свежей пары 2"))
 }
 @Test fun compare(){
    val old=counts37(mapOf("ABS" to "DTC: 2","IC" to "DTC: 1","TCM" to "NO DATA"))
    assertEquals(2,old.size)
    val result=compare37(old,mapOf("IC" to "DTC: 0"))
    assertTrue(result.contains("2 → нет данных"))
    assertTrue(result.contains("1 → 0"))
    val summary=priorities37(mapOf("IC" to "DTC: 2\nU0164-00 [08]\nU0100-00 [09]"))
    assertTrue(summary.contains("Активные неисправности по статусу ЭБУ • IC U0100"))
    assertTrue(summary.contains("текущего сбоя • IC U0164"))
 }
 @Test fun replay(){
    val dir=Files.createTempDirectory("pcm").toFile()
    try{
        File(dir,"samples.csv").writeText("0,100,rpm,800\n0,100,speed,0\n0,800,speed,88\n")
        File(dir,"elm.tsv").writeText("0\t120\tATSH7E0\t20\tOK\n0\t210\t221E1C\t40\t7E805621E1C01F0\n")
        val e=Evidence36()
        replay37(dir,e)
        assertTrue(e.report().contains("01F0 • 0 км/ч • 800"))
    } finally {dir.deleteRecursively()}
 }
}