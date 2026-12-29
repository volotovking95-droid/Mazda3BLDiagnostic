package ru.mazda3bl.diagnostic
import org.junit.Test
import org.junit.Assert.*
class LockPlan39Test {
 @Test fun noFalseConfirmation(){
    for(m in 0..6)for(h in -1..6){
        assertEquals(m in 1..5 && m==h,lockMatch39(m,h,true,false))
        assertFalse(lockMatch39(m,h,true,true))
        assertFalse(lockMatch39(m,h,false,false))
    }
 }
 @Test fun choice(){
    assertEquals(5,modes29.size)
    assertTrue(modes29[1].contains("20 км/ч"))
    assertTrue(modes29[4].contains("возврате в P"))
    assertTrue(lockReport39(5,0).contains("Прекратите"))
    assertTrue(lockReport39(5,4).contains("другой режим"))
    assertTrue(lockReport39(5,6).contains("Подтверждения нет"))
 }
}
