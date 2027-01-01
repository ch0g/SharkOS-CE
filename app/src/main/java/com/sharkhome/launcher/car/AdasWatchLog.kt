package com.sharkhome.launcher.car

import java.io.BufferedWriter
import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Rolling ADAS watcher log. Same lines as logcat tag SharkAdas, with a wall-clock timestamp.
 * Caps the live file at [maxBytes] and keeps one `.1` backup, so the pair stays around 2 MB.
 * Appends run on a background thread.
 */
class AdasWatchLog(
    private val dir: File,
    private val maxBytes: Long = MAX_BYTES,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val queue = LinkedBlockingQueue<String>(QUEUE)
    private val running = AtomicBoolean(false)
    private var writer: BufferedWriter? = null
    private var thread: Thread? = null
    private val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)

    val file: File get() = File(dir, FILE_NAME)
    val backup: File get() = File(dir, "$FILE_NAME.1")

    fun start() {
        if (!running.compareAndSet(false, true)) return
        dir.mkdirs()
        thread = Thread({ drain() }, "SharkAdasLog").apply { isDaemon = true; start() }
    }

    fun stop() {
        running.set(false)
        queue.offer(STOP)
        thread?.join(1_500)
        thread = null
        closeWriter()
    }

    fun append(line: String) {
        if (!running.get()) start()
        val stamped = "${stamp.format(Date(clock()))} $line"
        if (!queue.offer(stamped)) {
            queue.poll()
            queue.offer(stamped)
        }
    }

    fun clear() {
        queue.clear()
        synchronized(this) {
            closeWriter()
            file.delete()
            backup.delete()
        }
    }

    fun snapshotFiles(): List<File> = listOf(backup, file).filter { it.isFile && it.length() > 0L }

    /** Oldest first: the `.1` backup, then the live file. Empty when nothing has been logged. */
    fun concatenatedBytes(): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        for (f in snapshotFiles()) {
            f.inputStream().use { it.copyTo(out) }
            if (out.size() > 0 && out.toByteArray().last() != '\n'.code.toByte()) out.write('\n'.code)
        }
        return out.toByteArray()
    }

    /** Blocks until queued lines are on disk. Used by tests and by Share. */
    fun flush(timeoutMs: Long = 2_000) {
        val latch = CountDownLatch(1)
        flushWait.set(latch)
        queue.offer(FLUSH_MARK)
        latch.await(timeoutMs, TimeUnit.MILLISECONDS)
        synchronized(this) { writer?.flush() }
    }

    private val flushWait = AtomicReference<CountDownLatch?>(null)

    private fun drain() {
        while (running.get() || queue.isNotEmpty()) {
            val line = try {
                queue.poll(200, TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                break
            } ?: continue
            if (line == STOP) break
            if (line == FLUSH_MARK) {
                synchronized(this) { writer?.flush() }
                flushWait.getAndSet(null)?.countDown()
                continue
            }
            writeLine(line)
        }
        synchronized(this) { writer?.flush() }
        flushWait.getAndSet(null)?.countDown()
    }

    @Synchronized
    private fun writeLine(line: String) {
        try {
            dir.mkdirs()
            val current = file
            val extra = line.toByteArray(Charsets.UTF_8).size + 1
            if (current.isFile && current.length() + extra > maxBytes) rotate()
            val w = writer ?: BufferedWriter(FileWriter(file, true)).also { writer = it }
            w.write(line)
            w.newLine()
            w.flush()
        } catch (_: Throwable) {
            closeWriter()
        }
    }

    private fun rotate() {
        closeWriter()
        if (backup.exists()) backup.delete()
        if (file.exists()) file.renameTo(backup)
    }

    private fun closeWriter() {
        try { writer?.flush() } catch (_: Throwable) {}
        try { writer?.close() } catch (_: Throwable) {}
        writer = null
    }

    companion object {
        const val FILE_NAME = "adas-watch.log"
        const val MAX_BYTES = 1_000_000L
        const val RELATIVE_DIR = "logs"
        private const val QUEUE = 2_000
        private const val STOP = "\u0000STOP"
        private const val FLUSH_MARK = "\u0000FLUSH"

        fun dir(externalFiles: File): File = File(externalFiles, RELATIVE_DIR)

        /** Path shown in Diagnostics and the PR: app-specific external storage. */
        const val PUBLIC_PATH = "/sdcard/Android/data/com.sharkhome.launcher/files/logs/adas-watch.log"
        const val DOWNLOADS_DIR = "/sdcard/Download"
        const val ADB_PULL = "adb pull /sdcard/Download/ ~/Desktop/sharkos-logs/"

        fun exportFileName(atMs: Long = System.currentTimeMillis()): String {
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(atMs))
            return "sharkos-adas-$stamp.log"
        }
    }
}
