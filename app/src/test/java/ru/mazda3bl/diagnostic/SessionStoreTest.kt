package ru.mazda3bl.diagnostic
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class SessionStoreTest {
    @get:Rule val folder = TemporaryFolder()
    @Test fun persistsSeparateSessionsAndSummaries() {
        val store = SessionStore(folder.root)
        val real = store.start(false)
        val demo = store.start(true)
        store.append(real, 1000, mapOf("rpm" to 800.0, "bad" to Double.NaN))
        store.append(real, 3000, mapOf("rpm" to 1200.0))
        store.append(demo, 1000, mapOf("rpm" to 9999.0))
        val reopened = SessionStore(folder.root)
        assertEquals(2, reopened.list().size)
        assertEquals(1000.0, reopened.summarize(real).getValue("rpm").mean, 0.001)
        assertFalse(reopened.summarize(real).containsKey("bad"))
        assertEquals(2000L, reopened.duration(real)!!)
        assertEquals(9999.0, reopened.summarize(demo).getValue("rpm").mean, 0.001)
    }
    @Test fun limitsSeriesAndKeepsEndpoints() {
        val store = SessionStore(folder.root)
        val file = store.start(false)
        for (i in 0..100) store.append(file, i.toLong(), mapOf("rpm" to i.toDouble()))
        val points = store.series(file, "rpm", 10)
        assertTrue(points.size <= 10)
        assertEquals(0L, points.first().first)
        assertEquals(100L, points.last().first)
    }
    @Test fun emptySessionHasNoDurationOrSamples() {
        val store = SessionStore(folder.root)
        val file = store.start(false)
        assertNull(store.duration(file))
        assertTrue(store.summarize(file).isEmpty())
        assertTrue(store.series(file, "rpm").isEmpty())
    }
}
