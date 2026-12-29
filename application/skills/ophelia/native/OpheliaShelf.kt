package app.vivy.android

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

internal data class OpheliaEvidence(val sourceUid: String, val job: String, val quote: String)
internal data class OpheliaVolume(
    val id: String, val title: String, val text: String, val revision: Long, val updatedAt: Long,
    val sources: List<OpheliaEvidence>, val corrected: Boolean
)

/** Private authored volumes. The old notebook and its one-page sharing grant remain separate. */
internal class OpheliaShelf(root: File, room: String, project: String) {
    private val scope = UUID.nameUUIDFromBytes("shelf/$room/$project".toByteArray()).toString()
    private val file = File(root.canonicalFile, "ophelia-$scope.volumes")
    init { require(UUID.fromString(room).toString() == room && project.isNotBlank()) }

    companion object {
        private const val MAGIC = 0x4f505601
        private const val MAX = 8L * 1024 * 1024
        private val lock = Any()
        private val active = mutableSetOf<String>()
    }

    data class Plan(val generation: Long, val passages: List<OpheliaEvidence>, val titles: List<String>)
    private data class Library(val generation: Long, val books: List<OpheliaVolume>, val dismissed: Set<String>,
                               val automatic: Boolean = false, val attempted: Set<String> = emptySet())

    fun acquire() = synchronized(lock) { active.add(scope) }
    fun release() { synchronized(lock) { active.remove(scope) } }

    private fun load(): Library {
        check(!Files.isSymbolicLink(file.toPath()))
        if (Files.notExists(file.toPath())) return Library(0, emptyList(), emptySet())
        check(file.isFile && file.length() in 1..MAX)
        return DataInputStream(file.inputStream().buffered()).use { input ->
            check(input.readInt() == MAGIC && input.readUTF() == scope)
            fun count(max: Int) = input.readInt().also { check(it in 0..max) }
            val generation = input.readLong()
            val automatic = input.readBoolean()
            val attempted = List(count(50000)) { input.readUTF() }.toSet()
            val dismissed = List(count(50000)) { input.readUTF() }.toSet()
            val books = List(count(1000)) {
                val id = input.readUTF()
                val title = input.readUTF()
                val text = input.readUTF()
                val revision = input.readLong()
                val time = input.readLong()
                val corrected = input.readBoolean()
                val sources = List(count(1000)) { OpheliaEvidence(input.readUTF(),input.readUTF(),input.readUTF()) }
                check(sources.size >= 2 && title.length in 1..100 && text.length in 1..12000 && revision > 0)
                OpheliaVolume(id,title,text,revision,time,sources,corrected)
            }
            check(input.read() == -1)
            Library(generation, books, dismissed, automatic, attempted)
        }
    }

    private fun save(state: Library) {
        check(state.books.size <= 1000 && state.dismissed.size <= 50000)
        val temp = File.createTempFile("shelf-", ".tmp", file.parentFile)
        try {
            temp.outputStream().use { stream ->
                val out = DataOutputStream(stream.buffered())
                out.writeInt(MAGIC)
                out.writeUTF(scope)
                out.writeLong(state.generation + 1)
                out.writeBoolean(state.automatic)
                check(state.attempted.size <= 50000)
                out.writeInt(state.attempted.size)
                state.attempted.forEach(out::writeUTF)
                out.writeInt(state.dismissed.size)
                state.dismissed.forEach(out::writeUTF)
                out.writeInt(state.books.size)
                for (book in state.books) {
                    out.writeUTF(book.id)
                    out.writeUTF(book.title)
                    out.writeUTF(book.text)
                    out.writeLong(book.revision)
                    out.writeLong(book.updatedAt)
                    out.writeBoolean(book.corrected)
                    check(book.sources.size in 2..1000)
                    out.writeInt(book.sources.size)
                    for (source in book.sources) {
                        out.writeUTF(source.sourceUid)
                        out.writeUTF(source.job)
                        out.writeUTF(source.quote)
                    }
                }
                out.flush()
                check(temp.length() <= MAX)
                stream.fd.sync()
            }
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally { temp.delete() }
    }

    // The preview keyed a host shelf by the visible Vivy conversation.
    // Rebind only proven host conversations in this same room, retaining the originals.
    fun importHostShelves(root: File, room: String, threads: () -> List<String>) = synchronized(lock) {
        if (file.exists() || root.list()?.none { it.endsWith(".volumes") } != false) return@synchronized
        val previous = threads().distinct().map { OpheliaShelf(root, room, "chat/$it") }
            .filter { it.file.exists() }.map { it.load() }
        if (previous.isEmpty()) return@synchronized
        val books = previous.flatMap { it.books }.sortedByDescending { it.updatedAt }
        check(books.distinctBy { it.id }.size == books.size)
        save(Library(previous.maxOf { it.generation } + 1, books,
            previous.flatMap { it.dismissed }.toSet(), previous.all { it.automatic },
            previous.flatMap { it.attempted }.toSet()))
    }

    fun books() = synchronized(lock) { load().books }

    fun automatic() = synchronized(lock) { load().automatic }
    fun automatic(enabled: Boolean, known: List<String>) = synchronized(lock) {
        val state = load()
        if (enabled != state.automatic) save(state.copy(automatic = enabled,
            attempted = if (enabled) known.toSet() else emptySet()))
    }
    fun valid(plan: Plan) = synchronized(lock) { load().generation == plan.generation }

    fun plan(rows: List<OpheliaEvidence>, automatic: Boolean = false): Plan? = synchronized(lock) {
        val state = load()
        if (automatic && !state.automatic) return null
        val used = state.dismissed + state.books.flatMap { it.sources }.map { it.sourceUid }
        val passages = rows.take(6).filter {
            it.sourceUid !in used && it.quote.isNotBlank() && (!automatic || it.sourceUid !in state.attempted)
        }
            .distinctBy { it.sourceUid }.distinctBy { it.job }.distinctBy { it.quote.trim() }
        if (passages.size < 2) return null
        // Migrated chats can own different books with the same title. Count all matches,
        // even corrected books, before offering any title as an unambiguous destination.
        val counts = state.books.groupingBy { it.title }.eachCountTo(sortedMapOf(String.CASE_INSENSITIVE_ORDER))
        val titles = state.books.filter { counts[it.title] == 1 && !it.corrected && it.text.length <= 9000 }
            .take(8).map { it.title }
        // Claim before dispatch. A missing response never authorizes a duplicate automatic request.
        save(state.copy(attempted = state.attempted + passages.map { it.sourceUid }))
        Plan(state.generation + 1,passages,titles)
    }

    fun append(plan: Plan, title: String, heading: String, body: String, quotes: List<Pair<Int,String>>) = synchronized(lock) {
        val state = load()
        check(state.generation == plan.generation)
        require(listOf(title,heading).all { it.isNotBlank() && it.length <= 100 && it.none(Char::isISOControl) })
        require(body.isNotBlank() && body.length <= 2600 && body.lineSequence().none { it.startsWith("## ") })
        require(quotes.size in 2..plan.passages.size && quotes.distinctBy { it.first }.size == quotes.size)
        val sources = quotes.map { (index, text) ->
            val passage = plan.passages[index]
            require(text.isNotBlank() && text.length in 2..280 && text in passage.quote)
            passage.copy(quote = text)
        }
        val matches = state.books.filter { it.title.equals(title, true) }
        check(matches.size <= 1) { "Ambiguous book title" }
        val old = matches.singleOrNull()
        check(old == null || (!old.corrected && title in plan.titles))
        val chapter = "## $heading\n\n$body"
        val book = OpheliaVolume(old?.id ?: UUID.randomUUID().toString(), title,
            old?.let { it.text + "\n\n" + chapter } ?: chapter, (old?.revision ?: 0L) + 1,
            System.currentTimeMillis(), old?.sources.orEmpty() + sources, false)
        save(state.copy(books = listOf(book) + state.books.filterNot { it.id == old?.id }))
    }

    fun change(volume: OpheliaVolume, correction: String?) = synchronized(lock) {
        val state = load()
        val old = state.books.single { it.id == volume.id }
        check(old == volume)
        val remaining = state.books - old
        if (correction == null) {
            // No rejected text is retained. Suppress the same evidence on future requests.
            save(state.copy(books = remaining, dismissed = state.dismissed + old.sources.map { it.sourceUid }))
        } else {
            require(correction.isNotBlank() && correction.length <= 12000)
            val edited = old.copy(text = correction, revision = old.revision + 1,
                updatedAt = System.currentTimeMillis(), corrected = true)
            save(state.copy(books = listOf(edited) + remaining))
        }
    }
}
