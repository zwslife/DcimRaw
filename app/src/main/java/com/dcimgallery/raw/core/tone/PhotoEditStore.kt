package com.dcimgallery.raw.core.tone

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import com.dcimgallery.raw.core.frame.DefaultPhotoFrameWidthScale
import com.dcimgallery.raw.core.frame.PhotoFrameCaptionMode
import com.dcimgallery.raw.core.frame.PhotoFrameSelection
import com.dcimgallery.raw.core.geometry.CropRect
import com.dcimgallery.raw.core.geometry.PhotoGeometry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 非破坏性编辑保存在应用私有目录，原始 CR3 不会被修改。 */
class PhotoEditStore(context: Context) {
    private val directory = File(context.filesDir, "photo-edits").apply { mkdirs() }
    private val thumbnailPrefs = context.getSharedPreferences("photo-thumbnail-revisions", Context.MODE_PRIVATE)
    private val _thumbnailRevisions = MutableStateFlow(thumbnailPrefs.all.mapNotNull { (uri, value) ->
        (value as? Long)?.let { uri to it }
    }.toMap())
    internal val thumbnailRevisions = _thumbnailRevisions.asStateFlow()
    private val copyPrefs = context.getSharedPreferences("photo-edit-copies", Context.MODE_PRIVATE)

    internal fun publishedCopy(uri: String): String? {
        val record = copyPrefs.getString(uri, null) ?: return null
        return record.substringAfter('|').takeIf {
            record.substringBefore('|').toLongOrNull() == _thumbnailRevisions.value[uri]
        }
    }

    internal fun markPublishedCopy(uri: String, copyUri: String) {
        copyPrefs.edit().putString(uri, "${_thumbnailRevisions.value[uri]}|$copyUri").apply()
    }

    @Synchronized
    internal fun clearAfterOverwrite(uri: String) {
        file(uri).delete()
        copyPrefs.edit().remove(uri).apply()
        refreshThumbnail(uri)
    }

    @Synchronized
    internal fun refreshThumbnail(uri: String) {
        val next = maxOf(System.currentTimeMillis(), (_thumbnailRevisions.value[uri] ?: 0L) + 1)
        thumbnailPrefs.edit().putLong(uri, next).apply()
        _thumbnailRevisions.value += (uri to next)
    }
    private fun file(uri: String): AtomicFile {
        val hex = "0123456789abcdef"
        val key = MessageDigest.getInstance("SHA-256").digest(uri.toByteArray())
        val name = buildString(69) {
            key.forEach { byte ->
                append(hex[(byte.toInt() and 255) ushr 4])
                append(hex[byte.toInt() and 15])
            }
            append(".json")
        }
        return AtomicFile(File(directory, name))
    }

    @Synchronized
    fun load(uri: String): PhotoEdits? = runCatching {
        val target = file(uri)
        if (!target.baseFile.isFile && !File(directory, target.baseFile.name + ".bak").isFile) return null
        val root = JSONObject(target.readFully().toString(Charsets.UTF_8))
        val masks = root.optJSONArray("masks") ?: JSONArray()
        PhotoEdits(readTone(root.getJSONObject("tone")), List(masks.length()) { i ->
            val mask = masks.getJSONObject(i)
            val parts = mask.getJSONArray("parts")
            MaskLayer(id = mask.getString("id"), name = mask.getString("name"),
                inverted = mask.optBoolean("inverted"), enabled = mask.optBoolean("enabled", true),
                tone = readTone(mask.getJSONObject("tone")), components = List(parts.length()) { j ->
                    val part = parts.getJSONObject(j)
                    val points = part.getJSONArray("points")
                    MaskComponent(tool = MaskTool.valueOf(part.getString("tool")),
                        points = List(points.length()) { k ->
                            val point = points.getJSONArray(k)
                            MaskPoint(point.getDouble(0).toFloat(), point.getDouble(1).toFloat())
                        }, subtract = part.optBoolean("subtract"), radius = part.getDouble("radius").toFloat(),
                        feather = part.getDouble("feather").toFloat(), opacity = part.getDouble("opacity").toFloat(),
                        rotation = part.optDouble("rotation", 0.0).toFloat(),
                        strokeStarts = part.optJSONArray("strokeStarts")?.let { starts ->
                            List(starts.length()) { starts.getInt(it) }.filter { it in 1 until points.length() }
                        }.orEmpty())
                })
        }, root.optJSONObject("geometry")?.let { geometry ->
            val crop = geometry.optJSONObject("crop")
            PhotoGeometry(geometry.optInt("quarterTurns"), geometry.optDouble("straighten", 0.0).toFloat(),
                if (crop == null) CropRect() else CropRect(crop.optDouble("left", 0.0).toFloat(),
                    crop.optDouble("top", 0.0).toFloat(), crop.optDouble("right", 1.0).toFloat(),
                    crop.optDouble("bottom", 1.0).toFloat())).normalized()
        } ?: PhotoGeometry(), root.optJSONObject("filter")?.let { filter ->
            filter.optString("id").takeIf { it.isNotBlank() }?.let { id ->
                FilterSelection(id, filter.optInt("strength", DefaultFilterStrength).coerceIn(0, 100))
            }
        }, root.optJSONObject("frame")?.let { frame ->
            frame.optString("id").takeIf { it.isNotBlank() }?.let { id ->
                PhotoFrameSelection(
                    id = id,
                    widthScale = frame.optDouble("widthScale", DefaultPhotoFrameWidthScale.toDouble()).toFloat(),
                    captionMode = PhotoFrameCaptionMode.fromId(frame.optString("captionMode", "full")),
                ).normalized()
            }
        })
    }.getOrNull()

    @Synchronized
    fun save(uri: String, edits: PhotoEdits) {
        val previous = load(uri)
        if (edits == (previous ?: PhotoEdits())) return
        if (edits == PhotoEdits()) {
            file(uri).delete()
            refreshThumbnail(uri)
            return
        }
        val root = JSONObject().put("version", 7).put("tone", toneJson(edits.tone))
        edits.filter?.let { filter ->
            root.put("filter", JSONObject().put("id", filter.id).put("strength", filter.strength))
        }
        edits.frame?.let { frame ->
            val norm = frame.normalized()
            root.put(
                "frame",
                JSONObject()
                    .put("id", norm.id)
                    .put("widthScale", norm.widthScale.toDouble())
                    .put("captionMode", norm.captionMode.id),
            )
        }
        val geometry = edits.geometry.normalized()
        root.put("geometry", JSONObject().put("quarterTurns", geometry.quarterTurns)
            .put("straighten", geometry.straighten.toDouble()).put("crop", JSONObject()
                .put("left", geometry.crop.left.toDouble()).put("top", geometry.crop.top.toDouble())
                .put("right", geometry.crop.right.toDouble()).put("bottom", geometry.crop.bottom.toDouble())))
        root.put("masks", JSONArray().apply {
            edits.masks.forEach { mask -> put(JSONObject().put("id", mask.id).put("name", mask.name)
                .put("inverted", mask.inverted).put("enabled", mask.enabled).put("tone", toneJson(mask.tone))
                .put("parts", JSONArray().apply {
                    mask.components.forEach { part -> put(JSONObject().put("tool", part.tool.name)
                        .put("subtract", part.subtract).put("radius", part.radius.toDouble())
                        .put("feather", part.feather.toDouble()).put("opacity", part.opacity.toDouble())
                        .put("rotation", part.rotation.toDouble())
                        .put("strokeStarts", JSONArray(part.strokeStarts))
                        .put("points", JSONArray().apply {
                            part.points.forEach { p -> put(JSONArray().put(p.x.toDouble()).put(p.y.toDouble())) }
                        })) }
                })) }
        })
        val target = file(uri)
        val stream = target.startWrite()
        try {
            stream.write(root.toString().toByteArray(Charsets.UTF_8))
            target.finishWrite(stream)
        } catch (error: Throwable) {
            target.failWrite(stream)
            throw error
        }
        if (edits.hasVisibleChanges || previous?.hasVisibleChanges == true) refreshThumbnail(uri)
    }

    @Synchronized
    fun delete(uri: String) {
        file(uri).delete()
        copyPrefs.edit().remove(uri).apply()
        thumbnailPrefs.edit().remove(uri).apply()
        _thumbnailRevisions.value -= uri
    }

    private fun toneJson(t: ToneParams) = JSONObject().apply {
        put("exposure", t.exposure.toDouble()); put("contrast", t.contrast.toDouble())
        put("temperature", t.temperature.toDouble()); put("tint", t.tint.toDouble())
        put("saturation", t.saturation.toDouble()); put("highlights", t.highlights.toDouble())
        put("shadows", t.shadows.toDouble()); put("whites", t.whites.toDouble()); put("blacks", t.blacks.toDouble())
        put("hsl", JSONArray().apply { t.hsl.forEach { put(JSONArray().put(it.hue.toDouble()).put(it.sat.toDouble()).put(it.lum.toDouble())) } })
        put("effects", JSONArray().apply { t.effectsArray().forEach { put(it.toDouble()) } })
        put("curves", JSONArray().apply {
            t.curves.forEach { curve -> put(JSONArray().apply {
                curve.normalized().points.forEach { put(JSONArray().put(it.x.toDouble()).put(it.y.toDouble())) }
            }) }
        })
    }

    private fun readTone(t: JSONObject): ToneParams {
        fun f(key: String) = t.optDouble(key, 0.0).toFloat()
        val hsl = t.optJSONArray("hsl")
        val base = ToneParams(f("exposure"), f("contrast"), f("temperature"), f("tint"), f("saturation"),
            f("highlights"), f("shadows"), f("whites"), f("blacks"), List(ToneParams.HSL_COUNT) { i ->
                val a = hsl?.optJSONArray(i)
                HslAdjust(a?.optDouble(0, 0.0)?.toFloat() ?: 0f,
                    a?.optDouble(1, 0.0)?.toFloat() ?: 0f, a?.optDouble(2, 0.0)?.toFloat() ?: 0f)
            })
        val curves = t.optJSONArray("curves")
        return base.copy(curves = List(4) { channel ->
            val points = curves?.optJSONArray(channel)
            ToneCurve(List(points?.length() ?: 0) { index ->
                val point = points?.optJSONArray(index)
                CurvePoint(point?.optDouble(0, Double.NaN)?.toFloat() ?: Float.NaN,
                    point?.optDouble(1, Double.NaN)?.toFloat() ?: Float.NaN)
            }).normalized()
        }).withEffects(t.optJSONArray("effects")?.let { values ->
            val defaults = ToneParams().effectsArray()
            FloatArray(ToneParams.EFFECT_COUNT) { values.optDouble(it, defaults[it].toDouble()).toFloat() }
        } ?: ToneParams().effectsArray())
    }
}
