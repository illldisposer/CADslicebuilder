package ru.ytkab0bp.slicebeam.utils

import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * CADslicebuilder: dimensioned basic solids as closed, outward-facing binary STL meshes.
 *
 * Bed solids stand on Z = 0 and are centred on X/Y. The axis cylinder is centred on the
 * origin and is used as the cutting tool of the drill action.
 */
object PrimitiveStlWriter {
    const val MIN_SIZE_MM = 0.1
    const val MAX_SIZE_MM = 1000.0

    /** Triangle soup with counter-clockwise winding seen from outside. */
    internal class Mesh {
        private val coordinates = ArrayList<Double>()

        val triangleCount: Int
            get() = coordinates.size / 9

        fun triangle(
            ax: Double, ay: Double, az: Double,
            bx: Double, by: Double, bz: Double,
            cx: Double, cy: Double, cz: Double,
        ) {
            coordinates.add(ax); coordinates.add(ay); coordinates.add(az)
            coordinates.add(bx); coordinates.add(by); coordinates.add(bz)
            coordinates.add(cx); coordinates.add(cy); coordinates.add(cz)
        }

        fun triangle(a: DoubleArray, b: DoubleArray, c: DoubleArray) {
            triangle(a[0], a[1], a[2], b[0], b[1], b[2], c[0], c[1], c[2])
        }

        /** Two triangles for the quad a-b-c-d given counter-clockwise seen from outside. */
        fun quad(a: DoubleArray, b: DoubleArray, c: DoubleArray, d: DoubleArray) {
            triangle(a, b, c)
            triangle(a, c, d)
        }

        fun write(file: File, header: String) {
            val count = triangleCount
            require(count > 0) { "Mesh has no triangles" }
            BufferedOutputStream(FileOutputStream(file)).use { out ->
                val head = ByteArray(80)
                val text = header.toByteArray(Charsets.US_ASCII)
                System.arraycopy(text, 0, head, 0, min(text.size, 80))
                out.write(head)
                val buffer = ByteBuffer.allocate(50).order(ByteOrder.LITTLE_ENDIAN)
                buffer.putInt(count)
                out.write(buffer.array(), 0, 4)
                for (index in 0 until count) {
                    val o = index * 9
                    val ax = coordinates[o]; val ay = coordinates[o + 1]; val az = coordinates[o + 2]
                    val bx = coordinates[o + 3]; val by = coordinates[o + 4]; val bz = coordinates[o + 5]
                    val cx = coordinates[o + 6]; val cy = coordinates[o + 7]; val cz = coordinates[o + 8]
                    val ux = bx - ax; val uy = by - ay; val uz = bz - az
                    val vx = cx - ax; val vy = cy - ay; val vz = cz - az
                    var nx = uy * vz - uz * vy
                    var ny = uz * vx - ux * vz
                    var nz = ux * vy - uy * vx
                    val length = sqrt(nx * nx + ny * ny + nz * nz)
                    if (length > 1e-12) {
                        nx /= length; ny /= length; nz /= length
                    } else {
                        nx = 0.0; ny = 0.0; nz = 0.0
                    }
                    buffer.clear()
                    buffer.putFloat(nx.toFloat()); buffer.putFloat(ny.toFloat()); buffer.putFloat(nz.toFloat())
                    buffer.putFloat(ax.toFloat()); buffer.putFloat(ay.toFloat()); buffer.putFloat(az.toFloat())
                    buffer.putFloat(bx.toFloat()); buffer.putFloat(by.toFloat()); buffer.putFloat(bz.toFloat())
                    buffer.putFloat(cx.toFloat()); buffer.putFloat(cy.toFloat()); buffer.putFloat(cz.toFloat())
                    buffer.putShort(0)
                    out.write(buffer.array(), 0, 50)
                }
            }
        }
    }

    /** Segment count that keeps the chord length near half a millimetre without exploding. */
    fun segmentsFor(radiusMm: Double): Int {
        val wanted = ceil(2.0 * PI * radiusMm / 0.5).toInt()
        val clamped = max(24, min(180, wanted))
        return if (clamped % 2 == 0) clamped else clamped + 1
    }

    private fun checkSize(name: String, value: Double) {
        require(value.isFinite() && value >= MIN_SIZE_MM && value <= MAX_SIZE_MM) {
            "$name must be between $MIN_SIZE_MM and $MAX_SIZE_MM mm"
        }
    }

    fun writeBox(file: File, sizeX: Double, sizeY: Double, sizeZ: Double) {
        checkSize("sizeX", sizeX); checkSize("sizeY", sizeY); checkSize("sizeZ", sizeZ)
        boxMesh(sizeX, sizeY, sizeZ).write(file, "CADslicebuilder box")
    }

    fun writeCylinder(file: File, diameter: Double, height: Double) {
        checkSize("diameter", diameter); checkSize("height", height)
        val radius = diameter / 2.0
        frustumMesh(radius, radius, height, segmentsFor(radius)).write(file, "CADslicebuilder cylinder")
    }

    /** A cone when [topDiameter] is 0, otherwise a truncated cone. */
    fun writeCone(file: File, bottomDiameter: Double, topDiameter: Double, height: Double) {
        checkSize("bottomDiameter", bottomDiameter); checkSize("height", height)
        require(topDiameter.isFinite() && topDiameter >= 0.0 && topDiameter <= MAX_SIZE_MM) {
            "topDiameter must be between 0 and $MAX_SIZE_MM mm"
        }
        val bottom = bottomDiameter / 2.0
        val top = if (topDiameter < MIN_SIZE_MM) 0.0 else topDiameter / 2.0
        frustumMesh(bottom, top, height, segmentsFor(max(bottom, top))).write(file, "CADslicebuilder cone")
    }

    fun writeTube(file: File, outerDiameter: Double, innerDiameter: Double, height: Double) {
        checkSize("outerDiameter", outerDiameter); checkSize("innerDiameter", innerDiameter); checkSize("height", height)
        require(outerDiameter - innerDiameter >= 2.0 * MIN_SIZE_MM) {
            "The wall must be at least $MIN_SIZE_MM mm thick"
        }
        val outer = outerDiameter / 2.0
        tubeMesh(outer, innerDiameter / 2.0, height, segmentsFor(outer)).write(file, "CADslicebuilder tube")
    }

    fun writeSphere(file: File, diameter: Double) {
        checkSize("diameter", diameter)
        val radius = diameter / 2.0
        sphereMesh(radius, segmentsFor(radius)).write(file, "CADslicebuilder sphere")
    }

    /**
     * Cylinder centred on the origin whose axis points along the given direction.
     * The direction does not need to be normalised.
     */
    fun writeAxisCylinder(
        file: File,
        radius: Double,
        height: Double,
        axisX: Double,
        axisY: Double,
        axisZ: Double,
    ) {
        require(radius.isFinite() && radius > 0.0) { "radius must be positive" }
        require(height.isFinite() && height > 0.0) { "height must be positive" }
        axisCylinderMesh(radius, height, axisX, axisY, axisZ, segmentsFor(radius))
            .write(file, "CADslicebuilder drill tool")
    }

    /**
     * Threaded cutting tool centred on the origin along the given axis. Subtracting it leaves an
     * internal metric thread with [radialClearance] of play, using the same trapezoidal profile
     * as the nut generator so test coupons and drilled threads fit alike.
     */
    fun writeAxisThread(
        file: File,
        nominalDiameter: Double,
        pitch: Double,
        radialClearance: Double,
        height: Double,
        axisX: Double,
        axisY: Double,
        axisZ: Double,
    ) {
        require(nominalDiameter.isFinite() && nominalDiameter in 1.0..30.0) { "Gewinde-Nenndurchmesser 1–30 mm" }
        require(pitch.isFinite() && pitch in 0.2..4.0) { "Gewindesteigung 0,2–4 mm" }
        require(radialClearance.isFinite() && radialClearance in 0.0..1.0) { "Gewindespiel 0–1 mm" }
        require(height.isFinite() && height > 0.0) { "height must be positive" }
        require(nominalDiameter - 1.08 * pitch > 0.4) { tr("Gewindesteigung passt nicht zum Durchmesser") }
        threadMesh(nominalDiameter, pitch, radialClearance, height, axisX, axisY, axisZ)
            .write(file, "CADslicebuilder thread tool")
    }

    internal fun threadMesh(
        nominalDiameter: Double,
        pitch: Double,
        radialClearance: Double,
        height: Double,
        axisX: Double,
        axisY: Double,
        axisZ: Double,
    ): Mesh {
        val sides = 64
        val steps = max(24, min(1200, ceil(height / pitch * 12.0).toInt()))
        val basis = axisBasis(axisX, axisY, axisZ)
        val minorRadius = (nominalDiameter - 1.08 * pitch) / 2.0
        val majorRadius = nominalDiameter / 2.0
        val half = height / 2.0
        fun local(radius: Double, angle: Double, z: Double): DoubleArray {
            val c = radius * cos(angle); val s = radius * sin(angle)
            return doubleArrayOf(
                c * basis[0] + s * basis[3] + z * basis[6],
                c * basis[1] + s * basis[4] + z * basis[7],
                c * basis[2] + s * basis[5] + z * basis[8],
            )
        }
        fun radiusAt(axial: Double, angle: Double): Double {
            val phase = axial / pitch - angle / (2.0 * PI)
            val f = phase - kotlin.math.floor(phase)
            val ridge = if (f < 0.5) f * 2.0 else (1.0 - f) * 2.0
            return minorRadius + (majorRadius - minorRadius) * min(1.0, ridge * 1.35) + radialClearance
        }
        val rings = Array(steps + 1) { z ->
            val axial = height * z / steps
            Array(sides) { a ->
                val angle = 2.0 * PI * a / sides
                local(radiusAt(axial, angle), angle, axial - half)
            }
        }
        val mesh = Mesh()
        for (z in 0 until steps) for (a in 0 until sides) {
            val b = (a + 1) % sides
            mesh.quad(rings[z][a], rings[z][b], rings[z + 1][b], rings[z + 1][a])
        }
        val bottomCenter = local(0.0, 0.0, -half)
        val topCenter = local(0.0, 0.0, half)
        for (a in 0 until sides) {
            val b = (a + 1) % sides
            mesh.triangle(bottomCenter, rings[0][b], rings[0][a])
            mesh.triangle(topCenter, rings[steps][a], rings[steps][b])
        }
        return mesh
    }

    /** Right-handed basis u, v, n (9 values) for an axis that need not be normalised. */
    private fun axisBasis(axisX: Double, axisY: Double, axisZ: Double): DoubleArray {
        val length = sqrt(axisX * axisX + axisY * axisY + axisZ * axisZ)
        require(length.isFinite() && length > 1e-9) { "axis must not be zero" }
        val nx = axisX / length; val ny = axisY / length; val nz = axisZ / length
        val hx: Double; val hy: Double; val hz: Double
        if (abs(nz) < 0.9) { hx = 0.0; hy = 0.0; hz = 1.0 } else { hx = 1.0; hy = 0.0; hz = 0.0 }
        var ux = hy * nz - hz * ny
        var uy = hz * nx - hx * nz
        var uz = hx * ny - hy * nx
        val uLength = sqrt(ux * ux + uy * uy + uz * uz)
        ux /= uLength; uy /= uLength; uz /= uLength
        return doubleArrayOf(ux, uy, uz, ny * uz - nz * uy, nz * ux - nx * uz, nx * uy - ny * ux, nx, ny, nz)
    }

    internal fun boxMesh(sizeX: Double, sizeY: Double, sizeZ: Double): Mesh {
        val mesh = Mesh()
        val x0 = -sizeX / 2.0; val x1 = sizeX / 2.0
        val y0 = -sizeY / 2.0; val y1 = sizeY / 2.0
        val z0 = 0.0; val z1 = sizeZ
        val p000 = doubleArrayOf(x0, y0, z0); val p100 = doubleArrayOf(x1, y0, z0)
        val p110 = doubleArrayOf(x1, y1, z0); val p010 = doubleArrayOf(x0, y1, z0)
        val p001 = doubleArrayOf(x0, y0, z1); val p101 = doubleArrayOf(x1, y0, z1)
        val p111 = doubleArrayOf(x1, y1, z1); val p011 = doubleArrayOf(x0, y1, z1)
        mesh.quad(p000, p010, p110, p100) // bottom, faces -Z
        mesh.quad(p001, p101, p111, p011) // top, faces +Z
        mesh.quad(p000, p100, p101, p001) // front, faces -Y
        mesh.quad(p100, p110, p111, p101) // right, faces +X
        mesh.quad(p110, p010, p011, p111) // back, faces +Y
        mesh.quad(p010, p000, p001, p011) // left, faces -X
        return mesh
    }

    /** Cylinder, cone or truncated cone standing on Z = 0. A radius of 0 collapses that end to a point. */
    internal fun frustumMesh(bottomRadius: Double, topRadius: Double, height: Double, segments: Int): Mesh {
        val mesh = Mesh()
        val bottomCenter = doubleArrayOf(0.0, 0.0, 0.0)
        val topCenter = doubleArrayOf(0.0, 0.0, height)
        for (index in 0 until segments) {
            val a0 = 2.0 * PI * index / segments
            val a1 = 2.0 * PI * ((index + 1) % segments) / segments
            val c0 = cos(a0); val s0 = sin(a0)
            val c1 = cos(a1); val s1 = sin(a1)
            val b0 = doubleArrayOf(bottomRadius * c0, bottomRadius * s0, 0.0)
            val b1 = doubleArrayOf(bottomRadius * c1, bottomRadius * s1, 0.0)
            val t0 = doubleArrayOf(topRadius * c0, topRadius * s0, height)
            val t1 = doubleArrayOf(topRadius * c1, topRadius * s1, height)
            if (bottomRadius > 0.0) mesh.triangle(bottomCenter, b1, b0)
            if (topRadius > 0.0) mesh.triangle(topCenter, t0, t1)
            if (bottomRadius > 0.0 && topRadius > 0.0) {
                mesh.quad(b0, b1, t1, t0)
            } else if (bottomRadius > 0.0) {
                mesh.triangle(b0, b1, topCenter)
            } else if (topRadius > 0.0) {
                mesh.triangle(bottomCenter, t1, t0)
            }
        }
        return mesh
    }

    internal fun tubeMesh(outerRadius: Double, innerRadius: Double, height: Double, segments: Int): Mesh {
        val mesh = Mesh()
        for (index in 0 until segments) {
            val a0 = 2.0 * PI * index / segments
            val a1 = 2.0 * PI * ((index + 1) % segments) / segments
            val c0 = cos(a0); val s0 = sin(a0)
            val c1 = cos(a1); val s1 = sin(a1)
            val ob0 = doubleArrayOf(outerRadius * c0, outerRadius * s0, 0.0)
            val ob1 = doubleArrayOf(outerRadius * c1, outerRadius * s1, 0.0)
            val ot0 = doubleArrayOf(outerRadius * c0, outerRadius * s0, height)
            val ot1 = doubleArrayOf(outerRadius * c1, outerRadius * s1, height)
            val ib0 = doubleArrayOf(innerRadius * c0, innerRadius * s0, 0.0)
            val ib1 = doubleArrayOf(innerRadius * c1, innerRadius * s1, 0.0)
            val it0 = doubleArrayOf(innerRadius * c0, innerRadius * s0, height)
            val it1 = doubleArrayOf(innerRadius * c1, innerRadius * s1, height)
            mesh.quad(ob0, ob1, ot1, ot0) // outer wall, faces outward
            mesh.quad(ib1, ib0, it0, it1) // inner wall, faces the axis
            mesh.quad(ot0, ot1, it1, it0) // top ring, faces +Z
            mesh.quad(ob1, ob0, ib0, ib1) // bottom ring, faces -Z
        }
        return mesh
    }

    /** UV sphere resting on Z = 0. */
    internal fun sphereMesh(radius: Double, segments: Int): Mesh {
        val mesh = Mesh()
        val rings = max(12, segments / 2)
        val bottom = doubleArrayOf(0.0, 0.0, 0.0)
        val top = doubleArrayOf(0.0, 0.0, 2.0 * radius)
        fun point(ring: Int, segment: Int): DoubleArray {
            val polar = PI * ring / rings // 0 at the bottom pole, PI at the top pole
            val azimuth = 2.0 * PI * (segment % segments) / segments
            val ringRadius = radius * sin(polar)
            return doubleArrayOf(ringRadius * cos(azimuth), ringRadius * sin(azimuth), radius - radius * cos(polar))
        }
        for (segment in 0 until segments) {
            mesh.triangle(bottom, point(1, segment + 1), point(1, segment))
            for (ring in 1 until rings - 1) {
                mesh.quad(point(ring, segment), point(ring, segment + 1), point(ring + 1, segment + 1), point(ring + 1, segment))
            }
            mesh.triangle(top, point(rings - 1, segment), point(rings - 1, segment + 1))
        }
        return mesh
    }

    internal fun axisCylinderMesh(
        radius: Double,
        height: Double,
        axisX: Double,
        axisY: Double,
        axisZ: Double,
        segments: Int,
    ): Mesh {
        val length = sqrt(axisX * axisX + axisY * axisY + axisZ * axisZ)
        require(length.isFinite() && length > 1e-9) { "axis must not be zero" }
        val nx = axisX / length; val ny = axisY / length; val nz = axisZ / length
        // Right-handed basis (u, v, n): u = helper x n, v = n x u.
        val hx: Double; val hy: Double; val hz: Double
        if (abs(nz) < 0.9) { hx = 0.0; hy = 0.0; hz = 1.0 } else { hx = 1.0; hy = 0.0; hz = 0.0 }
        var ux = hy * nz - hz * ny
        var uy = hz * nx - hx * nz
        var uz = hx * ny - hy * nx
        val uLength = sqrt(ux * ux + uy * uy + uz * uz)
        ux /= uLength; uy /= uLength; uz /= uLength
        val vx = ny * uz - nz * uy
        val vy = nz * ux - nx * uz
        val vz = nx * uy - ny * ux
        val half = height / 2.0
        val bottomCenter = doubleArrayOf(-nx * half, -ny * half, -nz * half)
        val topCenter = doubleArrayOf(nx * half, ny * half, nz * half)
        fun rim(angle: Double, side: Double): DoubleArray {
            val c = radius * cos(angle); val s = radius * sin(angle)
            return doubleArrayOf(
                c * ux + s * vx + nx * half * side,
                c * uy + s * vy + ny * half * side,
                c * uz + s * vz + nz * half * side,
            )
        }
        val mesh = Mesh()
        for (index in 0 until segments) {
            val a0 = 2.0 * PI * index / segments
            val a1 = 2.0 * PI * ((index + 1) % segments) / segments
            val b0 = rim(a0, -1.0); val b1 = rim(a1, -1.0)
            val t0 = rim(a0, 1.0); val t1 = rim(a1, 1.0)
            mesh.triangle(bottomCenter, b1, b0)
            mesh.triangle(topCenter, t0, t1)
            mesh.quad(b0, b1, t1, t0)
        }
        return mesh
    }
}
