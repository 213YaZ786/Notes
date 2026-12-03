package com.yaz.notes.screenshot

import android.content.Context
import androidx.room.Room
import com.yaz.notes.data.NoteRepository
import com.yaz.notes.data.SettingsRepository
import com.yaz.notes.data.db.NotesDatabase
import com.yaz.notes.model.Folder
import com.yaz.notes.model.ListItem
import com.yaz.notes.model.Note
import com.yaz.notes.model.NoteColor
import com.yaz.notes.model.NoteType
import com.yaz.notes.model.TextSpan
import kotlinx.coroutines.runBlocking
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * The fixed notes every picture draws, written into the app's own database schema held in memory, so the screens
 * read them through their real NoteRepository and its Flows. As Frontr's PostCardScreenshotTest draws its real
 * cards over fixed posts
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostCardScreenshotTest.kt
 * and Room's in-memory database for tests, createDb and closeDb
 * https://developer.android.com/training/data-storage/room/testing-db
 * not ported: the recipe's BundledSQLiteDriver (Robolectric's own native SQLite serves here, as the app's schema
 * needs no driver of its own) and runTest (the notes are written once, before the screen is drawn).
 * The edge cases of a wall of notes: a very long title, an Arabic note, an empty title, a checklist with ticked and
 * unticked items, a coloured note, a pinned note, a note with two labels, a note of 2,000 words. No picture.
 */
internal class Shelf private constructor(val database: NotesDatabase) {

    // The clock the repository stamps with: FIXED_NOW, so a card reads the same date on every run.
    val notes = NoteRepository(database, clock = { FIXED_NOW })
    val settings = SettingsRepository(database)

    // The ids the notes received, for the editor's pictures.
    var listId = 0L
        private set
    var colouredId = 0L
        private set

    // One note of each colour, for the wall and the editor of every colour.
    val colourIds = mutableMapOf<NoteColor, Long>()

    // The note whose title is one word of 60 letters.
    var longWordId = 0L
        private set

    fun close() = database.close()

    // A note of each of Notes' twelve colours, its title the colour's name, one with labels and one a checklist so
    // the date, the labels and the boxes are drawn on every ground too; then the 60-letter one-word title. Written
    // as seed above, into Room's in-memory database for tests (createDb):
    // https://developer.android.com/training/data-storage/room/testing-db
    private fun seedColours() = runBlocking {
        val day = 24L * 3600 * 1000
        NoteColor.entries.forEachIndexed { i, colour ->
            val name = colour.name.lowercase().replaceFirstChar { it.uppercase() }
            colourIds[colour] = notes.importNote(
                if (i % 3 == 2) {
                    Note(
                        type = NoteType.LIST,
                        title = name,
                        items = listOf(ListItem("Olive oil", checked = true), ListItem("Mint tea")),
                        color = colour,
                        createdAt = FIXED_NOW - i * day, modifiedAt = FIXED_NOW - i * day,
                    )
                } else {
                    Note(
                        title = name,
                        body = "Water the fig tree early, before the heat.",
                        labels = if (i % 3 == 1) listOf("Family", "Travel") else emptyList(),
                        color = colour,
                        createdAt = FIXED_NOW - i * day, modifiedAt = FIXED_NOW - i * day,
                    )
                },
            )
        }
        longWordId = notes.importNote(
            Note(
                title = LONG_WORD,
                body = "A title of one word longer than the line.",
                // The newest, so it is the first card of the wall.
                createdAt = FIXED_NOW + day, modifiedAt = FIXED_NOW + day,
            ),
        )
    }

    private fun seed() = runBlocking {
        val day = 24L * 3600 * 1000
        fun at(daysAgo: Long) = FIXED_NOW - daysAgo * day
        notes.importNote(
            Note(
                title = "Passport renewal",
                body = "Photos, the old passport and the form. Office opens at 8.",
                pinned = true,
                createdAt = at(1), modifiedAt = at(1),
            ),
        )
        notes.importNote(
            Note(
                title = "A very long title that keeps going to see where the card and the editor wrap it without cutting a word",
                body = "Short body under a long title.",
                labels = listOf("Work"),
                createdAt = at(2), modifiedAt = at(2),
            ),
        )
        notes.importNote(
            Note(
                title = "ملاحظات الاجتماع",
                body = "نناقش جدول الأعمال يوم الأحد بعد صلاة العصر، ثم نكتب الخلاصة ونرسلها إلى الجميع.",
                createdAt = at(3), modifiedAt = at(3),
            ),
        )
        notes.importNote(
            Note(
                title = "",
                body = "Buy bread and call the plumber about the kitchen sink.",
                createdAt = at(4), modifiedAt = at(4),
            ),
        )
        listId = notes.importNote(
            Note(
                type = NoteType.LIST,
                title = "Groceries",
                items = listOf(
                    ListItem("Olive oil", checked = true),
                    ListItem("Dates", checked = true),
                    ListItem("Semolina"),
                    ListItem("Mint tea"),
                    ListItem("Lemons"),
                    ListItem("Flour", checked = true),
                    ListItem("Honey"),
                    ListItem("Almonds"),
                ),
                createdAt = at(5), modifiedAt = at(5),
            ),
        )
        val gardenBody = "Tomatoes along the south wall, mint in pots so it does not spread, " +
            "fig tree pruned in February. Water early in the morning."
        colouredId = notes.importNote(
            Note(
                title = "Garden plan",
                body = gardenBody,
                spans = listOf(TextSpan(0, 8, bold = true), TextSpan(55, 63, italic = true)),
                color = NoteColor.SAGE,
                createdAt = at(6), modifiedAt = at(6),
            ),
        )
        notes.importNote(
            Note(
                title = "Trip to Bejaia",
                body = "Train at 7:40, tickets in the drawer, call the family the day before.",
                labels = listOf("Travel", "Family"),
                color = NoteColor.FOG,
                createdAt = at(7), modifiedAt = at(7),
            ),
        )
        notes.importNote(
            Note(
                title = "Reading notes",
                body = longText(2_000),
                createdAt = at(8), modifiedAt = at(8),
            ),
        )
        notes.importNote(
            Note(
                folder = Folder.ARCHIVED,
                title = "Old address",
                body = "12 rue des Oliviers, second floor.",
                createdAt = at(40), modifiedAt = at(40),
            ),
        )
        notes.importNote(
            Note(
                folder = Folder.ARCHIVED,
                type = NoteType.LIST,
                title = "Moving boxes",
                items = listOf(ListItem("Books", checked = true), ListItem("Kitchen")),
                createdAt = at(60), modifiedAt = at(60),
            ),
        )
        notes.importNote(
            Note(
                folder = Folder.DELETED,
                title = "Draft",
                body = "Nothing worth keeping.",
                deletedAt = at(2),
                createdAt = at(20), modifiedAt = at(20),
            ),
        )
        notes.importNote(
            Note(
                folder = Folder.DELETED,
                title = "Meeting moved",
                body = "Now on Thursday.",
                color = NoteColor.CORAL,
                deletedAt = at(5),
                createdAt = at(25), modifiedAt = at(25),
            ),
        )
        // A label that no note carries, for the label's empty page.
        notes.addLabel("Ideas")
    }

    companion object {
        // Room's queries run where they are asked, so a Flow's first list reaches the screen before the
        // picture is taken; the writes keep a thread of their own, as Room's transactions expect.
        private val direct = Executor { it.run() }

        private fun open(context: Context): NotesDatabase =
            Room.inMemoryDatabaseBuilder(context, NotesDatabase::class.java)
                .allowMainThreadQueries()
                .setQueryExecutor(direct)
                .setTransactionExecutor(Executors.newSingleThreadExecutor())
                .build()

        /** Every fixed note. */
        fun full(context: Context): Shelf = Shelf(open(context)).also { it.seed() }

        /** No note at all: the empty pages. */
        fun empty(context: Context): Shelf = Shelf(open(context))

        /**
         * One note of each colour and the one-word title of 60 letters, as full and empty above (Room's createDb,
         * https://developer.android.com/training/data-storage/room/testing-db).
         */
        fun colours(context: Context): Shelf = Shelf(open(context)).also { it.seedColours() }

        // One word of 60 letters, longer than any card's or editor's line at the title's size.
        const val LONG_WORD = "Pneumonoultramicroscopicsilicovolcanoconiosisandhippopotamus"

        // Plain English words, the same on every run, [count] of them in sentences of twelve.
        private fun longText(count: Int): String {
            val words = listOf(
                "the", "river", "runs", "past", "the", "old", "mill", "where", "we", "read", "each", "evening",
                "and", "every", "page", "keeps", "its", "own", "quiet", "light", "until", "morning", "comes", "again",
            )
            return buildString {
                for (i in 0 until count) {
                    val word = words[i % words.size]
                    if (i % 12 == 0) {
                        if (i > 0) append(". ")
                        append(word.replaceFirstChar { it.uppercase() })
                    } else {
                        append(' ').append(word)
                    }
                }
                append('.')
            }
        }
    }
}
