package ru.ytkab0bp.slicebeam.utils

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.google.gson.JsonParser

/** What a release is about, in the words of its maker, with an optional picture (a holiday greeting for example). */
internal data class UpdateNews(
    val version: String,
    val title: Map<String, String>,
    val text: Map<String, String>,
    val picture: Bitmap? = null,
) {
    fun title(language: String): String = pick(title, language)
    fun text(language: String): String = pick(text, language)

    private fun pick(texts: Map<String, String>, language: String) =
        texts[language] ?: texts["en"] ?: texts["de"].orEmpty()

    companion object {
        private const val MAX_TEXT = 3_000
        private const val MAX_EDGE = 1_600

        /** Null when the text is missing or belongs to another version. */
        fun parse(json: String, version: String): UpdateNews? {
            val root = JsonParser.parseString(json).asJsonObject
            if (root.get("version")?.asString != version) return null
            fun texts(key: String): Map<String, String> {
                val part = root.get(key)?.takeIf { it.isJsonObject }?.asJsonObject ?: return emptyMap()
                return part.entrySet().filter { it.value.isJsonPrimitive && it.value.asString.isNotBlank() }
                    .associate { it.key to it.value.asString.take(MAX_TEXT) }
            }
            val news = UpdateNews(version, texts("title"), texts("text"))
            return news.takeIf { it.title.isNotEmpty() || it.text.isNotEmpty() }
        }

        fun decode(bytes: ByteArray): Bitmap? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_EDGE) sample *= 2
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    }
}
