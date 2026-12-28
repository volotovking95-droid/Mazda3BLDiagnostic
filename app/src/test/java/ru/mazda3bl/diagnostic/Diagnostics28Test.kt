package ru.mazda3bl.diagnostic
import org.junit.Test
import org.junit.Assert.*

class Diagnostics28Test {
    @Test fun noInferredSupport(){
        assertTrue(evidence28(emptyMap()).contains("нет"))
        val result=evidence28(mapOf("a" to "DTC: 0","b" to "Ответ NRC 31","c" to "нет данных"))
        assertTrue(result.contains("получен от 1"))
        assertTrue(result.contains("NRC — 1"))
        assertFalse(result.contains("поддерживается"))
    }
    @Test fun eachSymptomHasGuidance(){
        assertTrue(symptoms28.size>=7)
        assertTrue(symptoms28.values.all{it.isNotBlank()})
        assertEquals(11,options28.values.flatten().distinct().size)
    }
}