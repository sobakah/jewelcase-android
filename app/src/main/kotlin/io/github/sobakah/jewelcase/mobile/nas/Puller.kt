package io.github.sobakah.jewelcase.mobile.nas

import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.WordedException
import io.github.sobakah.jewelcase.mobile.plainMessage
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Where the pull's files come from: the NAS (WebDAV), or a fake in tests. */
interface RemoteLibrary {
    /**
     * Every file of the music folder but those in [excluded], which isn't even looked into where
     * that saves requests. Throws [IOException].
     */
    fun files(excluded: ExcludedFolders): List<RemoteFile>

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

    /** The file at [path] as it is now; null: none. */
    fun local(path: String): LocalFile?

    /** What is downloaded of [path] already (its hidden part file); null: nothing. */
    fun part(path: String): LocalFile?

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
 * apart from them the version each part file is of (only a part of the same version is resumed;
 * with the part's date once it's whole and about to be renamed into place) and the user's answers
 * about files of their own.
 */
class PulledFiles(private val file: File) {
    private val partsFile = File(file.parentFile, file.nameWithoutExtension + "-parts.json")
    private val answersFile = File(file.parentFile, file.nameWithoutExtension + "-answers.json")

    fun load(): MutableMap<String, Pulled> = read(file)

    fun save(pulled: Map<String, Pulled>) = write(file, pulled)

    fun loadParts(): MutableMap<String, Pulled> = read(partsFile)

    fun saveParts(parts: Map<String, Pulled>) = write(partsFile, parts)

    fun loadAnswers(): Map<String, Answer> = readArrays(answersFile) { path, a ->
        Answer(
            a.getBoolean(0),
            Differing(RemoteFile(path, a.getLong(1), a.getLong(2)), LocalFile(path, a.getLong(3), a.getLong(4)))
        )
    }

    /** The answers about [files]; earlier ones about others stay. */
    @Synchronized
    fun answer(files: List<Differing>, replace: Boolean) =
        saveAnswers(loadAnswers() + files.associate { it.nas.path to Answer(replace, it) })

    /** The pull was stopped by the user: what it would have replaced is asked about again. */
    @Synchronized
    fun forgetReplacing() = saveAnswers(loadAnswers().filterValues { !it.replace })

    private fun saveAnswers(answers: Map<String, Answer>) = writeArrays(answersFile, answers) {
        val (nas, here) = it.about
        JSONArray().put(it.replace).put(nas.size).put(nas.modified).put(here.size).put(here.modified)
    }

    private fun read(file: File) = readArrays(file) { _, a ->
        Pulled(a.getLong(0), a.getLong(1), if (a.length() > 2) a.getLong(2) else null)
    }

    private fun write(file: File, pulled: Map<String, Pulled>) = writeArrays(file, pulled) { p ->
        JSONArray().put(p.size).put(p.modified).apply { p.here?.let { put(it) } }
    }

    @Synchronized
    private fun <T> readArrays(file: File, value: (String, JSONArray) -> T): MutableMap<String, T> = try {
        val json = JSONObject(file.readText())
        json.keys().asSequence().associateWithTo(HashMap()) { path -> value(path, json.getJSONArray(path)) }
    } catch (_: IOException) {
        HashMap()
    } catch (_: JSONException) {
        HashMap()
    }

    @Synchronized
    private fun <T> writeArrays(file: File, values: Map<String, T>, array: (T) -> JSONArray) {
        val json = JSONObject()
        values.forEach { (path, v) -> json.put(path, array(v)) }
        val temp = File(file.parentFile, file.name + ".new")
        temp.writeText(json.toString())
        if (!temp.renameTo(file)) {
            throw WordedException(R.string.nas_error_record_not_saved, message = "${file.name} can't be saved")
        }
    }
}

/**
 * Runs a [PullPlan] (DESIGN.md §4.4): each file into its part file (resumed where an earlier
 * pull stopped), checked against the NAS's size, then renamed into place; the record is saved
 * after each, so a stopped pull keeps what it finished. A file that fails is left out; when the
 * NAS itself is gone or no longer takes the login, the pull ends.
 */
class Puller(
    private val remote: RemoteLibrary,
    private val target: PullTarget,
    private val record: PulledFiles,
    /** A failure as the user reads it. */
    private val words: (Throwable) -> String = ::plainMessage,
    /** Left alone on both sides: not downloaded, and what's on the phone from them stays. */
    private val excluded: ExcludedFolders = ExcludedFolders(),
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
        val nas = async(Dispatchers.IO) {
            remote.files(excluded).also { log("plan: NAS ${it.size} files in ${ms(start)} ms") }
        }
        val phone = target.files()
        log("plan: phone ${phone.size} files in ${ms(start)} ms")
        val remote = PhoneNames.of(nas.await(), phone.keys)
        // Not in the NAS's list now, but not gone from it.
        val pulled = recorded(phone).filterKeys { !excluded.has(it) }
        PullPlan.of(remote, phone, pulled, record.loadAnswers())
    }

    /** The record, with the files a pull renamed into place but was ended before writing down. */
    private fun recorded(phone: Map<String, LocalFile>): Map<String, Pulled> {
        val pulled = record.load()
        val parts = record.loadParts()
        val placed = parts.filter { (path, part) -> phone[path]?.let(part::wrote) == true }
        if (placed.isNotEmpty()) {
            pulled += placed
            record.save(pulled)
            record.saveParts(parts - placed.keys)
        }
        return pulled
    }

    /** Throws [NoRoom] before writing anything when the phone hasn't room for [plan]. */
    fun checkRoom(plan: PullPlan) {
        val local = target.files()
        val needed = plan.download.sumOf { file ->
            // A file replaced frees its old copy; a part file is there already.
            (file.size - (local[file.path]?.size ?: 0L) - partSize(file.path)).coerceAtLeast(0)
        }
        val free = target.freeBytes()
        if (needed + reserveBytes > free) throw NoRoom(needed, free)
    }

    suspend fun run(plan: PullPlan, progress: (Progress) -> Unit = {}): Result {
        val start = System.nanoTime()
        checkRoom(plan)
        log("room checked in ${ms(start)} ms")
        val pulled = record.load()
        plan.adopt.forEach { pulled[it.path] = Pulled(it.size, it.modified, plan.local[it.path]?.modified) }
        plan.forget.forEach { pulled.remove(it) }
        record.save(pulled)
        val total = plan.bytes
        var done = 0L
        val failed = mutableListOf<Pair<String, String>>()
        var waiting = 0L
        var unanswered = 0
        plan.download.forEachIndexed { i, file ->
            coroutineContext.ensureActive()
            if (i == 1) log("first file done after ${ms(start)} ms")
            progress(Progress(done, total, i, plan.download.size, file.path))
            try {
                waiting +=
                    fetch(file, plan.local[file.path]) { bytes ->
                        progress(Progress(done + bytes, total, i, plan.download.size, file.path))
                    }
                pulled[file.path] = Pulled(file.size, file.modified, target.local(file.path)?.modified)
                record.save(pulled)
                // Only now: until then it's what tells that the file in place is the pull's.
                record.saveParts(record.loadParts() - file.path)
                unanswered = 0
            } catch (e: CancellationException) {
                throw e
            } catch (e: SecurityException) {
                throw e // the folder's permission is gone, for every file
            } catch (e: Exception) {
                // Not only IOExceptions: a document provider throws others too.
                unanswered = if ((e as? DavException)?.noAnswer == true) unanswered + 1 else 0
                if (unanswered == NO_ANSWERS || (e as? DavException)?.status == 401) throw e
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

    /**
     * Deletes files the pull wrote and the NAS no longer has (after the user agreed). One changed
     * since, also since the user was asked, is the user's: it stays, and its record goes.
     */
    fun deleteGone(paths: List<String>) {
        val pulled = record.load()
        for (path in paths) {
            if (excluded.has(path)) continue // left out since the user was asked
            val own = pulled[path] ?: continue // only the pull's own copies
            if (target.local(path)?.let(own::wrote) == true) target.delete(path)
            pulled.remove(path)
        }
        record.save(pulled)
    }

    /**
     * Downloads [file] into place, where [replaced] was when planning (null: nothing); returns
     * the nanoseconds spent besides reading the NAS's bytes.
     */
    private suspend fun fetch(file: RemoteFile, replaced: LocalFile?, copied: (Long) -> Unit): Long {
        val start = System.nanoTime()
        var reading = 0L
        val version = Pulled(file.size, file.modified)
        val parts = record.loadParts()
        // A part of another version (the NAS's file changed since) would mix two files. The
        // phone's date is only added once the part is whole.
        val same = parts[file.path]?.copy(here = null) == version
        val partSize = partSize(file.path)
        // Whole already: the app was ended before it was renamed into place.
        val whole = same && partSize == file.size
        val have = partSize.takeIf { it in 1 until file.size && same } ?: 0L
        if (have == 0L && !same) {
            parts[file.path] = version
            record.saveParts(parts)
        }
        if (!whole) reading = download(file, have, copied)
        val part = target.part(file.path)
        val size = part?.size ?: 0L
        if (part == null || size != file.size) throw notWhole(file.path, "$size of ${file.size} bytes arrived")
        // Put there or changed since the plan: the user's, and not asked about.
        if (target.local(file.path) != replaced) {
            throw WordedException(R.string.nas_error_changed_here, file.path, message = "${file.path}: changed here")
        }
        // The date stays when it's renamed: should the app end before the record is saved, the
        // next plan knows the file by it ([recorded]).
        parts[file.path] = version.copy(here = part.modified)
        record.saveParts(parts)
        target.commit(file.path)
        return System.nanoTime() - start - reading
    }

    /** Downloads [file] into its part file from byte [have]; returns the nanoseconds spent reading. */
    private suspend fun download(file: RemoteFile, have: Long, copied: (Long) -> Unit): Long {
        var reading = 0L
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
        return reading
    }

    private fun partSize(path: String) = target.part(path)?.size ?: 0L

    private fun ms(from: Long, to: Long = System.nanoTime()) = (to - from) / 1_000_000

    private companion object {
        const val BUFFER = 64 * 1024
        const val RESERVE = 1024L * 1024 * 1024

        /** Files in a row the NAS didn't answer for: it's gone, and each of the rest would wait too. */
        const val NO_ANSWERS = 2
    }
}
