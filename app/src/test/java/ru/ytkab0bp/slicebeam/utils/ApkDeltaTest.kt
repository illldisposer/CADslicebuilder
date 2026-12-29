package ru.ytkab0bp.slicebeam.utils

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.util.Random
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Runs the real map script, so app and build cannot drift apart. */
class ApkDeltaTest {
    @get:Rule val folder = TemporaryFolder()

    private fun noise(seed: Long, size: Int) = ByteArray(size).also { Random(seed).nextBytes(it) }

    private fun zip(name: String, vararg entries: Pair<String, ByteArray>, stored: Boolean = true) = folder.newFile(name).also { f ->
        ZipOutputStream(f.outputStream()).use { out ->
            for ((path, data) in entries) {
                out.putNextEntry(ZipEntry(path).apply {
                    time = 0
                    if (stored) { method = ZipEntry.STORED; size = data.size.toLong(); crc = CRC32().apply { update(data) }.value }
                })
                out.write(data); out.closeEntry()
            }
        }
    }

    private fun map(apk: File): ApkDelta.UpdateMap {
        val script = listOf("../scripts/make_update_map.py", "scripts/make_update_map.py").map(::File).first { it.exists() }
        val target = File(folder.root, apk.name + ".map")
        val process = runCatching {
            ProcessBuilder("python3", script.path, apk.path, target.path).redirectErrorStream(true).start()
        }.getOrNull()
        assumeTrue("python3 needed", process != null)
        val text = process!!.inputStream.bufferedReader().readText()
        assertEquals(text, 0, process.waitFor())
        return ApkDelta.readMap(target.inputStream())
    }

    private fun source(apk: File): (ApkDelta.Range) -> InputStream = { r ->
        RandomAccessFile(apk, "r").use { f -> f.seek(r.start); ByteArray(r.length.toInt()).also(f::readFully) }.inputStream()
    }

    @Test fun loadsOnlyChangedBlocks() {
        val library = noise(1, 3_000_000)
        val old = zip("old.apk", "lib/a.so" to library, "classes.dex" to noise(2, 200_000), "gone" to noise(3, 90_000))
        val changed = library.copyOf().also { it[1_500_000] = (it[1_500_000] + 1).toByte() }
        val new = zip("new.apk", "assets/first" to noise(4, 10_000), "classes.dex" to noise(2, 200_000), "lib/a.so" to changed)
        val plan = ApkDelta.plan(map(new), old)
        assertEquals(ApkDelta.BLOCK + 10_000L, plan.downloadBytes)
        val target = File(folder.root, "built.apk")
        var done = 0L
        ApkDelta.build(plan, old, target, source(new)) { done = it }
        assertArrayEquals(new.readBytes(), target.readBytes())
        assertEquals(plan.downloadBytes, done)
    }

    @Test fun sameFileNeedsNothing() {
        val apk = zip("a.apk", "x" to noise(1, 300_000), "y" to ByteArray(500_000), stored = false)
        val plan = ApkDelta.plan(map(apk), apk)
        assertEquals(0L, plan.downloadBytes)
        val target = File(folder.root, "b.apk")
        ApkDelta.build(plan, apk, target, { throw AssertionError() }) {}
        assertArrayEquals(apk.readBytes(), target.readBytes())
    }

    @Test fun wrongBytesAreNeverKept() {
        val old = zip("o.apk", "x" to noise(1, 100_000))
        val new = zip("n.apk", "x" to noise(2, 100_000))
        val target = File(folder.root, "t.apk")
        try {
            ApkDelta.build(ApkDelta.plan(map(new), old), old, target, { ByteArray(it.length.toInt()).inputStream() }) {}
            fail()
        } catch (_: ApkDelta.MismatchException) { }
        assertFalse(target.exists())
    }

    @Test fun brokenConnectionLeavesNoFile() {
        val old = zip("o2.apk", "x" to noise(1, 100_000))
        val new = zip("n2.apk", "x" to noise(2, 100_000))
        val target = File(folder.root, "t2.apk")
        assertTrue(runCatching { ApkDelta.build(ApkDelta.plan(map(new), old), old, target, { ByteArray(5).inputStream() }) {} }.isFailure)
        assertFalse(target.exists())
    }
}
