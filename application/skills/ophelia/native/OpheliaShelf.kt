package app.vivy.android

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.security.MessageDigest
import java.security.DigestInputStream
import java.security.DigestOutputStream

internal data class OpheliaEvidence(val sourceUid: String, val job: String, val quote: String, val chapter: Int = -1)
internal fun chapters(text: String) = text.split(Regex("(?m)(?=^## .)")).map { it.trim() }.filter { it.isNotEmpty() }

// Character coordinates survive reflow. A shortened chapter resumes on its final leaf.
internal data class ReadingAnchor(val chapter: Int, val offset: Int) {
    fun includesStart(section: Int, start: Int) = section < chapter || section == chapter && start <= offset
}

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
        // Source IDs are UUIDs. A tagged companion in the existing claim set
        // allows one reconsideration while older readers still see the claim.
        private const val QUIET = "quiet/"
        private const val MAGIC = 0x4f505601
        private const val MAX = 8L * 1024 * 1024
        private val lock = Any()
        private val active = mutableSetOf<String>()
    }

    data class Plan(val generation: Long, val passages: List<OpheliaEvidence>, val titles: List<String>, val openings: Map<String, String>,
                    val fresh: Set<String>)
    private data class Library(val generation: Long, val books: List<OpheliaVolume>, val dismissed: Set<String>,
                               val automatic: Boolean = false, val attempted: Set<String> = emptySet(),
                               val shareHeadings: Boolean = false)

    fun acquire() = synchronized(lock) { active.add(scope) }
    fun release() { synchronized(lock) { active.remove(scope) } }

    // Keep the volume file byte-compatible with previous builds. A small, alternating
    // index contains no prose. A crash or older writer can leave it absent or stale.
    private fun index(generation: Long) = File(file.parentFile, file.name + ".index" + (generation and 1L))

    private fun indexed(state: Library, digest: MessageDigest): Library {
        val path = index(state.generation)
        if (!path.isFile || Files.isSymbolicLink(path.toPath()) || path.length() !in 33L..MAX) return state
        return try {
            path.inputStream().buffered().use { raw ->
                val stream = DigestInputStream(raw, digest)
                val input = DataInputStream(stream)
                val enabled = input.readBoolean()
                val books = state.books.map { book ->
                    val count = chapters(book.text).size
                    book.copy(sources = book.sources.map { source ->
                        val section = input.readInt()
                        check(section in -1 until count)
                        source.copy(chapter = section)
                    })
                }
                stream.on(false)
                val expected = ByteArray(32).also { input.readFully(it) }
                check(input.read() == -1 && digest.digest().contentEquals(expected))
                state.copy(books = books, shareHeadings = enabled)
            }
        } catch (_: Exception) { state }
    }

    private fun load(): Library {
        check(!Files.isSymbolicLink(file.toPath()))
        if (Files.notExists(file.toPath())) return Library(0, emptyList(), emptySet())
        check(file.isFile && file.length() in 1..MAX)
        val digest = MessageDigest.getInstance("SHA-256")
        return DataInputStream(DigestInputStream(file.inputStream().buffered(), digest)).use { input ->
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
                val sections = chapters(text).size
                val sources = List(count(1000)) {
                    val source = OpheliaEvidence(input.readUTF(),input.readUTF(),input.readUTF())
                    // The old file stored no chapter boundaries for its variable-length quote lists.
                    val index = if (sections == 1 && !corrected) 0 else -1
                    check(index in -1 until sections)
                    source.copy(chapter = index)
                }
                check(sources.size >= 2 && title.length in 1..100 && text.length in 1..12000 && revision > 0)
                OpheliaVolume(id,title,text,revision,time,sources,corrected)
            }
            check(input.read() == -1)
            indexed(Library(generation, books, dismissed, automatic, attempted), digest)
        }
    }

    private fun save(state: Library) {
        check(state.books.size <= 1000 && state.dismissed.size <= 50000)
        val temp = File.createTempFile("shelf-", ".tmp", file.parentFile)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            temp.outputStream().use { stream ->
                val out = DataOutputStream(DigestOutputStream(stream, digest).buffered())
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
            val meta = File.createTempFile("index-", ".tmp", file.parentFile)
            try {
                meta.outputStream().use { target ->
                    val stream = DigestOutputStream(target.buffered(), digest)
                    val out = DataOutputStream(stream)
                    out.writeBoolean(state.shareHeadings)
                    for (book in state.books) for (source in book.sources) out.writeInt(source.chapter)
                    stream.on(false)
                    out.write(digest.digest())
                    out.flush()
                    target.fd.sync()
                }
                Files.move(meta.toPath(), index(state.generation + 1).toPath(),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } finally { meta.delete() }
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
            previous.flatMap { it.attempted }.filterNot { it.startsWith(QUIET) }.toSet(), previous.all { it.shareHeadings }))
    }

    fun books() = synchronized(lock) { load().books }

    fun automatic() = synchronized(lock) { load().automatic }
    fun automatic(enabled: Boolean, known: List<String>) = synchronized(lock) {
        val state = load()
        if (enabled != state.automatic) save(state.copy(automatic = enabled, shareHeadings = enabled,
            attempted = if (enabled) known.toSet() else emptySet()))
    }
    fun valid(plan: Plan) = synchronized(lock) { load().generation == plan.generation }

    fun plan(rows: List<OpheliaEvidence>, automatic: Boolean = false): Plan? = synchronized(lock) {
        val state = load()
        if (automatic && !state.automatic) return null
        val used = state.dismissed + state.books.flatMap { it.sources }.map { it.sourceUid }
        // Preserve qualifiers at the end of a message within the original total budget.
        var remaining = 6 * 700
        val passages = rows.take(6).filter {
            it.sourceUid !in used && it.quote.isNotBlank() && it.quote.length <= 1600 &&
                (!automatic || it.sourceUid !in state.attempted || QUIET + it.sourceUid in state.attempted)
        }.distinctBy { it.sourceUid }.distinctBy { it.job }.distinctBy { it.quote.trim() }
            .takeWhile { remaining -= it.quote.length; remaining >= 0 }
        if (passages.size < 2) return null
        val fresh = passages.map { it.sourceUid }.filterNot { it in state.attempted }.toSet()
        if (automatic && fresh.isEmpty()) return null
        // Migrated chats can own different books with the same title. Count all matches,
        // even corrected books, before offering any title as an unambiguous destination.
        val counts = state.books.groupingBy { it.title }.eachCountTo(sortedMapOf(String.CASE_INSENSITIVE_ORDER))
        val candidates = state.books.filter { counts[it.title] == 1 && !it.corrected && it.text.length <= 9000 }
            .take(8)
        // Older automatic grants covered book titles only. Never expand them on upgrade.
        val openings = if (automatic && !state.shareHeadings) emptyMap() else candidates.filter { it.text.startsWith("## ") }.associate {
            it.title to it.text.substringBefore('\n').removePrefix("## ").take(100).trimEnd { c -> c.isHighSurrogate() }
        }
        // Claim before dispatch. A missing response never authorizes a duplicate automatic request.
        val claimed = state.attempted.filterNot { it.startsWith(QUIET) }.toSet() + fresh
        save(state.copy(attempted = claimed))
        Plan(state.generation + 1, passages, candidates.map { it.title }, openings,
            if (automatic) fresh else emptySet())
    }

    fun quiet(plan: Plan) = synchronized(lock) {
        val state = load()
        check(state.generation == plan.generation && state.automatic)
        val tags = plan.fresh.map { QUIET + it }
        if (tags.isNotEmpty() && state.attempted.size + tags.size <= 50000)
            save(state.copy(attempted = state.attempted + tags))
    }

    fun append(plan: Plan, title: String, heading: String, body: String, quotes: List<Pair<Int,String>>, topic: String = "", priorTopic: String = topic) = synchronized(lock) {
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
        val spaces = Regex("[\\s\\p{Z}]+")
        fun normalize(value: String) = value.trim().replace(spaces, " ").lowercase()
        val extracts = sources.map { normalize(it.quote) }
        require(extracts.distinct().size == sources.size)
        // Reject verbatim transcript assembly in any order, including unspaced text.
        val fragments = (extracts + plan.passages.map { normalize(it.quote) })
            .map { it.replace(" ", "") }.filter { it.isNotEmpty() }.distinct()
        val prose = normalize(body).replace(" ", "")
        val copied = BooleanArray(prose.length + 1)
        copied[0] = true
        for (offset in prose.indices) if (copied[offset]) {
            for (part in fragments) if (prose.startsWith(part, offset)) copied[offset + part.length] = true
        }
        require(!copied.last())
        val matches = state.books.filter { it.title.equals(title, true) }
        check(matches.size <= 1) { "Ambiguous book title" }
        val old = matches.singleOrNull()
        check(old == null || (!old.corrected && title in plan.titles))
        val index = old?.let { chapters(it.text).size } ?: 0
        if (old != null) {
            // A title match alone must not attach unrelated material. Check the model's
            // proposed link against both the original topic and a newly cited passage.
            // The same subject can be expressed in two languages or without lexical overlap.
            fun anchor(value: String): String = value.trim().also { phrase ->
                require(phrase.length in 1..100 && phrase.any { it.isLetterOrDigit() })
            }
            val link = anchor(topic)
            val prior = anchor(priorTopic)
            require(sources.any { it.quote.contains(link, ignoreCase = true) })
            require(old.title.contains(prior, true) || plan.openings[old.title]?.contains(prior, true) == true)
        }
        val chapter = "## $heading\n\n$body"
        val book = OpheliaVolume(old?.id ?: UUID.randomUUID().toString(), title,
            old?.let { it.text + "\n\n" + chapter } ?: chapter, (old?.revision ?: 0L) + 1,
            System.currentTimeMillis(), old?.sources.orEmpty() + sources.map { it.copy(chapter = index) }, false)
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
            val original = chapters(old.text)
            val revised = chapters(correction)
            // A changed heading and a changed body may point to different chapters.
            // Keep conflicting evidence at book level rather than guessing.
            val positions = mutableMapOf<Int, Int>()
            fun matches(key: (String) -> String): Map<Int,Int> {
                val from = original.indices.filterNot { it in positions }.groupBy { key(original[it]) }
                val used = positions.values.toSet()
                val to = revised.indices.filterNot { it in used }.groupBy { key(revised[it]) }
                return from.mapNotNull { (value, indices) ->
                    val index = indices.singleOrNull() ?: return@mapNotNull null
                    val dest = to[value]?.singleOrNull() ?: return@mapNotNull null
                    if (value.isBlank()) null else index to dest
                }.toMap()
            }
            positions.putAll(matches { it })
            val byTitle = matches { it.substringBefore('\n').takeIf { title -> title.startsWith("## ") }.orEmpty() }
            val byText = matches { it.substringAfter('\n', "").trim() }
            val links = (byTitle.toList() + byText.toList()).distinct()
            val origins = links.groupingBy { it.first }.eachCount()
            val targets = links.groupingBy { it.second }.eachCount()
            for ((from, to) in links) if (origins[from] == 1 && targets[to] == 1) positions[from] = to
            val retained = old.sources.map { it.copy(chapter = positions[it.chapter] ?: -1) }
            val edited = old.copy(text = correction, sources = retained, revision = old.revision + 1,
                updatedAt = System.currentTimeMillis(), corrected = true)
            save(state.copy(books = listOf(edited) + remaining))
        }
    }
}
