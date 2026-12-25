package ru.mazda3bl.diagnostic
import org.junit.Test
import org.junit.Assert.*
class JarvisTest {
 @Test fun endpoint(){
    assertTrue(validReceiver("https://example.org/events"))
    for(u in listOf("http://example.org/events","https://user@example.org/events","https://example.org/events?k=x","", "https:///events")) assertFalse(validReceiver(u))
 }
}