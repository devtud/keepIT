package org.hyperstarit.keepitapp.offline

import org.hyperstarit.keepitapp.data.CreateNoteDto
import org.hyperstarit.keepitapp.data.NoteDto
import org.hyperstarit.keepitapp.data.NoteFields
import org.hyperstarit.keepitapp.data.NoteStateDto
import org.hyperstarit.keepitapp.data.SyncDto
import org.hyperstarit.keepitapp.data.SyncedNoteDto
import org.hyperstarit.keepitapp.data.UpdateNoteDto
import org.hyperstarit.keepitapp.data.offline.PendingOp
import org.hyperstarit.keepitapp.data.offline.SyncWants
import org.hyperstarit.keepitapp.data.offline.SyncWishes
import org.hyperstarit.keepitapp.data.offline.TaggedNotes
import org.hyperstarit.keepitapp.data.offline.applyOp
import org.hyperstarit.keepitapp.data.offline.applySync
import org.hyperstarit.keepitapp.data.offline.coalesce
import org.hyperstarit.keepitapp.data.offline.tagsAfter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import kotlin.random.Random

/** Taking in only what changed ([applySync]): the phone must end up with what the server has, always. */
class SyncChangesTest {

    private fun note(id: String, title: String = id) = NoteDto(id = id, title = title)
    private fun sent(vararg notes: NoteDto) = notes.map { SyncedNoteDto("tag-${it.id}-${it.title}", it) }
    private fun rename(id: String, title: String) =
        PendingOp.Update(id, UpdateNoteDto(type = "Text", title = title, fields = listOf(NoteFields.TITLE)))

    @Test
    fun `a note the server sends replaces the one held, and the others stay as they are`() {
        val a = note("a")
        val held = TaggedNotes(listOf(a, note("b")), mapOf("a" to "1", "b" to "1"))

        val now = applySync(held, SyncDto(notes = sent(note("b", "new"))), compared = null, pending = emptyList())

        assertEquals(mapOf("a" to "a", "b" to "new"), now.notes.associate { it.id to it.title })
        assertSame(a, now.notes.first { it.id == "a" })
        assertEquals(mapOf("a" to "1", "b" to "tag-b-new"), now.tags)
    }

    @Test
    fun `an edit still queued stays on screen over what the server sends, and the note keeps no tag`() {
        val held = TaggedNotes(listOf(note("a", "mine")), emptyMap())

        val now = applySync(held, SyncDto(notes = sent(note("a", "theirs"))), compared = null, pending = listOf(rename("a", "mine")))

        assertEquals("mine", now.notes.single().title)
        assertEquals(emptyMap<String, String>(), now.tags)
    }

    @Test
    fun `a note made offline is neither lost nor doubled`() {
        val create = PendingOp.Create(tempId = "local-1", dto = CreateNoteDto(title = "offline"))
        val held = TaggedNotes(applyOp(listOf(note("a")), create), mapOf("a" to "1"))

        val now = applySync(held, SyncDto(), compared = setOf("a"), pending = listOf(create))

        assertEquals(listOf("a", "local-1"), now.notes.map { it.id }.sorted())
    }

    @Test
    fun `after comparing everything, a note changed here that the server no longer has is gone`() {
        // It was left out of what the phone said it has, so the server had no reason to name it.
        val held = TaggedNotes(listOf(note("a"), note("b", "changed here")), mapOf("a" to "1"))

        val now = applySync(held, SyncDto(), compared = setOf("a"), pending = emptyList())

        assertEquals(listOf("a"), now.notes.map { it.id })
    }

    @Test
    fun `an edit costs its own note the tag and no other`() {
        val before = listOf(note("a"), note("b"))

        assertEquals(mapOf("b" to "2"), tagsAfter(before, applyOp(before, rename("a", "x")), mapOf("a" to "1", "b" to "2")))
    }

    @Test
    fun `what a failed fetch was for is asked for again`() {
        val wishes = SyncWishes()
        assertEquals(SyncWants(everything = true), wishes.take())
        wishes.add(listOf("a"))
        val taken = wishes.take()
        wishes.add(listOf("b"))
        wishes.giveBack(taken)

        assertEquals(SyncWants(everything = false, noteIds = setOf("a", "b")), wishes.take())
    }

    /** A server that changes by itself too, names what changed, and is not always heard. */
    private class Server(private val random: Random) {
        var notes = (1..6).map { NoteDto(id = "n$it", title = "start") }
        private val revision = HashMap<String, Int>()
        private fun tag(id: String) = "$id@${revision[id] ?: 0}"

        fun apply(op: PendingOp) {
            notes = applyOp(notes, op)
            revision.merge(op.targetId, 1, Int::plus)
        }

        fun changeSomething(step: Int): String {
            val id = "n${random.nextInt(1, 12)}"
            val there = notes.any { it.id == id }
            notes = when {
                !there -> notes + NoteDto(id = id, title = "made $step")
                random.nextInt(4) == 0 -> notes.filter { it.id != id }
                else -> notes.map { if (it.id == id) it.copy(title = "theirs $step") else it }
            }
            revision.merge(id, 1, Int::plus)
            return id
        }

        fun answer(have: Map<String, String>?, only: List<String>?): SyncDto {
            val asked = if (only != null) notes.filter { it.id in only } else notes.filter { have!![it.id] != tag(it.id) }
            return SyncDto(
                notes = asked.map { SyncedNoteDto(tag(it.id), it) },
                gone = (only ?: have!!.keys).filter { id -> notes.none { it.id == id } },
            )
        }
    }

    @Test
    fun `whatever is missed, refused or edited meanwhile, phone and server end up the same`() {
        repeat(400) { run ->
            val random = Random(run)
            val server = Server(random)
            val wishes = SyncWishes()
            var held = TaggedNotes(emptyList(), emptyMap())
            var queue = emptyList<PendingOp>()
            var missed = false

            fun edit(step: Int) {
                val id = held.notes.randomOrNull(random)?.id ?: return
                val op = when (random.nextInt(4)) {
                    0 -> PendingOp.Delete(id)
                    1 -> PendingOp.SetState(id, NoteStateDto(isPinned = random.nextBoolean()))
                    else -> rename(id, "mine $step")
                }
                queue = coalesce(queue, op)
                val after = applyOp(held.notes, op)
                held = TaggedNotes(after, tagsAfter(held.notes, after, held.tags))
            }

            // As SyncEngine.pass: the queue first, then what changed.
            fun sync(step: Int, calm: Boolean) {
                for (op in queue) {
                    if (!calm && random.nextInt(5) == 0) wishes.addEverything() // refused, and dropped
                    else if (server.notes.any { it.id == op.targetId }) server.apply(op)
                    else wishes.addEverything()
                }
                queue = emptyList()
                val wants = wishes.take()
                if (!calm && random.nextInt(5) == 0) return wishes.giveBack(wants)
                val have = held.tags
                val answer = if (wants.everything) server.answer(have, null)
                else server.answer(null, (wants.noteIds + held.notes.map { it.id }.filter { it !in have }).toList())
                if (!calm && random.nextInt(3) == 0) edit(step)
                held = applySync(held, answer, have.keys.takeIf { wants.everything }, queue)
            }

            repeat(40) { step ->
                when (random.nextInt(4)) {
                    0 -> edit(step)
                    1 -> sync(step, calm = false)
                    else -> server.changeSomething(step).let { id ->
                        if (random.nextInt(4) == 0) missed = true else wishes.add(listOf(id))
                    }
                }
                // The live connection comes back, which is when anything may have been missed.
                if (missed && random.nextInt(4) == 0) {
                    missed = false
                    wishes.addEverything()
                }
            }
            if (missed) wishes.addEverything()
            sync(40, calm = true)
            sync(41, calm = true)

            assertEquals("run $run", server.notes.sortedBy { it.id }, held.notes.sortedBy { it.id })
        }
    }
}
