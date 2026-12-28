package ru.mazda3bl.diagnostic

import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.ZipFile

internal object TripRestore {
    private const val MB = 1024L * 1024L
    private val limits = mapOf("samples.csv" to 64*MB, "elm.tsv" to 64*MB, "report.txt" to 4*MB)
    private val cached = Regex("Mazda-trip_([0-9]{12,14})[.]zip")
    private val parameter = Regex("[A-Za-z][A-Za-z0-9_]{0,63}")

    fun backups(root: File, cache: File): List<File> =
        File(cache,"trip_exports").listFiles().orEmpty().filter {
            val id = cached.matchEntire(it.name)?.groupValues?.get(1)
            it.isFile && id!=null && !File(root,"trip_$id").exists()
        }.sortedByDescending { it.name }

    private fun copy(input: InputStream, target: File, limit: Long): Long {
        val crc = CRC32()
        target.outputStream().buffered().use { out ->
            val buf = ByteArray(32768)
            var remaining = limit
            while (true) {
                val n = input.read(buf)
                if (n<0) break
                remaining -= n
                require(remaining>=0) { "Превышен размер файла" }
                crc.update(buf,0,n)
                out.write(buf,0,n)
            }
        }
        return crc.value
    }

    private fun fingerprint(file: File): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val block = ByteArray(32768)
            while (true) {
                val n = input.read(block)
                if (n<0) break
                digest.update(block,0,n)
            }
        }
        return digest.digest()
    }

    private fun checkLines(file: File, max: Int) {
        file.inputStream().buffered().use { input ->
            var len=0
            val buf=ByteArray(32768)
            while(true) {
                val n=input.read(buf)
                if(n<0) break
                for (i in 0 until n) {
                    if(buf[i].toInt()==10) len=0 else require(++len<=max)
                }
            }
        }
    }

    private fun validate(dir: File, samples: File = File(dir,"samples.csv")): Long {
        val trace = File(dir,"elm.tsv")
        val report = File(dir,"report.txt")
        checkLines(samples,256)
        checkLines(trace,131072)
        checkLines(report,131072)
        require(report.bufferedReader().use { it.readLine()?.startsWith("Mazda 3 BL")==true })
        require(trace.bufferedReader().use { it.readLine() }=="unix_ms\telapsed_ms\tcommand\tlatency_ms\tresponse")
        var start = -1L
        var rows = 0
        var previous = -1L
        samples.bufferedReader().use { reader ->
            require(reader.readLine()=="unix_ms,elapsed_ms,parameter,value")
            reader.forEachLine { row ->
                val f = row.split(',',limit=4)
                require(f.size==4 && parameter.matches(f[2]) && f[3].toDouble().isFinite())
                val elapsed = f[1].toLong()
                require(elapsed in 0L..86400000L && elapsed >= previous)
                previous = elapsed
                val unix = f[0].toLong()
                require(unix in 100000000000L..9999999999999L)
                if (start<0) start=unix-elapsed
                require(++rows<=1500000)
            }
        }
        require(start>0) { "Нет измерений" }
        return start
    }

    @Synchronized fun recover(dir: File, cache: File): File {
        require(File(dir,"recording").isFile)
        for ((name,limit) in limits) require(File(dir,name).length() in 1L..limit)
        val csv=File(dir,"samples.csv")
        try {
            validate(dir)
        } catch (bad: IllegalArgumentException) {
            // Repair only an incomplete final line. Never discard an interior error.
            val temp=File.createTempFile("repair-", ".tmp", dir)
            try {
                csv.copyTo(temp,overwrite=true)
                java.io.RandomAccessFile(temp,"rw").use { file ->
                    val end=file.length()
                    var p=end
                    while(p>0 && end-p<=256){
                        file.seek(p-1)
                        if(file.read()==10) break
                        p--
                    }
                    if(p==end || p==0L || end-p>256) throw bad
                    file.setLength(p)
                }
                validate(dir,temp)
                val backup=File(dir,"samples.csv.bak")
                if(!backup.exists()) csv.copyTo(backup)
                check(fingerprint(csv).contentEquals(fingerprint(backup)))
                Files.move(temp.toPath(),csv.toPath(),java.nio.file.StandardCopyOption.ATOMIC_MOVE)
            } finally { temp.delete() }
        }
        return TripArchive.prepare(dir,cache)
    }

    data class Result(val dir: File, val added: Boolean)

    @Synchronized fun restore(root: File, input: InputStream, hint: String? = null): Result {
        check(root.isDirectory || root.mkdirs())
        val temp = Files.createTempDirectory(root.toPath(),".restore-").toFile()
        try {
            val archive = File(temp,"input.zip")
            copy(input,archive,64*MB)
            val dir = File(temp,"data")
            check(dir.mkdir())
            ZipFile(archive).use { zip ->
                require(zip.size()==limits.size)
                val seen = mutableSetOf<String>()
                val entries = zip.entries()
                while(entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    val limit = requireNotNull(limits[entry.name])
                    require(seen.add(entry.name) && entry.size in 1L..limit)
                    val target = File(dir,entry.name)
                    val crc = zip.getInputStream(entry).use { copy(it,target,limit) }
                    require(crc==entry.crc && target.length()==entry.size)
                }
            }
            val inferred = validate(dir)
            val id = hint?.let { cached.matchEntire(it)?.groupValues?.get(1)?.toLongOrNull() }
                ?.takeIf { kotlin.math.abs(it-inferred)<60000L } ?: inferred
            val files = limits.keys.map { File(dir,it) }
            val fingerprints = files.map { fingerprint(it) }
            for (existing in TripFiles.list(root)) {
                if (files.indices.all { i ->
                    val old = File(existing,files[i].name)
                    old.isFile && old.length()==files[i].length() && fingerprint(old).contentEquals(fingerprints[i])
                }) return Result(existing,false)
            }
            var stamp=id
            while (File(root,"trip_$stamp").exists()) stamp++
            val dest=File(root,"trip_$stamp")
            Files.move(dir.toPath(),dest.toPath())
            return Result(dest,true)
        } finally { temp.deleteRecursively() }
    }
}
