package com.lume.app.data.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class BookFilesTest {
    private val exts = setOf("epub", "fb2", "fb2.zip", "txt")

    @Test
    fun booksAreRecognisedByExtension() {
        assertTrue(BookFiles.isBook("Dune.epub", exts))
        assertTrue(BookFiles.isBook("Dune.fb2", exts))
        assertTrue(BookFiles.isBook("Dune.FB2.ZIP", exts))
        assertTrue(BookFiles.isBook("notes.TXT", exts))
        assertFalse(BookFiles.isBook("chapter1.cbz", exts))
        assertFalse(BookFiles.isBook("chapter1.zip", exts))
        assertFalse(BookFiles.isBook("cover.jpg", exts))
        assertFalse(BookFiles.isBook("noextension", exts))
        assertFalse(BookFiles.isBook(".fb2.zip", exts))
    }

    @Test
    fun fb2ZipIsNotTreatedAsComicArchive() {
        assertFalse(com.lume.app.data.local.archive.ArchiveReaders.isArchive("Book.fb2.zip"))
        assertFalse(com.lume.app.data.local.archive.ArchiveReaders.isArchive("Book.FB2.ZIP"))
        assertTrue(com.lume.app.data.local.archive.ArchiveReaders.isArchive("Chapter 1.zip"))
    }

    @Test
    fun noBooksWithoutANovelModule() {
        assertFalse(BookFiles.isBook("Dune.epub", emptySet()))
    }

    @Test
    fun aBookGoesToItsOwnFolderNamedAfterTheFile() {
        val root = File("local-novel")
        assertEquals(File(File(root, "Dune"), "Dune.epub"), BookFiles.destination(root, "Dune.epub"))
        assertEquals(File(File(root, "My Book. Part 2"), "My Book. Part 2.txt"), BookFiles.destination(root, "My Book. Part 2.txt"))
    }

    @Test
    fun aPickedFileIsCopiedOnlyWhenNewOrChanged() {
        assertTrue(BookFiles.needsCopy(destExists = false, destSize = 0, pickedSize = 100))
        assertTrue(BookFiles.needsCopy(destExists = true, destSize = 50, pickedSize = 100))
        assertTrue(BookFiles.needsCopy(destExists = true, destSize = 0, pickedSize = 100))
        assertFalse(BookFiles.needsCopy(destExists = true, destSize = 100, pickedSize = 100))
        assertFalse(BookFiles.needsCopy(destExists = true, destSize = 100, pickedSize = 0))
    }

    @Test
    fun sameNameWithDifferentExtensionsSharesAFolder() {
        val root = File("local-novel")
        assertEquals(BookFiles.destination(root, "A.epub").parentFile, BookFiles.destination(root, "A.txt").parentFile)
        assertEquals(BookFiles.destination(root, "A.fb2").parentFile, BookFiles.destination(root, "A.fb2.zip").parentFile)
        assertEquals("My Book. Part 2", BookFiles.folderName("My Book. Part 2.fb2.zip"))
    }

    @Test
    fun unsafeCharactersAreReplaced() {
        assertEquals("a_b_c", BookFiles.folderName("a:b?c.epub"))
        assertEquals("_", BookFiles.folderName(".epub"))
        assertEquals("_", BookFiles.folderName(".fb2.zip"))
    }

    @Test
    fun dotAndControlNamesCannotEscapeRoot() {
        assertEquals("_.", BookFiles.safeName("."))
        assertEquals("_..", BookFiles.safeName(".."))
        assertEquals("_...", BookFiles.safeName("..."))
        assertEquals("_.", BookFiles.folderName("..epub"))
        assertEquals("_..", BookFiles.folderName("...epub"))
        assertEquals("_.", BookFiles.folderName("..fb2.zip"))
        assertEquals("a_b", BookFiles.safeName("a\u0000b"))
    }
}
