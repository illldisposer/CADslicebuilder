package ru.ytkab0bp.slicebeam.components.bed_menu

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.ytkab0bp.slicebeam.utils.Vec3d
import kotlin.math.PI

class TransformScaleRotationTest {
    private fun deg(x: Int, y: Int, z: Int) = Vec3d(x * PI / 180, y * PI / 180, z * PI / 180)
    private fun list(v: Vec3d) = listOf(v.x, v.y, v.z)

    @Test fun evenScalingNeverDistortsATurnedModel() {
        for (x in 0..345 step 15) for (y in 0..345 step 15) for (z in 0..345 step 45) {
            val own = TransformScalePolicy.toModelAxes(Vec3d(1.5, 1.5, 1.5), deg(x, y, z))
            assertEquals(listOf(1.5, 1.5, 1.5), list(own))
        }
    }

    @Test fun quarterTurnsSwapTheAxes() {
        assertArrayEquals(intArrayOf(0, 1, 2), TransformScalePolicy.modelAxes(deg(0, 0, 180)))
        // Turned around X: what points up is the model's Y axis.
        assertArrayEquals(intArrayOf(0, 2, 1), TransformScalePolicy.modelAxes(deg(90, 0, 0)))
        assertEquals(listOf(1.0, 3.0, 1.0), list(TransformScalePolicy.toModelAxes(Vec3d(1.0, 1.0, 3.0), deg(90, 0, 0))))
        assertNull(TransformScalePolicy.modelAxes(deg(30, 0, 0)))
    }

    @Test fun shownValuesComeBackUnchanged() {
        for (x in 0..270 step 90) for (y in 0..270 step 90) for (z in 0..270 step 90) {
            val turn = deg(x, y, z)
            val own = TransformScalePolicy.toModelAxes(Vec3d(1.0, 2.0, 3.0), turn)
            assertEquals(listOf(1.0, 2.0, 3.0), list(TransformScalePolicy.toBedAxes(own, turn)))
        }
    }
}
