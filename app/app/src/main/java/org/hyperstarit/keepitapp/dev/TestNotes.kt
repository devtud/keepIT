package org.hyperstarit.keepitapp.dev

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import java.io.File
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.hyperstarit.keepitapp.data.ChecklistItemDto
import org.hyperstarit.keepitapp.data.CreateNoteDto
import org.hyperstarit.keepitapp.data.NoteTypes
import org.hyperstarit.keepitapp.data.NotesRepository
import org.hyperstarit.keepitapp.data.newChecklistRowId
import org.hyperstarit.keepitapp.data.withParentsInStep

/**
 * A full notebook to measure with, the same one every time: [NOTES] notes of all kinds, and on top a
 * very long text and a very long checklist. Only for an app used without a server, where nothing
 * leaves the phone and no real notes stand between them.
 */
internal object TestNotes {
    private const val NOTES = 150
    private const val LONG_TEXT = "Test: long text"
    private const val LONG_CHECKLIST = "Test: long checklist"

    private val words = ("the kitchen window needs a new handle before winter and someone should call about the " +
        "boiler while the garden waits for rain or a free afternoon to plant garlic under the apple tree").split(" ")
    private val colors = listOf(null, null, null, "amber", "teal", "rose")

    suspend fun create(context: Context, repo: NotesRepository, progress: (Int) -> Unit) {
        val random = Random(1)
        repeat(NOTES) { at ->
            val note = repo.create(
                when {
                    at % 5 == 1 -> checklist("Test: list $at", 4 + random.nextInt(25), random)
                    at % 5 == 3 -> CreateNoteDto(title = "Test: text $at", body = text(20 + random.nextInt(40), random), color = colors.random(random))
                    else -> CreateNoteDto(title = "Test: note $at", body = sentence(random), color = colors.random(random))
                },
            )
            if (at % 7 == 0) {
                val photo = photo(context, at, random)
                repo.attachMedia(context, note.id, Uri.fromFile(photo))
                photo.delete()
            }
            progress(at * 100 / NOTES)
        }
        repo.create(checklist(LONG_CHECKLIST, 200, random))
        repo.create(CreateNoteDto(title = LONG_TEXT, body = text(400, random)))
    }

    private fun sentence(random: Random) =
        List(5 + random.nextInt(14)) { words.random(random) }.joinToString(" ").replaceFirstChar { it.uppercase() } + "."

    /** Headings, paragraphs, nested lists and some formatting, as a long note has them. */
    private fun text(lines: Int, random: Random): String = List(lines) { at ->
        when (at % 10) {
            0 -> "# Part ${at / 10 + 1}"
            3, 4 -> "- ${sentence(random)}"
            5 -> "  - ${sentence(random)}"
            6 -> "1. **${words.random(random)}** ${sentence(random)}"
            8 -> ""
            9 -> "See *${words.random(random)}* at https://example.com/$at and `${words.random(random)}`."
            else -> sentence(random)
        }
    }.joinToString("\n")

    private fun checklist(title: String, items: Int, random: Random) = CreateNoteDto(
        type = NoteTypes.CHECKLIST,
        title = title,
        checklistItems = List(items) { at ->
            ChecklistItemDto(
                id = newChecklistRowId(),
                text = sentence(random),
                isChecked = at % 6 == 5,
                indent = if (at % 4 == 2) 1 else 0,
                order = at,
            )
        }.withParentsInStep(),
    )

    /** A picture the size of a phone's photo, with enough in it that it takes work to read. */
    private suspend fun photo(context: Context, at: Int, random: Random): File = withContext(Dispatchers.Default) {
        val bitmap = Bitmap.createBitmap(3000, 2250, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        fun color() = Color.rgb(random.nextInt(256), random.nextInt(256), random.nextInt(256))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, 3000f, 2250f, color(), color(), Shader.TileMode.CLAMP)
        canvas.drawPaint(paint)
        paint.shader = null
        repeat(600) {
            paint.color = color()
            paint.alpha = 120
            canvas.drawCircle(random.nextInt(3000).toFloat(), random.nextInt(2250).toFloat(), 10f + random.nextInt(160), paint)
        }
        val file = File(context.cacheDir, "test-photo-$at.jpg")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        bitmap.recycle()
        file
    }
}
