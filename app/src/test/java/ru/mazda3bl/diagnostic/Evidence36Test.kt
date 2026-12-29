package ru.mazda3bl.diagnostic
import org.junit.Test
import org.junit.Assert.*
class Evidence36Test {
 @Test fun compareResponses(){
    val e=Evidence36()
    e.add("ATSH7E1",29,"OK")
    e.add("1901FF",238,"NO DATA")
    e.add("1901FF",235,"NO DATA")
    e.add("ATSH7E0",30,"OK")
    e.add("221E1C",103,"7E805621E1C01F0")
    e.add("221E12",103,"7E804621E1201")
    e.module("IC","DTC: 1\nU0164-00 [08]")
    val r=e.report()
    assertTrue(r.contains("NO DATA 2"))
    assertTrue(r.contains("01F0"))
    assertTrue(r.contains("U0164 [08]"))
    assertTrue(r.contains("не выставлен"))
 }
 @Test fun guard(){
    val e=Evidence36()
    e.add("ATSH7E0",1,"ERROR")
    e.add("221E1C",1,"621E1C01F0")
    e.module("PCM","U0164-00 [08]")
    assertEquals("",e.report())
    e.add("ATSH7E1",1,"OK")
    e.add("1901FF",1,"7E8065901FF000021")
    e.add("1901FF",1,"7E9037F1911")
    e.reset()
    e.add("1901FF",1,"NO DATA")
    assertTrue(e.report().contains("ответов 7E9 0, отказов 1, NO DATA 0"))
 }
}