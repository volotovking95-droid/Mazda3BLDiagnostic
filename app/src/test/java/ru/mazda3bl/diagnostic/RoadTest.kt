package ru.mazda3bl.diagnostic
import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.runBlocking

class RoadTest {
    @Test fun statusFlags() = runBlocking {
        for(status in listOf("40","50","0A","48","41","20")) {
            val result=readModuleDetails(0x720) { if(it=="1901FF") "728065901FF000001" else "728075902FFC16400$status" }
            assertEquals(status !in listOf("40","50"),result.contains("U0164-00"))
        }
    }
    @Test fun motionAndPolling() {
        val schedule=TripSchedule(setOf(12,13,16))
        repeat(5525) { assertFalse("A4" in schedule.cycle(it)) }
        val gear=MotionGear()
        assertNull(gear.update(1680.0,60.0,100))
        assertNull(gear.update(1680.0,60.0,400))
        assertEquals("≈4",gear.update(1680.0,60.0,700))
        assertNull(gear.update(1680.0,60.0,3000))
        assertNull(gear.update(750.0,0.0,3300))
    }
}
