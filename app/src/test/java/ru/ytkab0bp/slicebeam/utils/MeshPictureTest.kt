package ru.ytkab0bp.slicebeam.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class MeshPictureTest {
    private val triangles = listOf(
        floatArrayOf(0f, 0f, 0f, 20f, 0f, 0f, 0f, 20f, 0f),
        floatArrayOf(0f, 0f, 0f, 20f, 0f, 0f, 0f, 0f, 20f),
        floatArrayOf(0f, 0f, 0f, 0f, 20f, 0f, 0f, 0f, 20f),
    )

    private fun file(bytes: ByteArray) = File.createTempFile("mesh", ".stl").apply { deleteOnExit(); writeBytes(bytes) }

    private fun binary(header: String) = ByteBuffer.allocate(84 + 50 * triangles.size).order(ByteOrder.LITTLE_ENDIAN).apply {
        put(header.toByteArray().copyOf(80))
        putInt(triangles.size)
        for (t in triangles) { repeat(3) { putFloat(0f) }; t.forEach(::putFloat); putShort(0) }
    }.array()

    private fun read(file: File) = ArrayList<List<Float>>().also { all -> MeshPicture.readStl(file) { all += it.toList() } }

    @Test fun readsBothKindsOfStl() {
        val expected = triangles.map { it.toList() }
        assertEquals(expected, read(file(binary("made by X"))))
        // Binary files that start like text ones are common.
        assertEquals(expected, read(file(binary("solid katze"))))
        val text = "solid katze\n" + triangles.joinToString("") { t ->
            "facet normal 0 0 1\n outer loop\n" + (0..2).joinToString("") { "  vertex ${t[it * 3]}   ${t[it * 3 + 1]} ${t[it * 3 + 2]}\n" } + " endloop\nendfacet\n"
        } + "endsolid\n"
        assertEquals(expected, read(file(text.toByteArray())))
        assertTrue(read(file("solid\n".toByteArray())).isEmpty())
        assertTrue(read(file(binary("cut off").copyOf(150))).size <= 1)
    }

    @Test fun drawsTheModelInTheMiddle() {
        val size = 64
        val picture = MeshPicture.draw(size) { each -> triangles.forEach(each) }!!
        assertEquals(size * size, picture.size)
        val background = picture[0]
        val used = picture.indices.filter { picture[it] != background }
        assertTrue(used.size > size * size / 8)
        assertTrue(used.all { it % size in 2..size - 3 && it / size in 2..size - 3 })
        assertNotNull(picture)
        assertNull(MeshPicture.draw(size) { })
        assertNull(MeshPicture.draw(size) { each -> each(FloatArray(9)) })
        assertNull(MeshPicture.draw(size) { each -> each(FloatArray(9) { Float.NaN }) })
    }
}
