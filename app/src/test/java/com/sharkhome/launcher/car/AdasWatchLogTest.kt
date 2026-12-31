package com.sharkhome.launcher.car

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class AdasWatchLogTest {
    @TempDir
    lateinit var tmp: File

    @Test
    fun appendsTimestampedLines() {
        val log = AdasWatchLog(tmp, maxBytes = 10_000, clock = { 0L })
        log.start()
        log.append("dms.master 1->2  (caradapter.assist.getDmsSwitchStatus)")
        log.flush()
        log.stop()
        val text = log.file.readText()
        assertTrue(text.contains("dms.master 1->2"))
        assertTrue(text.contains("1970-01-01"))
    }

    @Test
    fun rotatesAtTheCapAndKeepsOneBackup() {
        val log = AdasWatchLog(tmp, maxBytes = 80, clock = { 1L })
        log.start()
        repeat(20) { log.append("line-$it-xxxxxxxxxxxxxxxxxxxx") }
        log.flush()
        log.stop()
        assertTrue(log.file.isFile)
        assertTrue(log.backup.isFile)
        assertTrue(log.file.length() <= 80 + 80)
        val extras = tmp.listFiles()?.filter { it.name.startsWith("adas-watch.log") } ?: emptyList()
        assertEquals(2, extras.size)
        log.clear()
        assertFalse(log.file.exists())
        assertFalse(log.backup.exists())
    }
}
