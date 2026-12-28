package ru.mazda3bl.diagnostic
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class Update25Test {
 @Test fun rolling(){
    val d=Distance25()
    repeat(450){d.add(0.1,0.01)}
    assertNull(d.rate(50))
    repeat(50){d.add(0.1,0.005)}
    assertEquals(5.0,d.rate(5)!!,0.001)
    assertEquals(7.5,d.rate(10)!!,0.001)
    assertEquals(9.5,d.rate(50)!!,0.001)
    repeat(600){d.add(0.1,0.005)}
    assertEquals(5.0,d.rate(50)!!,0.001)
 }
 @Test fun invalid(){
    val d=Distance25()
    d.add(5.0,Double.NaN);d.add(-1.0,1.0)
    assertNull(d.rate(5))
 }
 @Test fun incident(){
    val temp=java.nio.file.Files.createTempDirectory("inc").toFile()
    try{
        val f=File(temp,"events.csv")
        val box=Incident25(f){}
        for(i in 0..103) box.frame(i*1000L,mapOf("speed" to 0.0,"rpm" to 900.0,"mil" to if(i>=70)1.0 else 0.0))
        val lines=f.readLines()
        assertTrue(lines[1].startsWith("10000,"))
        assertTrue(lines.last().startsWith("100000,"))
        assertEquals(1,lines.count{it.contains("DTC_MIL")})
        assertTrue(lines.all{it.count{c->c==','}==11})
    }finally{temp.deleteRecursively()}
 }
 @Test fun linkLoss(){
    val temp=java.nio.file.Files.createTempDirectory("inc").toFile()
    try{
        val f=File(temp,"events.csv")
        val box=Incident25(f){}
        repeat(5){box.frame(it*1000L,emptyMap())}
        box.trigger(6000,"LINK")
        assertTrue(f.readText().contains("PCM_TIMEOUT"))
        assertTrue(f.readText().contains("LINK"))
    }finally{temp.deleteRecursively()}
 }
 @Test fun timing(){
    val t=Timing25()
    t.add("010C",10,true);t.add("010C",40,false)
    assertTrue(t.text().contains("25/40"))
    assertTrue(t.text().contains("1/2"))
    t.clear();assertEquals("",t.text())
 }
 @Test fun launch(){
    val d=Dynamics25()
    d.feed(0,mapOf("rpm" to 0.0,"speed" to 0.0,"iat" to -18.0),false)
    d.feed(500,mapOf("rpm" to 0.0,"speed" to 0.0,"coolant" to -20.0),false)
    assertTrue(d.report().contains("До пуска"))
 }
 @Test fun pedal(){
    val d=Dynamics25()
    fun add(t:Long,x:Double,r:Double)=d.feed(t,mapOf("rpm" to r,"speed" to 40.0,"acceleratorD" to x),true)
    add(0,10.0,1400.0);add(500,25.0,1500.0);add(850,26.0,1750.0)
    assertTrue(d.report().contains("350 мс"))
 }
 @Test fun gear(){
    val d=Dynamics25()
    val a=mapOf("speed" to 43.0,"rpm" to 2000.0,"load" to 56.0,"gearEstimate" to 2.0)
    d.feed(0,a,true)
    d.feed(500,a+("gearEstimate" to 3.0),true)
    assertTrue(d.report().contains("2→3"))
    d.reset()
    d.feed(800,a,true)
    assertFalse(d.report().contains("3→2"))
 }
}