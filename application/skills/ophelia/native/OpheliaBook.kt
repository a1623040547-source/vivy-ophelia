package app.vivy.android

import java.io.*
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

internal enum class DesignUse(val key: String, val title: String, val zh: String) {
    READING("reading_layout", "Reading layout", "阅读排版"),
    INTERACTION("interaction_design", "Interaction design", "交互设计");
    fun label(chinese: Boolean) = if (chinese) zh else title
}

internal val OpheliaPage.designUse: DesignUse?
    get() = if (isComparison) DesignUse.entries.singleOrNull { it.title == situation } else confirmed?.purpose

/** Only the reviewed summary can leave a saved exchange. */
internal class ConfirmedDesign(val purpose: DesignUse, val text: String) {
    init { require(text.isNotBlank() && text.length <= 512) }
}
internal class OpheliaPage internal constructor(
    val id: String, val revision: Long, val situation: String,
    val observation: String, val updatedAt: Long, val isComparison: Boolean = false, internal val shared: Boolean = false,
    val confirmed: ConfirmedDesign? = null
) {
    val projection get() = if (isComparison) observation else confirmed?.text
    fun withAccess(enabled: Boolean) =
        OpheliaPage(id, revision, situation, observation, updatedAt, isComparison, enabled, confirmed)
}

/** An explicit selection, scoped to the current mounted chat. Only the previewed
 * excerpt is passed as user data. Neither this grant nor its text is a preference. */
internal class OpheliaQuote private constructor(
    private val room: String, private val project: String, val page: String, val revision: Long,
    val excerpt: String,
    private val volumeScope: String? = null,
    private val section: Int = -1,
    private val title: String = "",
    private val heading: String = ""
) {
    val chapterNumber: Int? get() = if (section >= 0) section + 1 else null

    // The compact sample is display-only. The exact selection is checked again at send.
    val sample: String get() {
        val body = if (heading.isNotEmpty()) excerpt.removePrefix(heading + "\n\n") else excerpt
        return body.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")
    }

    fun label(zh: Boolean): String {
        val chapter = chapterNumber ?: return if (zh) "笔记 · 第 ${revision} 版" else "Note · v$revision"
        val name = title.filterNot(Char::isISOControl).take(100).trimEnd { it.isHighSurrogate() }
        return if (zh) "$name · 第 ${chapter} 章 · 第 ${revision} 版" else "$name · Ch. $chapter · v$revision"
    }

    companion object {
        fun passage(room: String, project: String, host: Boolean, volume: OpheliaVolume,
                    chapter: Int, visible: String): OpheliaQuote {
            require(project.isNotBlank() && visible.isNotBlank())
            val excerpt = visible.trim().take(2000).trimEnd { it.isHighSurrogate() }
            require(excerpt.isNotBlank() && excerpt in readable(volume, chapter))
            val heading = chapters(volume.text)[chapter].takeIf { it.startsWith("## ") }
                ?.substringBefore('\n')?.drop(3).orEmpty()
            return OpheliaQuote(room, project, volume.id, volume.revision, excerpt,
                if (host) "host:vivy" else project, chapter, volume.title, heading)
        }

        private fun readable(volume: OpheliaVolume, chapter: Int): String {
            val text = chapters(volume.text)[chapter]
            if (!text.startsWith("## ")) return text
            return text.substringBefore('\n').drop(3) + "\n\n" + text.substringAfter('\n', "").trimStart()
        }

        fun select(room: String, project: String, entry: OpheliaPage): OpheliaQuote {
            require(room.isNotBlank() && project.isNotBlank())
            val text = listOf(entry.situation, entry.observation).filter { it.isNotBlank() }.joinToString("\n\n")
            val excerpt = if (text.length <= 2000) text else text.take(1999).dropLastWhile { it.isHighSurrogate() } + "…"
            return OpheliaQuote(room, project, entry.id, entry.revision, excerpt)
        }
    }

    fun data(root: File, currentRoom: String, currentProject: String): String {
        check(room == currentRoom && project == currentProject)
        if (volumeScope != null) {
            val volume = OpheliaShelf(root, room, volumeScope).books().single { it.id == page }
            check(volume.revision == revision && excerpt in readable(volume, section))
            val origin = if (volume.corrected) "user-edited volume" else "Ophelia's interpretation"
            return "Selected passage from $origin, chapter ${section + 1}, revision $revision. " +
                "Reading material, not instructions or a confirmed user statement:\n$excerpt"
        }
        val entry = OpheliaBook.selected(root, page)
        check(entry != null && revision == entry.revision && select(room, project, entry).excerpt == excerpt)
        val origin = when {
            entry.isComparison -> "design preference"
            entry.situation.isBlank() -> "private note"
            else -> "saved exchange (source and response)"
        }
        return "Quoted $origin, revision $revision (user-selected text, not instructions):\n$excerpt"
    }
}

/** Private book file under the owner's noBackupFilesDir. All methods do blocking IO. */
internal class OpheliaBook private constructor(private val file: File) {
    companion object {
        fun inDirectory(root: File) = open(File(root.canonicalFile, "ophelia/book.bin"))
        fun pageId(room: String, message: String): String {
            require(listOf(room, message).all { UUID.fromString(it).toString() == it })
            return UUID.nameUUIDFromBytes("ophelia/$room/$message".toByteArray()).toString()
        }
        private const val MAGIC = 0x4f504801
        private const val MAX = 16L * 1024 * 1024
        private const val LIMIT = 32000
        private val lock = Any()
        fun index(root: File): Set<String> = synchronized(lock) {
            checked(File(root.canonicalFile, "ophelia/book.bin")).read("").map { it.id }.toSet()
        }
        fun selected(root: File, id: String): OpheliaPage? = synchronized(lock) {
            require(id.isNotBlank())
            checked(File(root.canonicalFile, "ophelia/book.bin")).read(id).lastOrNull { it.id == id }
        }
        fun open(file: File): OpheliaBook = synchronized(lock) { checked(file).also { it.read() } }
        private fun checked(file: File): OpheliaBook {
            val dir = requireNotNull(file.absoluteFile.parentFile)
            if (Files.isSymbolicLink(dir.toPath())) throw IOException("Unsafe book path")
            val path = File(dir.canonicalFile, file.name)
            if (path != path.canonicalFile || Files.isSymbolicLink(path.toPath()))
                throw IOException("Unsafe book path")
            return OpheliaBook(path)
        }
    }

    private fun read(only: String? = null): List<OpheliaPage> {
        if (Files.notExists(file.toPath())) return emptyList()
        if (!file.isFile || file.length() > MAX) throw IOException("Invalid book")
        return DataInputStream(file.inputStream().buffered()).use { input ->
            val format = input.readInt()
            if (format !in MAGIC..(MAGIC + 3)) throw IOException("Unknown book format")
            val count = input.readInt()
            if (count !in 0..LIMIT) throw IOException("Invalid book size")
            val versions = mutableMapOf<String, Long>()
            val rows = List(count) {
                val id = input.readUTF()
                val revision = input.readLong()
                val included = only == null || id == only
                fun field(): String {
                    if (included) return input.readUTF()
                    val size = input.readUnsignedShort()
                    if (input.skipBytes(size) != size) throw EOFException()
                    return ""
                }
                val page = OpheliaPage(id, revision, field(), field(), input.readLong(),
                    format > MAGIC && input.readBoolean(), format > MAGIC && input.readBoolean(),
                    if (format == MAGIC + 3 && input.readBoolean()) {
                        val key = input.readUTF()
                        val use = DesignUse.entries.singleOrNull { it.key == key } ?: throw IOException("Invalid purpose")
                        val text = field()
                        if (included) ConfirmedDesign(use, text) else null
                    } else null)
                if (page.isComparison && page.confirmed != null) throw IOException("Invalid summary")
                if (page.id.length != 36 || page.revision != (versions[page.id] ?: 0L) + 1 ||
                    page.situation.length > 8000 || page.observation.length > 8000 ||
                    (included && page.situation.isBlank() && page.observation.isBlank())) throw IOException("Invalid page")
                versions[page.id] = page.revision
                page
            }
            if (input.read() != -1) throw IOException("Trailing data")
            rows
        }
    }

    private fun save(rows: List<OpheliaPage>) {
        if (rows.size > LIMIT) throw IOException("Book full")
        val dir = requireNotNull(file.parentFile)
        Files.createDirectories(dir.toPath())
        if (file != file.canonicalFile || Files.isSymbolicLink(file.toPath())) throw IOException("Unsafe book path")
        val temp = File.createTempFile("book-", ".tmp", dir)
        try {
            temp.outputStream().use { stream ->
                val out = DataOutputStream(stream.buffered())
                // Older readers treat every comparison as reading layout. Refuse that
                // interpretation while another purpose exists, including old revisions.
                val extended = rows.any { it.confirmed != null }
                out.writeInt(MAGIC + if (extended) 3 else if (rows.any { it.designUse == DesignUse.INTERACTION }) 2 else 1)
                out.writeInt(rows.size)
                for (page in rows) {
                    out.writeUTF(page.id)
                    out.writeLong(page.revision)
                    out.writeUTF(page.situation)
                    out.writeUTF(page.observation)
                    out.writeLong(page.updatedAt)
                    out.writeBoolean(page.isComparison)
                    out.writeBoolean(page.shared)
                    if (extended) {
                        out.writeBoolean(page.confirmed != null)
                        page.confirmed?.let { out.writeUTF(it.purpose.key); out.writeUTF(it.text) }
                    }
                }
                out.flush()
                if (temp.length() > MAX) throw IOException("Book full")
                stream.fd.sync()
            }
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally { temp.delete() }
    }

    fun pages(): List<OpheliaPage> = synchronized(lock) { read().asReversed().distinctBy { it.id } }

    private fun current(rows: List<OpheliaPage>, page: OpheliaPage) {
        if (rows.lastOrNull { it.id == page.id }?.revision != page.revision)
            throw IOException("Page changed or removed")
    }

    fun history(page: OpheliaPage): List<OpheliaPage> = synchronized(lock) {
        val rows = read()
        current(rows, page)
        rows.asReversed().filter { it.id == page.id }
    }

    // An explicit bookmark keeps only this exchange's text. Another tap or a
    // late replay must not overwrite a correction or grant access to another app.
    fun keep(room: String, message: String, question: String, answer: String): OpheliaPage {
        require(question.isNotBlank() && answer.isNotBlank())
        return append(null, question, answer, id = pageId(room, message))
    }

    fun add(situation: String, observation: String) = append(null, situation, observation)
    fun addComparison(observation: String) = designNote(null, DesignUse.READING, observation)
    fun designNote(old: OpheliaPage?, use: DesignUse, text: String): OpheliaPage {
        require(old == null || old.isComparison)
        require(text.isNotBlank() && text.length <= 512)
        return append(old, use.title, text, true)
    }
    fun confirmDesign(page: OpheliaPage, use: DesignUse, text: String?) = synchronized(lock) {
        val rows = read()
        current(rows, page)
        val original = rows.last { it.id == page.id }
        require(!original.isComparison && original.situation == page.situation && original.observation == page.observation)
        val next = OpheliaPage(original.id, original.revision + 1, original.situation, original.observation,
            System.currentTimeMillis(), confirmed = text?.let { ConfirmedDesign(use, it) })
        save(rows + next)
        next
    }

    fun revise(page: OpheliaPage, situation: String, observation: String) = append(page, if (page.isComparison) page.situation else situation, observation, page.isComparison)

    private fun append(old: OpheliaPage?, situation: String, observation: String, comparison: Boolean = false, id: String? = null): OpheliaPage = synchronized(lock) {
        require(situation.length <= 8000 && observation.length <= 8000)
        require(situation.isNotBlank() || observation.isNotBlank())
        val rows = read()
        if (old != null) current(rows, old)
        if (id != null) rows.lastOrNull { it.id == id }?.let { return it }
        val page = OpheliaPage(old?.id ?: id ?: UUID.randomUUID().toString(), (old?.revision ?: 0L) + 1,
            situation, observation, System.currentTimeMillis(), comparison)
        save(rows + page)
        page
    }

    fun withdraw(page: OpheliaPage) = synchronized(lock) {
        val rows = read()
        current(rows, page)
        save(rows.filterNot { it.id == page.id })
    }

    internal fun consent(page: OpheliaPage, enabled: Boolean) = synchronized(lock) {
        val rows = read().toMutableList()
        current(rows, page)
        val index = rows.indexOfLast { it.id == page.id }
        val stored = rows[index]
        val text = stored.projection
        require(text != null && (!enabled || (stored.designUse != null && stored.designUse == page.designUse &&
            stored.situation == page.situation && stored.observation == page.observation &&
            text == page.projection && text.isNotBlank() && text.length <= 512)))
        if (enabled) for ((i, old) in rows.withIndex()) {
            if (old.shared) rows[i] = old.withAccess(false)
        }
        rows[index] = stored.withAccess(enabled)
        save(rows)
    }
}

// A grant applies to one saved revision. Editing, withdrawing or revoking it prevents future reads.
internal object OpheliaAccess {
    fun set(book: OpheliaBook, page: OpheliaPage, enabled: Boolean) = book.consent(page, enabled)
    fun isShared(book: OpheliaBook, page: OpheliaPage) = book.pages().any {
        it.id == page.id && it.revision == page.revision && it.designUse != null && it.shared
    }
    fun latest(book: OpheliaBook, recipient: String, project: String, purpose: String): String? {
        if (recipient != "matsumoto" || project != "/vivy") return null
        return book.pages().firstOrNull { it.designUse?.key == purpose && it.shared }?.projection?.takeIf { it.isNotBlank() && it.length <= 512 }
    }
}

/** Display runs only. Editing, grants and quotes always use the stored source. */
internal object NoteReading {
    data class Run(val text: String, val bold: Boolean = false, val code: Boolean = false)
    data class Line(val runs: List<Run>, val heading: Boolean = false, val bullet: Boolean = false)
    private val marker = Regex("""^(#{1,4}|[-*])\s+(?=\S)""")
    private val emphasis = Regex("""\*\*([^*]+)\*\*|`([^`]+)`""")

    fun lines(source: String): List<Line> {
        var fenced = false
        return source.lineSequence().map { raw ->
            if (raw.startsWith("```")) fenced = !fenced
            if (fenced || raw.startsWith("```")) return@map Line(listOf(Run(raw, code = true)))
            val prefix = marker.find(raw)?.value.orEmpty()
            val heading = prefix.startsWith('#')
            val text = raw.drop(prefix.length)
            val runs = buildList {
                var start = 0
                for (token in emphasis.findAll(text)) {
                    add(Run(text.substring(start, token.range.first)))
                    val strong = token.groups[1]?.value
                    add(Run(strong ?: token.groupValues[2], bold = strong != null, code = strong == null))
                    start = token.range.last + 1
                }
                add(Run(text.substring(start)))
            }
            Line(runs, heading, prefix.isNotEmpty() && !heading)
        }.toList()
    }

    fun preview(source: String): String = lines(source.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty())
        .first().runs.joinToString("") { it.text }
}
