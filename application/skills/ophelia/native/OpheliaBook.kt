package app.vivy.android

import java.io.*
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/** Author-entered context and words, never a derived trait. */
internal class OpheliaPage internal constructor(
    val id: String, val revision: Long, val situation: String,
    val observation: String, val updatedAt: Long
)

/** Private book file under the owner's noBackupFilesDir. All methods do blocking IO. */
internal class OpheliaBook private constructor(private val file: File) {
    companion object {
        fun inDirectory(root: File) = open(File(root.canonicalFile, "ophelia/book.bin"))
        private const val MAGIC = 0x4f504801
        private const val MAX = 16L * 1024 * 1024
        private const val LIMIT = 32000
        private val lock = Any()
        fun open(file: File): OpheliaBook = synchronized(lock) {
            val dir = requireNotNull(file.absoluteFile.parentFile)
            if (Files.isSymbolicLink(dir.toPath())) throw IOException("Unsafe book path")
            val path = File(dir.canonicalFile, file.name)
            if (path != path.canonicalFile || Files.isSymbolicLink(path.toPath()))
                throw IOException("Unsafe book path")
            OpheliaBook(path).also { it.read() }
        }
    }

    private fun read(): List<OpheliaPage> {
        if (Files.notExists(file.toPath())) return emptyList()
        if (!file.isFile || file.length() > MAX) throw IOException("Invalid book")
        return DataInputStream(file.inputStream().buffered()).use { input ->
            if (input.readInt() != MAGIC) throw IOException("Unknown book format")
            val count = input.readInt()
            if (count !in 0..LIMIT) throw IOException("Invalid book size")
            val versions = mutableMapOf<String, Long>()
            val rows = List(count) {
                val page = OpheliaPage(input.readUTF(), input.readLong(), input.readUTF(),
                    input.readUTF(), input.readLong())
                if (page.id.length != 36 || page.revision != (versions[page.id] ?: 0L) + 1 ||
                    page.situation.length > 8000 || page.observation.length > 8000 ||
                    (page.situation.isBlank() && page.observation.isBlank())) throw IOException("Invalid page")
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
                out.writeInt(MAGIC)
                out.writeInt(rows.size)
                for (page in rows) {
                    out.writeUTF(page.id)
                    out.writeLong(page.revision)
                    out.writeUTF(page.situation)
                    out.writeUTF(page.observation)
                    out.writeLong(page.updatedAt)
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

    fun add(situation: String, observation: String) = append(null, situation, observation)
    fun revise(page: OpheliaPage, situation: String, observation: String) = append(page, situation, observation)

    private fun append(old: OpheliaPage?, situation: String, observation: String): OpheliaPage = synchronized(lock) {
        require(situation.length <= 8000 && observation.length <= 8000)
        require(situation.isNotBlank() || observation.isNotBlank())
        val rows = read()
        if (old != null) current(rows, old)
        val page = OpheliaPage(old?.id ?: UUID.randomUUID().toString(), (old?.revision ?: 0L) + 1,
            situation, observation, System.currentTimeMillis())
        save(rows + page)
        page
    }

    fun withdraw(page: OpheliaPage) = synchronized(lock) {
        val rows = read()
        current(rows, page)
        save(rows.filterNot { it.id == page.id })
    }

    // Owner-side contract only. Never bind an identity or consent from an agent payload.
    // A future trusted broker must authenticate recipient & purpose before calling this.
    internal class Projection internal constructor(
        private val book: OpheliaBook, private val id: String, private val revision: Long,
        private val recipient: String, private val purpose: String, private val expiresAt: Long,
        private var summary: String?
    ) {
        fun revoke() = synchronized(lock) { summary = null }
        fun readFor(caller: String, use: String): String? = synchronized(lock) {
            if (caller != recipient || use != purpose || summary == null) return@synchronized null
            if (System.currentTimeMillis() >= expiresAt ||
                book.read().lastOrNull { it.id == id }?.revision != revision) summary = null
            summary
        }
    }

    fun approve(page: OpheliaPage, recipient: String, purpose: String, summary: String, expiresAt: Long): Projection =
        synchronized(lock) {
            require(recipient.isNotBlank() && purpose.isNotBlank() && summary.isNotBlank() && summary.length <= 512)
            require(expiresAt > System.currentTimeMillis())
            current(read(), page)
            Projection(this, page.id, page.revision, recipient, purpose, expiresAt, summary)
        }
}
