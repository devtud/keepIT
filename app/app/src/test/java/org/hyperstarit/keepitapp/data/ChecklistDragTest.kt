package org.hyperstarit.keepitapp.data

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Dragging a checklist row: where it lands, at which level, and what the list is afterwards. */
class ChecklistDragTest {

    /** One row per word: `A`, `-b` a sub-item, a trailing `*` ticked. */
    private fun list(spec: String) = spec.split(" ").mapIndexed { order, word ->
        ChecklistItemDto(
            id = word.trim('-', '*'),
            text = word.trim('-', '*'),
            isChecked = word.endsWith("*"),
            indent = if (word.startsWith("-")) 1 else 0,
            order = order,
        )
    }

    private fun List<ChecklistItemDto>.spec() =
        joinToString(" ") { (if (it.indent == 1) "-" else "") + it.text + (if (it.isChecked) "*" else "") }

    private fun List<ChecklistItemDto>.placedAs(placed: List<PlacedRow>) =
        placed.map { this[it.from].copy(indent = it.indent) }

    /** Drags [row] to [slot] (where it is when null) with a push sideways, and lets go. */
    private fun drag(spec: String, row: String, slot: Int? = null, push: Int = 0, canNest: Boolean = true): String {
        val rows = list(spec)
        val index = rows.indexOfFirst { it.text == row }
        val at = slot ?: rows.draggedAmong(index).count { it < index }
        return rows.placedAs(rows.withRowDropped(index, rows.dropAt(index, at, push, canNest))).spec()
    }

    @Test
    fun `a push to the right nests the row under the one above`() {
        assertEquals("A -B C", drag("A B C", "B", push = 1))
        assertEquals("A -b -C", drag("A -b C", "C", push = 1))
    }

    @Test
    fun `one level only, and never the first row`() {
        assertEquals("A -b C", drag("A -b C", "b", push = 1))
        assertEquals("A B C", drag("A B C", "A", push = 1))
    }

    @Test
    fun `a parent keeps its sub-items, so it is never nested itself`() {
        assertEquals("A B -c -d E", drag("A B -c -d E", "B", push = 1))
        // Nor by drifting to the side on the way up or down.
        assertEquals("A E B -c -d", drag("A B -c -d E", "B", slot = 2, push = 1))
        // A ticked sub-item that isn't on show counts as well.
        assertEquals("A B -c*", drag("A B -c*", "B", push = 1))
    }

    /** Drags [row] by so many rows' heights and lets go, as the editor does it: rows of 40 each. */
    private fun dragBy(spec: String, row: String, rowsDown: Float, push: Int = 0): String {
        val rows = list(spec)
        val index = rows.indexOfFirst { it.text == row }
        val among = rows.draggedAmong(index)
        val units = rows.givingWay(index, among)
        val middles = units.map { unit ->
            val places = among.filterIndexed { i, _ -> units[i] == unit }
            (places.first() * 40f + (places.last() + 1) * 40f) / 2
        }
        val top = index * 40f + rowsDown * 40f
        val slot = dragSlot(among.count { it < index }, top, top + rows.draggedWith(index).size * 40f, middles)
        return rows.placedAs(rows.withRowDropped(index, rows.dropAt(index, slot, push, canNest = true))).spec()
    }

    @Test
    fun `a parent goes past whole groups, and into none`() {
        val list = "A -a B -b C -c D"
        // Down over C: between it and its sub-item there is no stop.
        assertEquals("A -a B -b C -c D", dragBy(list, "B", 0.9f))
        assertEquals("A -a C -c B -b D", dragBy(list, "B", 1.1f))
        assertEquals("A -a C -c D B -b", dragBy(list, "B", 2.6f))
        // And up over A.
        assertEquals("A -a B -b C -c D", dragBy(list, "B", -0.9f))
        assertEquals("B -b A -a C -c D", dragBy(list, "B", -1.1f))
        // However far, and however crooked: every sub-item keeps its parent.
        for (row in listOf("A", "B", "C")) for (push in -1..1) for (tenths in -80..80) {
            val after = dragBy(list, row, tenths / 10f, push)
            for (pair in listOf("A -a", "B -b", "C -c")) assertTrue("$row by $tenths/10, $push: $after", pair in after)
        }
    }

    /** Whether each row that isn't ticked has for sub-items just the ones that show under it. */
    private fun List<ChecklistItemDto>.showsWhatItIs(): Boolean {
        val shown = indices.filter { !this[it].isChecked }
        return (shown.isEmpty() || this[shown.first()].indent == 0) && shown.withIndex().all { (at, row) ->
            this[row].indent == 1 ||
                shown.drop(at + 1).takeWhile { this[it].indent == 1 } == childIndicesOf(row).filter { !this[it].isChecked }
        }
    }

    @Test
    fun `a sub-item never shows under a row it does not belong to`() {
        // c is X's, and X is ticked and so not on show: it looked like P's, and P left it behind.
        val list = list("P X* -c")
        assertFalse(list.showsWhatItIs())
        assertEquals("P X -c", list.withParentsInStep().spec())

        val random = Random(2)
        var mended = 0
        repeat(20_000) {
            val any = List(random.nextInt(1, 10)) { at ->
                ChecklistItemDto("i$at", "r$at", random.nextInt(3) == 0, indent = random.nextInt(2), order = at)
            }.normalizedIndents()
            val rows = any.withParentsInStep()
            if (rows != any) mended++
            assertTrue(rows.spec(), rows.showsWhatItIs())

            // And it stays so, whichever row is dragged where.
            val index = random.nextInt(rows.size)
            val slot = random.nextInt(rows.draggedAmong(index).size + 1)
            val drop = rows.dropAt(index, slot, random.nextInt(-1, 2), canNest = true)
            val next = rows.placedAs(rows.withRowDropped(index, drop))
            assertTrue("${rows.spec()} | r$index to $drop | ${next.spec()}", next.showsWhatItIs())
        }
        assertTrue("$mended lists were mended", mended > 1000)
    }

    @Test
    fun `a ticked row taken out of a group that is not done goes below it`() {
        assertEquals("P -b* -c X*", drag("P -b* -X* -c", "X", push = -1))
    }

    @Test
    fun `a row without sub-items still goes anywhere`() {
        assertEquals("A -a B -D -b", dragBy("A -a B -b D", "D", -0.6f))
        assertEquals("A -a D B -b", dragBy("A -a B -b D", "D", -1.6f))
    }

    @Test
    fun `a push to the left takes a sub-item out, and does nothing to other rows`() {
        assertEquals("A B C", drag("A -B C", "B", push = -1))
        assertEquals("A B C", drag("A B C", "B", push = -1))
        // In the middle of a group the rest of it follows, as the rows then stand.
        assertEquals("A -b C -d", drag("A -b -C -d", "C", push = -1))
    }

    @Test
    fun `nothing new is nested when the server would not keep it`() {
        assertEquals("A B C", drag("A B C", "B", push = 1, canNest = false))
        assertEquals("A C -b", drag("A -b C", "b", slot = 2, canNest = false))
    }

    @Test
    fun `a row moves to where it is let go, and its group with it`() {
        assertEquals("B C A", drag("A B C", "A", slot = 2))
        assertEquals("C A B", drag("A B C", "C", slot = 0))
        assertEquals("D A -b -c", drag("A -b -c D", "A", slot = 1))
        assertEquals("A B C", drag("A B C", "B"))
    }

    @Test
    fun `a row let go among sub-items joins them, and one let go below them stays out`() {
        assertEquals("A -C -b", drag("A -b C", "C", slot = 1))
        assertEquals("A -b D C", drag("A -b C D", "D", slot = 2))
    }

    @Test
    fun `a sub-item moved elsewhere stays one, except in first place`() {
        assertEquals("A C -b", drag("A -b C", "b", slot = 2))
        assertEquals("b A C", drag("A -b C", "b", slot = 0))
    }

    @Test
    fun `ticked rows in between keep their parent`() {
        // P's ticked sub-item is not on show, but X must not come between the two.
        assertEquals("P -c* X Q", drag("P -c* Q X", "X", slot = 1))
        // Nested under the row above it, not under the ticked one that stands between them.
        assertEquals("W -X Y*", drag("W Y* X", "X", push = 1))
    }

    @Test
    fun `ticked rows are dragged among themselves`() {
        assertEquals("P -b* -a* X*", drag("P -a* -b* X*", "a", slot = 1))
        // Up past a ticked sub-item is under its greyed heading, so into that group.
        assertEquals("P -X* -a* Q", drag("P -a* Q X*", "X", slot = 0))
    }

    @Test
    fun `a row gives way when the dragged one is past its middle`() {
        // Rows of 40 with the dragged one second, so the others' middles are at 20, 100 and 140.
        val middles = listOf(20f, 100f, 140f)
        fun slotAfter(moved: Float) = dragSlot(1, 40f + moved, 80f + moved, middles)

        assertEquals(1, slotAfter(0f))
        assertEquals(1, slotAfter(19f))
        assertEquals(2, slotAfter(21f))
        assertEquals(3, slotAfter(500f))
        assertEquals(1, slotAfter(-19f))
        assertEquals(0, slotAfter(-21f))
        assertEquals(0, slotAfter(-500f))
    }

    @Test
    fun `the list scrolls when a row is held near an edge, faster the nearer`() {
        fun speed(at: Float) = edgeScroll(at, top = 100f, bottom = 900f, edge = 50f)

        assertEquals(0f, speed(500f), 0f)
        assertEquals(0f, speed(150f), 0f)
        assertEquals(-0.5f, speed(125f), 0.001f)
        assertEquals(-1f, speed(20f), 0f)
        assertEquals(0.5f, speed(875f), 0.001f)
        assertEquals(1f, speed(2000f), 0f)
        assertEquals(0f, edgeScroll(10f, top = 0f, bottom = 60f, edge = 50f), 0f)
    }

    /** What the drag showed is what the list is once let go, whatever the list and the drag. */
    @Test
    fun `the list after a drop is the one the drag showed`() {
        val random = Random(1)
        repeat(20_000) { round ->
            val rows = List(random.nextInt(1, 9)) { at ->
                ChecklistItemDto(
                    id = "i$at",
                    text = "r$at",
                    isChecked = random.nextInt(3) == 0,
                    indent = random.nextInt(2),
                    order = at,
                )
            }.normalizedIndents()
            val index = random.nextInt(rows.size)
            val among = rows.draggedAmong(index)
            val drop = rows.dropAt(index, random.nextInt(among.size + 1), random.nextInt(-1, 2), canNest = true)
            val next = rows.placedAs(rows.withRowDropped(index, drop))
            val told = "round $round: ${rows.spec()} | r$index to $drop | ${next.spec()}"

            assertEquals(told, rows.map { it.id }.toSet(), next.map { it.id }.toSet())
            assertEquals(told, rows.size, next.size)
            assertEquals(told, next, next.normalizedIndents())

            val moving = rows.draggedWith(index).map { rows[it].id }
            val rest = among.map { rows[it].id }
            val shown = next.filter { it.isChecked == rows[index].isChecked }.map { it.id }
            assertEquals(told, rest.take(drop.slot) + moving + rest.drop(drop.slot), shown)
            assertEquals(told, drop.indent, next.first { it.id == rows[index].id }.indent)

            // The half that isn't on show keeps its levels and its order.
            fun hidden(list: List<ChecklistItemDto>) = list.filter { it.isChecked != rows[index].isChecked }
            val group = (index until rows.insertionIndexAfter(index)).map { rows[it].id }
            assertEquals(
                told,
                hidden(rows).filter { it.id !in group }.map { it.id to it.indent },
                hidden(next).filter { it.id !in group }.map { it.id to it.indent },
            )
        }
    }

    @Test
    fun `Enter is one line break at the caret, a paste is anything else`() {
        assertTrue(isEnterTyped("Milk", "Milk\n", 5))
        assertTrue(isEnterTyped("Milk", "Mi\nlk", 3))
        assertFalse(isEnterTyped("Milk", "Milk\nEggs", 9))
        assertFalse(isEnterTyped("Milk", "Milks", 5))
        assertFalse(isEnterTyped("", "a\n", 2))
    }
}
