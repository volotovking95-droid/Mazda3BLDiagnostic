package ru.mazda3bl.diagnostic

import java.io.File
import java.util.UUID

internal class SessionStore(private val directory: File) {
    fun list(): List<File> = directory.listFiles()?.filter { it.isFile && it.extension == "csv" }
        ?.sortedByDescending { it.lastModified() } ?: emptyList()
    fun start(demo: Boolean): File {
        check(directory.exists() || directory.mkdirs())
        val file = File(directory, "${if (demo) "demo" else "obd"}_${System.currentTimeMillis()}_${UUID.randomUUID()}.csv")
        file.writeText("timestamp_ms,parameter,value\n")
        return file
    }
    fun series(file: File, parameter: String, limit: Int = 600): List<Pair<Long, Double>> {
        require(limit >= 2)
        fun parse(line: String): Pair<Long, Double>? {
            val f = line.split(',')
            if (f.size != 3 || f[1] != parameter) return null
            val time = f[0].toLongOrNull() ?: return null
            val value = f[2].toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
            return time to value
        }
        val count = file.useLines { it.drop(1).count { line -> parse(line) != null } }
        val stride = maxOf(1, kotlin.math.ceil((count - 1).toDouble() / (limit - 1)).toInt())
        return file.useLines { lines -> lines.drop(1).mapNotNull { parse(it) }.filterIndexed { index, _ -> index % stride == 0 || index == count - 1 }.toList() }
    }
    fun duration(file: File): Long? {
        var first: Long? = null
        var last: Long? = null
        file.useLines { lines -> lines.drop(1).forEach { line ->
            val f = line.split(',')
            val t = f.firstOrNull()?.toLongOrNull()
            if (f.size == 3 && t != null && f[2].toDoubleOrNull()?.isFinite() == true) {
                first = first?.let { minOf(it, t) } ?: t
                last = last?.let { maxOf(it, t) } ?: t
            }
        } }
        return first?.let { (last ?: it) - it }
    }
    fun summarize(file: File): Map<String, SampleStats> {
        val stats = mutableMapOf<String, SampleStats>()
        file.useLines { lines -> lines.drop(1).forEach { line ->
            val fields = line.split(',')
            if (fields.size == 3 && fields[0].toLongOrNull() != null) {
                recordSample(stats[fields[1]], fields[2].toDoubleOrNull())?.let { stats[fields[1]] = it }
            }
        } }
        return stats
    }
    fun append(file: File, timestamp: Long, values: Map<String, Double>) {
        val rows = values.filter { (key, value) -> key.matches(Regex("[A-Za-z0-9_]+")) && value.isFinite() }
        if (rows.isNotEmpty()) file.appendText(rows.entries.joinToString("") { (key, value) -> "$timestamp,$key,$value\n" })
    }
}
