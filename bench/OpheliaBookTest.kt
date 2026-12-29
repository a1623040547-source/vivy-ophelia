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
        fun grant(page: OpheliaPage) = book.approve(page, "reader", "suggest", "仅分享这一句", System.currentTimeMillis()+60000)
        val projection = grant(updated)
        check(projection.readFor("other", "suggest") == null)
        check(projection.readFor("reader", "other") == null)
        check(projection.readFor("reader", "suggest") == "仅分享这一句")
        check(runCatching { book.approve(updated, "reader", "suggest", "x", 1L) }.isFailure)
        projection.revoke()
        check(projection.readFor("reader", "suggest") == null)
        val prior = grant(updated)
        val recent = other.revise(updated, updated.situation, "我更喜欢前奏")
        check(prior.readFor("reader", "suggest") == null)
        check(runCatching { grant(updated) }.isFailure)
        val latest = grant(recent)
        other.withdraw(recent)
        check(latest.readFor("reader", "suggest") == null)
        check(OpheliaBook.open(path).pages().single().id == second.id)
        check(runCatching { book.history(recent) }.isFailure)
        check(path.readText().contains("虚构作品").not())
        path.writeBytes(byteArrayOf(0))
        check(runCatching { book.add("no", "") }.exceptionOrNull() is IOException)
        check(path.length() == 1L)
        println("PASS Ophelia: restart, versions, stale edits, isolated projections, expiry validation, revocation, deletion, malformed file")
    } finally { dir.deleteRecursively() }
}
