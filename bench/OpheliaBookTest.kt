package app.vivy.android

import java.io.IOException
import java.nio.file.Files

fun main() {
    val dir = Files.createTempDirectory("ophelia-test").toFile()
    try {
        val path = dir.resolve("private/book.bin")
        val book = OpheliaBook.open(path)
        check(book.pages().isEmpty())
        val first = book.add("《虚构作品》· 第三章", "")
        val second = book.add("另一个来源", "私密描述")
        val other = OpheliaBook.open(path)
        check(other.pages().map { it.id } == listOf(second.id, first.id))
        val updated = other.revise(first, first.situation, "  我喜欢间奏。\n")
        check(book.history(updated).map { it.observation } == listOf("  我喜欢间奏。\n", ""))
        check(runCatching { book.revise(first, "old", "") }.exceptionOrNull() is IOException)
        check(runCatching { book.withdraw(first) }.exceptionOrNull() is IOException)
        check(runCatching { book.add("", " ") }.isFailure)
        check(runCatching { book.add("X".repeat(8001), "") }.isFailure)
        check(runCatching { OpheliaAccess.set(book, updated, true) }.isFailure)
        val comparison = book.addComparison("Make the drawing the focus")
        fun read(project: String="/vivy", purpose: String="reading_layout", recipient: String="matsumoto") =
            OpheliaAccess.latest(OpheliaBook.open(path),recipient,project,purpose)
        check(read() == null)
        OpheliaAccess.set(book,comparison,true)
        check(read() == comparison.observation && read("/local/other") == null)
        check(read(purpose="code") == null && read(recipient="other") == null)
        val correction = other.revise(comparison, "ignored", "Put the caption first")
        check(read() == null && correction.situation == comparison.situation)
        check(runCatching { OpheliaAccess.set(book,comparison,true) }.isFailure)
        OpheliaAccess.set(book,correction,true)
        check(read() == correction.observation)
        OpheliaAccess.set(book,correction,false)
        check(read() == null)
        val newer = book.addComparison("Keep the title first")
        OpheliaAccess.set(book,newer,true)
        OpheliaAccess.set(book,correction,true)
        check(read() == correction.observation && !OpheliaAccess.isShared(book,newer))
        book.withdraw(correction)
        check(read() == null)
        book.withdraw(newer)
        val recent = other.revise(updated, updated.situation, "Another observation")
        other.withdraw(recent)
        check(OpheliaBook.open(path).pages().single().id == second.id)
        check(runCatching { book.history(recent) }.isFailure)
        check(path.readText().contains("虚构作品").not())
        path.writeBytes(byteArrayOf(0))
        check(runCatching { book.add("no", "") }.exceptionOrNull() is IOException)
        check(path.length() == 1L)
        println("PASS Ophelia: restart, versions, stale edits, isolated projections, purpose checks, revocation, deletion, malformed file")
    } finally { dir.deleteRecursively() }
}
