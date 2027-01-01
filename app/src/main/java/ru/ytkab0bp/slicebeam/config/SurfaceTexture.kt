package ru.ytkab0bp.slicebeam.config

import androidx.annotation.DrawableRes
import ru.ytkab0bp.slicebeam.R
import ru.ytkab0bp.slicebeam.slic3r.Model
import ru.ytkab0bp.slicebeam.utils.Prefs
import ru.ytkab0bp.slicebeam.utils.Vec3d
import kotlin.math.PI
import kotlin.math.roundToInt

/**
 * Surface structures of the texture tool. The engine moves the outer wall in and out while printing;
 * the values decide whether that looks like wool, knitwear or stone. The pictures were calculated
 * with the same noise functions, 16 x 16 mm at 0.2 mm layers.
 */
enum class SurfaceTexture(
    val id: String,
    /** German text, shown through tr(). */
    val title: String,
    @DrawableRes val picture: Int,
    private val noise: String,
    private val depth: Double,
    private val pointDistance: Double,
    private val size: Double = 1.0,
    private val octaves: Int = 1,
    private val persistence: Double = 0.5,
) {
    WOOL("wool", "Wolle", R.drawable.texture_wool, "billow", 0.45, 0.3, 2.6, 2, 0.45),
    KNIT("knit", "Strick", R.drawable.texture_knit, "ripple", 0.3, 0.3),
    LEATHER("leather", "Leder", R.drawable.texture_leather, "perlin", 0.35, 0.3, 2.2, 3),
    STONE("stone", "Stein", R.drawable.texture_stone, "ridgedmulti", 0.45, 0.35, 3.2, 3),
    MOSAIC("mosaic", "Mosaik", R.drawable.texture_mosaic, "voronoi", 0.35, 0.3, 2.4),
    HAMMERED("hammered", "Gehämmert", R.drawable.texture_hammered, "perlin", 0.6, 0.4, 3.5),
    ROUGH("rough", "Rau", R.drawable.texture_rough, "classic", 0.3, 0.8),
    VELVET("velvet", "Samt", R.drawable.texture_velvet, "classic", 0.12, 0.3);

    /** [girth] is the way around the model in mm, needed because the engine counts waves per round. */
    internal fun values(layerHeight: Double, girth: Double): Map<String, String> = buildMap {
        put("fuzzy_skin_mode", "displacement")
        put("fuzzy_skin_noise_type", noise)
        put("fuzzy_skin_thickness", depth.toString())
        put("fuzzy_skin_point_distance", pointDistance.toString())
        put("fuzzy_skin_scale", size.toString())
        put("fuzzy_skin_octaves", octaves.toString())
        put("fuzzy_skin_persistence", persistence.toString())
        if (this@SurfaceTexture == KNIT) {
            put("fuzzy_skin_ripples_per_layer", (girth / STITCH_WIDTH).roundToInt().coerceIn(15, 600).toString())
            put("fuzzy_skin_ripple_offset", "50%")
            put("fuzzy_skin_layers_between_ripple_offset", (STITCH_HEIGHT / layerHeight).roundToInt().coerceIn(1, 12).toString())
        }
    }

    companion object {
        private const val PREF = "surface_texture"
        private const val STITCH_WIDTH = 2.0
        private const val STITCH_HEIGHT = 0.8

        fun byId(id: String?): SurfaceTexture? = entries.firstOrNull { it.id == id }

        /** Null as long as the texture tool was never used; the print profile alone decides then. */
        var chosen: SurfaceTexture?
            get() = byId(Prefs.getPrefs()?.getString(PREF, null))
            set(value) {
                Prefs.getPrefs()?.edit()?.apply { if (value == null) remove(PREF) else putString(PREF, value.id) }?.apply()
            }

        /** A project with its own texture values keeps them. */
        fun projectOpened(process: Map<String, String>) {
            val own = process["fuzzy_skin"]
            if (own != null && own != DISABLED) chosen = null
        }

        /** Puts the chosen texture into the values for one slice; stored profiles stay as they are. */
        internal fun applyTo(config: ConfigObject, model: Model?) {
            val texture = chosen ?: return
            apply(texture, config, if (model == null) 0.0 else girth(model))
        }

        internal fun apply(texture: SurfaceTexture, config: ConfigObject, girth: Double) {
            val layer = config["layer_height"]?.toDoubleOrNull()?.takeIf { it > 0.01 } ?: 0.2
            texture.values(layer, girth).forEach(config::put)
            // The engine ignores painted textures completely while this option says "disabled".
            val area = config["fuzzy_skin"]
            if (area.isNullOrBlank() || area == DISABLED) config.put("fuzzy_skin", "none")
        }

        private fun girth(model: Model): Double = (0 until model.objectsCount).maxOfOrNull { index ->
            val min = Vec3d()
            val max = Vec3d()
            model.getBoundingBoxExact(index, min, max)
            PI * ((max.x - min.x) + (max.y - min.y)) / 2
        } ?: 0.0

        private const val DISABLED = "disabled_fuzzy"
    }
}
