package app.vivy.android

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Transient labels only. Core owns file access and the committed cards. */
internal data class OpheliaTransfer(val room: String, val uid: String, val revision: String,
                                    val names: List<String>) {
    fun matches(owner: String?, source: String) = room == owner && uid == source
    fun moving(owner: String?, source: String, draft: String) =
        matches(owner, source) && revision == draft && revision.isNotEmpty()
}

/** Core owns the actual conversation. Keep only references and a pending admission. */
internal data class OpheliaThread(val room: String, val ids: List<String>, val pending: String = "",
                                  val pendingShare: String = "", val pendingQuote: Boolean = false) {
    init { require(!pendingQuote || pending.isNotBlank()) }
    init {
        if (pendingShare.isNotEmpty())
            require(pending.isNotBlank() && UUID.fromString(pendingShare).toString() == pendingShare)
    }
    // IDs are persisted oldest first. The reverse-layout reader appends older
    // rows after the visible window, so a new send cannot move its cursor.
    fun older(loaded: Int, oldest: String?): List<String> {
        val end = ids.size - loaded
        check(end >= 0 && ids.getOrNull(end) == oldest)
        return ids.subList((end - 12).coerceAtLeast(0), end).asReversed()
    }

    /** null means stale. An admitted retry already owns its imports in Core. */
    fun revisionFor(current: String, retryUid: String?): String? = when {
        retryUid == null -> current.takeIf { pending.isEmpty() }
        retryUid != ids.lastOrNull() -> null
        pending.isEmpty() -> ""
        else -> pendingShare.takeIf { it == current }
    }

    // Only a not-yet-admitted reply needs local context. An accepted retry resumes Core.
    fun preceding(retryUid: String?): String? = when {
        retryUid == null && pending.isEmpty() -> ids.lastOrNull().orEmpty()
        retryUid != null && pending.isNotEmpty() && retryUid == ids.lastOrNull() ->
            ids.getOrNull(ids.lastIndex - 1).orEmpty()
        else -> null
    }

    // A draft belongs to this room at this point in its history. It never enters a
    // request until the user sends it. Keep the disk copy outside Android backup.
    // User messages have random UUIDs. A deterministic receipt never consumes a draft.
    private val anchor get() = room + "/" + ids.lastOrNull { !isNotice(it) }.orEmpty()

    fun appendNotice(root: File, uid: String): OpheliaThread {
        require(isNotice(uid) && pending.isEmpty())
        return if (uid in ids) this else replace(root, copy(ids = ids + uid))
    }
    fun draft(root: File): String = synchronized(lock) {
        if (pending.isNotEmpty()) return ""
        edits.get()?.let { return if (it.anchor == anchor) it.text else "" }
        val path = draftPath(root)
        if (Files.notExists(path)) return ""
        check(!Files.isSymbolicLink(path))
        Files.newInputStream(path).buffered().let { java.io.DataInputStream(it) }.use { input ->
            if (input.readUTF() != anchor) return ""
            val count = input.readInt()
            check(count >= 0 && count.toLong() * 2 <= Files.size(path))
            buildString { repeat(count) { append(input.readChar()) } }
        }
    }

    fun edit(root: File, text: String) = edit(text) { root }

    fun edit(text: String, root: () -> File) {
        require(pending.isEmpty())
        val change = Draft(anchor, text)
        edits.set(change)
        writer.schedule({ if (edits.get() === change) flush(root()) }, 250, TimeUnit.MILLISECONDS)
    }

    fun flush(root: File) = synchronized(lock) {
        val change = edits.get() ?: return@synchronized
        val path = draftPath(root)
        if (change.text.isEmpty()) Files.deleteIfExists(path)
        else {
            val temp = File.createTempFile("ophelia-draft", ".tmp", root)
            try {
                temp.outputStream().buffered().let { java.io.DataOutputStream(it) }.use { out ->
                    out.writeUTF(change.anchor)
                    out.writeInt(change.text.length)
                    change.text.forEach { out.writeChar(it.code) }
                }
                Files.move(temp.toPath(), path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } finally { temp.delete() }
        }
        edits.compareAndSet(change, null)
        Unit
    }

    fun begin(root: File, text: String, shareId: String = "", quoted: Boolean = false): OpheliaThread {
        require(pending.isEmpty() && text.isNotBlank() && text.length <= 1600)
        return replace(root, copy(ids = ids + UUID.randomUUID().toString(), pending = text, pendingShare = shareId, pendingQuote = quoted)).also {
            edit(root, "")
            flush(root)
        }
    }

    fun accept(root: File, uid: String, goal: String): OpheliaThread {
        require(ids.last() == uid && goal == pending && pending.isNotBlank())
        return replace(root, copy(pending = "", pendingShare = "", pendingQuote = false))
    }

    fun unsend(root: File, uid: String): OpheliaThread {
        require(ids.last() == uid && pending.isNotBlank())
        return replace(root, copy(ids = ids.dropLast(1), pending = "", pendingShare = "", pendingQuote = false)).also {
            it.edit(root, pending)
            it.flush(root)
        }
    }

    private fun replace(root: File, next: OpheliaThread) = synchronized(lock) {
        check(open(root) == this)
        save(root, next)
    }

    companion object {
        fun isNotice(uid: String) = uid.getOrNull(14) == '3'
        fun noticeId(room: String, job: String, status: String) =
            UUID.nameUUIDFromBytes("receipt/$room/$job/$status".toByteArray()).toString()

        private val lock = Any()
        private data class Draft(val anchor: String, val text: String)
        private val edits = java.util.concurrent.atomic.AtomicReference<Draft?>()
        private val writer = ScheduledThreadPoolExecutor(1) { job ->
            Thread(job, "OpheliaDraft").apply { isDaemon = true }
        }.apply {
            setKeepAliveTime(5, TimeUnit.SECONDS)
            allowCoreThreadTimeOut(true)
        }
        private fun draftPath(root: File) = File(root, "ophelia-draft.bin").toPath()
        private fun path(root: File) = File(root, "ophelia-thread.bin").toPath()
        private fun save(root: File, next: OpheliaThread): OpheliaThread {
            val temp = File.createTempFile("ophelia", ".tmp", root)
            try {
                temp.outputStream().use { stream ->
                    val out = java.io.DataOutputStream(stream.buffered())
                    out.writeUTF(next.room)
                    out.writeInt(next.ids.size)
                    next.ids.forEach(out::writeUTF)
                    out.writeUTF(next.pending)
                    if (next.pendingShare.isNotEmpty() || next.pendingQuote) out.writeUTF(next.pendingShare)
                    if (next.pendingQuote) out.writeBoolean(true)
                    out.flush()
                    stream.fd.sync()
                }
                Files.move(temp.toPath(), path(root), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } finally { temp.delete() }
            return next
        }
        fun open(root: File): OpheliaThread = synchronized(lock) {
            val file = path(root)
            check(!Files.isSymbolicLink(file))
            if (Files.notExists(file)) return save(root, OpheliaThread(UUID.randomUUID().toString(), emptyList()))
            Files.newInputStream(file).buffered().let { java.io.DataInputStream(it) }.use { input ->
                fun uid() = input.readUTF().also { require(UUID.fromString(it).toString() == it) }
                val room = uid()
                val count = input.readInt()
                check(count >= 0 && count <= Files.size(file) / 38)
                val refs = List(count) { uid() }
                val pending = input.readUTF()
                // Legacy records end immediately after the pending message.
                input.mark(1)
                val share = if (input.read() == -1) "" else {
                    input.reset()
                    input.readUTF()
                }
                val quoted = when (input.read()) {
                    -1 -> false
                    1 -> true
                    else -> throw java.io.IOException("Invalid pending quote")
                }
                check(pending.length <= 1600 && (pending.isEmpty() || count > 0) && input.read() == -1)
                OpheliaThread(room, refs, pending, share, quoted)
            }
        }
    }
}

// Published Core items are immutable. A provisional stream occupies only
// the next slot and never replaces an earlier message.
internal data class OpheliaLine(val id: String, val text: String)

internal fun opheliaLines(job: String, earlier: List<OpheliaLine>, parts: List<OpheliaLine>,
                          finalText: String): List<OpheliaLine> {
    if (earlier.lastOrNull()?.id == "$job/final") return earlier
    val lines = linkedMapOf<String, OpheliaLine>()
    for (item in earlier + parts) {
        if (item.id.startsWith("$job/comment:") && item.text.isNotBlank())
            lines.putIfAbsent(item.id, item)
    }
    val final = OpheliaLine("$job/final", finalText)
    if (final.text.isNotBlank() && final.text != lines.values.lastOrNull()?.text) lines[final.id] = final
    return lines.values.toList()
}

// No goal or Core job exists for an assistant who speaks first. Never add its uid to turn ids.
internal data class OpheliaOpening(val uid: String, val text: String) {
    init {
        require(UUID.fromString(uid).toString() == uid && text.isNotBlank() && text.length <= 4000)
    }
    fun guidance() = "Ophelia's preceding assistant message (context only):\n" + text.take(2100).trimEnd { it.isHighSurrogate() }

    companion object {
        private fun path(root: File, room: String): java.nio.file.Path {
            require(UUID.fromString(room).toString() == room)
            return File(root, "ophelia-opening-$room.bin").toPath()
        }

        fun read(root: File, room: String): OpheliaOpening? {
            val file = path(root, room)
            check(!Files.isSymbolicLink(file))
            if (Files.notExists(file)) return null
            return java.io.DataInputStream(Files.newInputStream(file).buffered()).use {
                check(it.readUTF() == room)
                OpheliaOpening(it.readUTF(), it.readUTF()).also { _ -> check(it.read() == -1) }
            }
        }
    }

    fun publish(root: File, state: OpheliaThread, idle: () -> Boolean): Boolean {
        if (state.ids.isNotEmpty() || !idle()) return false
        val tmp = File.createTempFile("ophelia-opening", ".tmp", root)
        try {
            tmp.outputStream().use { stream ->
                val out = java.io.DataOutputStream(stream.buffered())
                out.writeUTF(state.room)
                out.writeUTF(uid)
                out.writeUTF(text)
                out.flush()
                stream.fd.sync()
            }
            synchronized(Companion) {
                val file = path(root, state.room)
                if (!Files.notExists(file)) return read(root, state.room) == this
                if (OpheliaThread.open(root) != state || state.draft(root).isNotEmpty() || !idle()) return false
                Files.move(tmp.toPath(), file, StandardCopyOption.ATOMIC_MOVE)
                return true
            }
        } finally { tmp.delete() }
    }
}

/** An installer receipt is not an assistant message or a running model request. */
internal enum class OpheliaInstall(val watching: Boolean = false) {
    WAITING(true), INSTALLING(true), CHECKING(true), EVIDENCE, CANCELLED, FAILED, RESULT;

    companion object {
        fun phase(status: String, receipt: String?) = when (status) {
            "Awaiting install" -> WAITING
            "Installing" -> INSTALLING
            "Checking update" -> CHECKING
            else -> when (receipt) {
                "cancelled" -> CANCELLED
                "blocked", "failed", "interrupted" -> FAILED
                "verified", "failedChecks", "awaitingEvidence", "installed", "checking" -> RESULT
                else -> if (status == "Awaiting evidence") EVIDENCE else null
            }
        }
    }
}

/** Only a final, paired reply can be previewed. Never select a turn on entry. */
internal class NoteSource private constructor(val room: String, val uid: String, val question: String, val answer: String) {
    fun matches(query: String, browse: Boolean) =
        if (query.isBlank()) browse else question.contains(query.trim(), ignoreCase = true)

    companion object {
        fun from(room: String, uid: String, status: String, job: String, goal: String,
                 lines: List<OpheliaLine>): NoteSource? {
            if ((status != "Completed" && status != "Answered") || job.isBlank() ||
                OpheliaThread.isNotice(uid) || goal.isBlank() || goal.length > 8000) return null
            val answer = lines.lastOrNull()?.takeIf { it.id == "$job/final" }?.text ?: return null
            if (answer.isBlank() || answer.length > 8000) return null
            return NoteSource(room, uid, goal, answer)
        }
    }
}
