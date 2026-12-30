package ru.ytkab0bp.slicebeam.utils

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FastenerStlWriterTest {
    @Test fun m12BoltWritesValidBinaryStl() = assertValidBinaryStl { file ->
        FastenerStlWriter.writeBolt(file, diameter = 12f, pitch = 1.75f, length = 40f,
            headAcrossFlats = 19f, headHeight = 8f)
    }

    @Test fun threadedNutWritesValidBinaryStl() = assertValidBinaryStl { file ->
        FastenerStlWriter.writeThreadedNut(file, diameter = 6f, pitch = 1f,
            acrossFlats = 10f, height = 5f, radialClearance = .15f)
    }

    @Test fun washerWritesValidBinaryStl() = assertValidBinaryStl { file ->
        FastenerStlWriter.writeWasher(file, outerDiameter = 12f, boreDiameter = 6f, thickness = 2f)
    }

    @Test fun everyBoltSizeIsClosedOutwardAndPassesTheCheck() = forEverySize { i, file ->
        val d = FastenerStandards.diameter(i)
        val flats = FastenerStandards.hexNutAcrossFlats(i)
        val head = maxOf(1.2f, d * .67f)
        val facets = FastenerStlWriter.writeBolt(file, d, FastenerStandards.coarsePitch(i), 30f, flats, head)
        val minor = d - 1.08f * FastenerStandards.coarsePitch(i)
        val hex = .866 * flats * flats * head
        assertClosedSolid("M$d bolt", file, hex + Math.PI / 4 * minor * minor * 30, hex + Math.PI / 4 * d * d * 30)
        assertTrue("M$d bolt has $facets facets", facets < 60_000)
    }

    @Test fun everyNutSizeIsClosedOutwardAndPassesTheCheck() = forEverySize { i, file ->
        val d = FastenerStandards.diameter(i)
        val flats = FastenerStandards.hexNutAcrossFlats(i)
        val height = FastenerStandards.nutHeight(i)
        FastenerStlWriter.writeThreadedNut(file, d, FastenerStandards.coarsePitch(i), flats, height, .12f)
        val hex = .866 * flats * flats * height
        assertClosedSolid("M$d nut", file, hex - Math.PI / 4 * (d + .24) * (d + .24) * height, hex)
    }

    @Test fun checkRejectsTruncatedFile() {
        val file = File.createTempFile("orkanslicer-fastener-", ".stl")
        try {
            FastenerStlWriter.writeWasher(file, 12f, 6f, 2f)
            file.writeBytes(file.readBytes().dropLast(10).toByteArray())
            assertTrue(runCatching { GeneratedStlCheck.validate(file) }.isFailure)
        } finally {
            file.delete()
        }
    }

    private fun forEverySize(block: (Int, File) -> Unit) {
        for (i in 0 until FastenerStandards.count()) {
            val file = File.createTempFile("orkanslicer-fastener-", ".stl")
            try { block(i, file) } finally { file.delete() }
        }
    }

    /** Each directed edge must meet its reverse exactly once, and the volume must be positive and plausible. */
    private fun assertClosedSolid(name: String, file: File, minVolume: Double, maxVolume: Double) {
        GeneratedStlCheck.validate(file)
        val data = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        val edges = HashMap<Pair<List<Float>, List<Float>>, Int>()
        var volume = 0.0
        repeat(data.getInt(80)) { t ->
            val p = List(3) { v -> List(3) { c -> data.getFloat(84 + t * 50 + 12 + v * 12 + c * 4) + 0f } }
            for (v in 0..2) edges.merge(p[v] to p[(v + 1) % 3], 1, Int::plus)
            for (c in 0..2) {
                val n = (c + 1) % 3
                val m = (c + 2) % 3
                volume += p[0][c].toDouble() * (p[1][n].toDouble() * p[2][m] - p[1][m].toDouble() * p[2][n]) / 6
            }
        }
        val bad = edges.count { (edge, uses) -> uses != 1 || edges[edge.second to edge.first] != 1 }
        assertEquals("$name: open or flipped edges", 0, bad)
        assertTrue("$name: volume $volume not in $minVolume..$maxVolume", volume in minVolume..maxVolume)
    }

    private fun assertValidBinaryStl(write: (File) -> Int) {
        val file = File.createTempFile("orkanslicer-fastener-", ".stl")
        try {
            val writtenFacets = write(file)
            val bytes = file.readBytes()
            assertTrue("generated mesh must contain facets", writtenFacets > 0)
            assertEquals("binary STL length must match its facet count", 84L + writtenFacets * 50L, bytes.size.toLong())
            val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(writtenFacets, data.getInt(80))
            data.position(84)
            repeat(writtenFacets) {
                val nx = data.float
                val ny = data.float
                val nz = data.float
                assertTrue("facet normal must be finite", nx.isFinite() && ny.isFinite() && nz.isFinite())
                val normalLength = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz)
                assertTrue("facet normal should be normalized", normalLength in .99f..1.01f)
                repeat(9) { assertTrue("vertex coordinates must be finite", data.float.isFinite()) }
                assertEquals("STL attribute bytes should be zero", 0, data.short.toInt())
            }
        } finally {
            file.delete()
        }
    }
}
