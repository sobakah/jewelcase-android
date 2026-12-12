package io.github.sobakah.jewelcase.mobile.nas

import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.WordedException
import io.github.sobakah.jewelcase.mobile.plainMessage
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Where the pull's files come from: the NAS (WebDAV), or a fake in tests. */
interface RemoteLibrary {
    /** Every file of the music folder. Throws [IOException]. */
    fun files(): List<RemoteFile>

    /** [file] from byte [from] on; [Opened.partial] false when it starts at 0 instead. */
    fun open(file: RemoteFile, from: Long): Opened

    class Opened(val stream: InputStream, val partial: Boolean, private val close: () -> Unit = {}) : AutoCloseable {
        override fun close() {
            stream.close()
            close.invoke()
        }
    }
}

/** Where the pull writes: the phone's music folder (SAF), or a fake in tests. */
interface PullTarget {
    /** The music folder's files (not hidden ones). */
    fun files(): Map<String, LocalFile>

    /** How much of [path] is downloaded already (its hidden part file), 0 without one. */
    fun partSize(path: String): Long

    /** The part file of [path], from its end ([append]) or emptied. */
    fun openPart(path: String, append: Boolean): OutputStream

    /** The part file becomes [path], replacing what was there. */
    fun commit(path: String)

    fun delete(path: String)

    /** Free space on the folder's storage, bytes. */
    fun freeBytes(): Long
}

/**
 * The files the pull wrote and the NAS's size and date for each (a JSON file of the app's), and
 * apart from them the version each part file is of: only a part of the same version is resumed.
 */
class PulledFiles(private val file: File) {
    private val partsFile = File(file.parentFile, file.nameWithoutExtension + "-parts.json")

    fun load(): MutableMap<String, Pulled> = read(file)

    fun save(pulled: Map<String, Pulled>) = write(file, pulled)

    fun loadParts(): MutableMap<String, Pulled> = read(partsFile)

    fun saveParts(parts: Map<String, Pulled>) = write(partsFile, parts)

    @Synchronized
    private fun read(file: File): MutableMap<String, Pulled> = try {
        val json = JSONObject(file.readText())
        json.keys().asSequence().associateWithTo(HashMap()) { path ->
            val pair = json.getJSONArray(path)
            Pulled(pair.getLong(0), pair.getLong(1))
        }
    } catch (_: IOException) {
        HashMap()
    } catch (_: JSONException) {
        HashMap()
    }

    @Synchronized
    private fun write(file: File, pulled: Map<String, Pulled>) {
        val json = JSONObject()
        pulled.forEach { (path, p) -> json.put(path, JSONArray().put(p.size).put(p.modified)) }
        val temp = File(file.parentFile, file.name + ".new")
        temp.writeText(json.toString())
        if (!temp.renameTo(file)) throw IOException("${file.name} can't be saved")
    }
}

/**
 * Runs a [PullPlan] (DESIGN.md §4.4): each file into its part file (resumed where an earlier
 * pull stopped), checked against the NAS's size, then renamed into place; the record is saved
 * after each, so a stopped pull keeps what it finished.
 */
class Puller(
    private val remote: RemoteLibrary,
    private val target: PullTarget,
    private val record: PulledFiles,
    /** A failure as the user reads it. */
    private val words: (Throwable) -> String = ::plainMessage,
    /** How long the steps took (JcNasPull in the app). */
    private val log: (String) -> Unit = {}
) {
    /** Room the phone keeps free besides the pull. */
    var reserveBytes: Long = RESERVE

    data class Progress(
        val doneBytes: Long,
        val totalBytes: Long,
        val doneFiles: Int,
        val totalFiles: Int,
        val current: String?
    )

    data class Result(val downloaded: Int, val adopted: Int, val failed: List<Pair<String, String>>)

    class NoRoom(val needed: Long, val free: Long) : IOException("Needs $needed bytes, $free free")

    /** The plan for now: the NAS's list and the phone's (read at the same time), and the record. */
    suspend fun plan(): PullPlan = coroutineScope {
        val start = System.nanoTime()
        val nas = async(Dispatchers.IO) { remote.files().also { log("plan: NAS ${it.size} files in ${ms(start)} ms") } }
        val phone = target.files()
        log("plan: phone ${phone.size} files in ${ms(start)} ms")
        PullPlan.of(nas.await(), phone, record.load())
    }

    /** Throws [NoRoom] before writing anything when the phone hasn't room for [plan]. */
    fun checkRoom(plan: PullPlan) {
        val local = target.files()
        val needed = plan.download.sumOf { file ->
            // A file replaced frees its old copy; a part file is there already.
            (file.size - (local[file.path]?.size ?: 0L) - target.partSize(file.path)).coerceAtLeast(0)
        }
        val free = target.freeBytes()
        if (needed + reserveBytes > free) throw NoRoom(needed, free)
    }

    suspend fun run(plan: PullPlan, progress: (Progress) -> Unit = {}): Result {
        val start = System.nanoTime()
        checkRoom(plan)
        log("room checked in ${ms(start)} ms")
        val pulled = record.load()
        plan.adopt.forEach { pulled[it.path] = Pulled(it.size, it.modified) }
        plan.forget.forEach { pulled.remove(it) }
        record.save(pulled)
        val total = plan.bytes
        var done = 0L
        val failed = mutableListOf<Pair<String, String>>()
        var waiting = 0L
        plan.download.forEachIndexed { i, file ->
            coroutineContext.ensureActive()
            if (i == 1) log("first file done after ${ms(start)} ms")
            progress(Progress(done, total, i, plan.download.size, file.path))
            try {
                waiting +=
                    fetch(file) { bytes -> progress(Progress(done + bytes, total, i, plan.download.size, file.path)) }
                pulled[file.path] = Pulled(file.size, file.modified)
                record.save(pulled)
            } catch (e: IOException) {
                failed += file.path to words(e)
            }
            done += file.size
        }
        progress(Progress(done, total, plan.download.size, plan.download.size, null))
        log(
            "${plan.download.size} files, ${total / 1_000_000} MB in ${ms(
                start
            )} ms, ${waiting / 1_000_000} ms of it outside the transfers"
        )
        return Result(plan.download.size - failed.size, plan.adopt.size, failed)
    }

    private fun notWhole(path: String, why: String) =
        WordedException(R.string.nas_error_not_whole, path, message = "$path: $why")

    /** Deletes files the pull wrote and the NAS no longer has (after the user agreed). */
    fun deleteGone(paths: List<String>) {
        val pulled = record.load()
        for (path in paths) {
            if (path !in pulled) continue // only the pull's own copies
            target.delete(path)
            pulled.remove(path)
        }
        record.save(pulled)
    }

    /** Downloads [file] into place; returns the nanoseconds spent besides reading the NAS's bytes. */
    private suspend fun fetch(file: RemoteFile, copied: (Long) -> Unit): Long {
        val start = System.nanoTime()
        var reading = 0L
        val version = Pulled(file.size, file.modified)
        val parts = record.loadParts()
        // A part of another version (the NAS's file changed since) would mix two files.
        val have = target.partSize(file.path).takeIf { it in 1 until file.size && parts[file.path] == version } ?: 0L
        if (have == 0L && parts[file.path] != version) {
            parts[file.path] = version
            record.saveParts(parts)
        }
        remote.open(file, have).use { opened ->
            val from = if (opened.partial) have else 0L
            target.openPart(file.path, append = from > 0).use { out ->
                var written = from
                val buffer = ByteArray(BUFFER)
                while (true) {
                    coroutineContext.ensureActive()
                    val before = System.nanoTime()
                    val n = opened.stream.read(buffer)
                    reading += System.nanoTime() - before
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    written += n
                    copied(written)
                    if (written > file.size) throw notWhole(file.path, "longer on the NAS than listed")
                }
            }
        }
        val size = target.partSize(file.path)
        if (size != file.size) throw notWhole(file.path, "$size of ${file.size} bytes arrived")
        target.commit(file.path)
        parts.remove(file.path)
        record.saveParts(parts)
        return System.nanoTime() - start - reading
    }

    private fun ms(from: Long, to: Long = System.nanoTime()) = (to - from) / 1_000_000

    private companion object {
        const val BUFFER = 64 * 1024
        const val RESERVE = 1024L * 1024 * 1024
    }
}
