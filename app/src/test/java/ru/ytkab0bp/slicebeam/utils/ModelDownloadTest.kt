package ru.ytkab0bp.slicebeam.utils

import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelDownloadTest {
    @Test
    fun nameComesFromTheHeaderOrTheAddress() {
        assertEquals("Fuchs groß.3mf", ModelDownload.fileName("attachment; filename=\"x.3mf\"; filename*=UTF-8\'\'Fuchs%20gro%C3%9F.3mf", "https://a.b/c"))
        assertEquals("box.stl", ModelDownload.fileName("attachment; filename=\"box.stl\"", "https://a.b/c"))
        assertEquals("box.stl", ModelDownload.fileName("attachment; filename=box.stl; size=3", "https://a.b/c"))
        assertEquals("teil+1.stl", ModelDownload.fileName(null, "https://a.b/files/teil+1.stl?token=1/2"))
    }

    @Test
    fun aNameCannotLeaveTheFolder() {
        assertEquals("evil.stl", ModelDownload.fileName("attachment; filename=\"../../evil.stl\"", "https://a.b/c"))
        assertEquals("evil.stl", ModelDownload.fileName("attachment; filename=\"..\\evil.stl\"", "https://a.b/c"))
        assertEquals("modell", ModelDownload.fileName(null, "https://a.b/.."))
    }

    @Test
    fun slicerLinksCarryTheFile() {
        assertEquals("https://cdn.x/y.3mf?n=a", ModelDownload.fileOfAppLink("bambustudio://open?file=https%3A%2F%2Fcdn.x%2Fy.3mf%3Fn%3Da"))
        assertEquals("https://cdn.x/y.stl", ModelDownload.fileOfAppLink("prusaslicer://open?file=https%3A%2F%2Fcdn.x%2Fy.stl"))
        assertNull(ModelDownload.fileOfAppLink("intent://open?file=https%3A%2F%2Fcdn.x%2Fy.stl"))
        assertNull(ModelDownload.fileOfAppLink("bambustudio://open?file=http%3A%2F%2Fcdn.x%2Fy.stl"))
    }

    @Test
    fun archivesGiveTheirModels() {
        val folder = Files.createTempDirectory("lib").toFile()
        val archive = File(folder, "a.zip")
        ZipOutputStream(archive.outputStream()).use { zip ->
            for (name in listOf("readme.txt", "files/a.stl", "other/a.stl", "../b.STL", "__MACOSX/c.stl", "d.3mf")) {
                zip.putNextEntry(ZipEntry(name)); zip.write(name.toByteArray()); zip.closeEntry()
            }
        }
        val out = File(folder, "zip").apply { mkdirs() }
        val files = ModelDownload.unpack(archive, out)
        assertTrue(files.all { it.parentFile == out })
        assertEquals(listOf("a.stl", "a_2.stl", "b.STL"), ModelDownload.chosen(files).map { it.name })
        assertEquals(listOf("d.3mf"), ModelDownload.chosen(files.filter { it.name.endsWith("3mf") }).map { it.name })
        folder.deleteRecursively()
    }
}
