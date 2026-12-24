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
    fun append(file: File, timestamp: Long, values: Map<String, Double>) {
        val rows = values.filter { (key, value) -> key.matches(Regex("[A-Za-z0-9_]+")) && value.isFinite() }
        if (rows.isNotEmpty()) file.appendText(rows.entries.joinToString("") { (key, value) -> "$timestamp,$key,$value\n" })
    }
}
