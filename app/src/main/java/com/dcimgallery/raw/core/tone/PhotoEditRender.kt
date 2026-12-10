package com.dcimgallery.raw.core.tone

import android.graphics.Bitmap
import com.dcimgallery.raw.core.frame.PhotoFrameAssets
import com.dcimgallery.raw.core.frame.PhotoFrameExif
import com.dcimgallery.raw.core.frame.PhotoFrameRenderer
import com.dcimgallery.raw.core.frame.hasEffect
import com.dcimgallery.raw.core.geometry.PhotoGeometryRenderer
import com.dcimgallery.raw.core.raw.RawDecoder

internal val PhotoEdits.hasVisibleChanges: Boolean
    get() = !geometry.isIdentity || hasColorChanges || frame.hasEffect

internal val PhotoEdits.hasColorChanges: Boolean
    get() = !tone.isNeutral || masks.any { it.enabled && !it.tone.isNeutral } || filter.hasEffect

/** The caller owns the returned bitmap when it differs from source. */
internal fun PhotoEdits.render(
    source: Bitmap,
    luts: CubeLuts,
    frameAssets: PhotoFrameAssets? = null,
    frameExif: PhotoFrameExif? = null,
    includeFrame: Boolean = true,
): Bitmap {
    val applyFrame = includeFrame && frame.hasEffect
    if (!hasColorChanges) {
        val geom = PhotoGeometryRenderer.render(source, geometry)
        if (!applyFrame) return geom
        return try {
            PhotoFrameRenderer.renderBitmap(geom, frame, frameExif, frameAssets).also { framed ->
                if (framed !== geom && geom !== source) geom.recycle()
            }
        } catch (e: Throwable) {
            if (geom !== source) geom.recycle()
            throw e
        }
    }
    val data = tone.toRenderData()
    val colored = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
    var geom: Bitmap? = null
    var result: Bitmap? = null
    try {
        check(RawDecoder.renderToneFull(source, data.matrix, data.lut, data.hsl, data.effects, colored) &&
            MaskRenderCache().apply(colored, masks)) { "调色渲染失败" }
        check(luts.apply(colored, filter)) { "滤镜渲染失败" }
        geom = PhotoGeometryRenderer.render(colored, geometry)
        result = if (applyFrame) {
            PhotoFrameRenderer.renderBitmap(geom, frame, frameExif, frameAssets)
        } else {
            geom
        }
        return result
    } finally {
        if (geom != null && geom !== colored && geom !== result) geom.recycle()
        if (result !== colored) colored.recycle()
    }
}
