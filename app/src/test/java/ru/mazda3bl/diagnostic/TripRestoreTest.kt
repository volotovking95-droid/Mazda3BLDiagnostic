package ru.mazda3bl.diagnostic

import java.io.*
import java.nio.file.Files
import java.util.zip.*
import org.junit.Assert.*
import org.junit.Test

class TripRestoreTest {
    private fun archive(rpm:String="953.0", name:String="report.txt"): ByteArray {
        val buf=ByteArrayOutputStream()
        ZipOutputStream(buf).use { zip ->
            for ((file,body) in mapOf(
                name to "Mazda 3 BL • 2010 • Z6 • FN4A-EL • 205/55 R16 • 0.12.0\n",
                "samples.csv" to "unix_ms,elapsed_ms,parameter,value\n1700000008200,8200,rpm,$rpm\n1700000008200,8200,speed,0.0\n",
                "elm.tsv" to "unix_ms\telapsed_ms\tcommand\tlatency_ms\tresponse\n1700000008100\t8100\t010D\t103\t410D00\n"
            )) {
                zip.putNextEntry(ZipEntry(file))
                zip.write(body.toByteArray())
                zip.closeEntry()
            }
        }
        return buf.toByteArray()
    }

    private fun withRoot(test:(File)->Unit) {
        val root=Files.createTempDirectory("restore").toFile()
        try { test(root) } finally { root.deleteRecursively() }
    }

    @Test fun oldTripCanBeRestoredAndExported() = withRoot { root ->
        val first=TripRestore.restore(root,archive().inputStream())
        assertTrue(first.added)
        assertEquals("trip_1700000000000",first.dir.name)
        assertEquals(1,TripFiles.list(root).size)
        val out=ByteArrayOutputStream()
        TripFiles.zip(first.dir,out)
        assertFalse(TripRestore.restore(root,out.toByteArray().inputStream()).added)
        assertEquals(1,TripFiles.list(root).size)
    }

    @Test fun sameTimestampPreservesBoth() = withRoot { root ->
        val first=TripRestore.restore(root,archive().inputStream())
        val second=TripRestore.restore(root,archive("840.0").inputStream())
        assertNotEquals(first.dir,second.dir)
        assertTrue(File(first.dir,"samples.csv").readText().contains("953.0"))
        assertEquals(2,TripFiles.list(root).size)
    }

    @Test fun rejectsBadInputsAndCleansUp() = withRoot { root ->
        for (bytes in listOf(archive("NaN"),archive(name="../report.txt"),archive().copyOf(100))) {
            assertTrue(runCatching { TripRestore.restore(root,bytes.inputStream()) }.isFailure)
            assertTrue(root.listFiles().orEmpty().isEmpty())
        }
    }

    @Test fun discoversCachedArchives() = withRoot { root ->
        val dir=File(root,"trip_exports").apply { mkdir() }
        val file=File(dir,"Mazda-trip_1700000000003.zip").apply { writeBytes(archive()) }
        assertEquals(listOf(file),TripRestore.backups(root,root))
        file.inputStream().use { TripRestore.restore(root,it,file.name) }
        assertTrue(TripRestore.backups(root,root).isEmpty())
    }
}
