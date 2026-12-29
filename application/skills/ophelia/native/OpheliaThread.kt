package app.vivy.android

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/** Core owns the actual conversation. Keep only references and a pending admission. */
internal data class OpheliaThread(val room: String, val ids: List<String>, val pending: String = "") {
    fun begin(root: File, text: String): OpheliaThread {
        require(pending.isEmpty() && text.isNotBlank() && text.length <= 1600)
        return replace(root, copy(ids = ids + UUID.randomUUID().toString(), pending = text))
    }

    fun accept(root: File, uid: String, goal: String): OpheliaThread {
        require(ids.last() == uid && goal == pending && pending.isNotBlank())
        return replace(root, copy(pending = ""))
    }

    fun unsend(root: File, uid: String): OpheliaThread {
        require(ids.last() == uid && pending.isNotBlank())
        return replace(root, copy(ids = ids.dropLast(1), pending = ""))
    }

    private fun replace(root: File, next: OpheliaThread) = synchronized(lock) {
        check(open(root) == this)
        save(root, next)
    }

    companion object {
        private val lock = Any()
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
                check(pending.length <= 1600 && (pending.isEmpty() || count > 0) && input.read() == -1)
                OpheliaThread(room, refs, pending)
            }
        }
    }
}
