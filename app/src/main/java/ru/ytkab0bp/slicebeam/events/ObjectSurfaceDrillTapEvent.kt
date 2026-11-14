package ru.ytkab0bp.slicebeam.events

import ru.ytkab0bp.slicebeam.utils.DrillSpec
import ru.ytkab0bp.slicebeam.utils.Vec3d

/** CADslicebuilder: a precise tap on the selected object while the drill action is armed. */
open class ObjectSurfaceDrillTapEvent(
    @JvmField val targetObjectIndex: Int,
    @JvmField val position: Vec3d,
    @JvmField val normal: Vec3d,
    @JvmField val spec: DrillSpec,
)
