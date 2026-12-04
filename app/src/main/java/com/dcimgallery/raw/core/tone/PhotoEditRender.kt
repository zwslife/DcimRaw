package com.dcimgallery.raw.core.tone

import android.graphics.Bitmap
import com.dcimgallery.raw.core.geometry.PhotoGeometryRenderer
import com.dcimgallery.raw.core.raw.RawDecoder

internal val PhotoEdits.hasVisibleChanges: Boolean
    get() = !geometry.isIdentity || hasColorChanges

internal val PhotoEdits.hasColorChanges: Boolean
    get() = !tone.isNeutral || masks.any { it.enabled && !it.tone.isNeutral } || filter.hasEffect

/** The caller owns the returned bitmap when it differs from source. */
internal fun PhotoEdits.render(source: Bitmap, luts: CubeLuts): Bitmap {
    if (!hasColorChanges) return PhotoGeometryRenderer.render(source, geometry)
    val data = tone.toRenderData()
    val colored = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
    var result: Bitmap? = null
    try {
        check(RawDecoder.renderToneFull(source, data.matrix, data.lut, data.hsl, data.effects, colored) &&
            MaskRenderCache().apply(colored, masks)) { "调色渲染失败" }
        check(luts.apply(colored, filter)) { "滤镜渲染失败" }
        return PhotoGeometryRenderer.render(colored, geometry).also { result = it }
    } finally {
        if (result !== colored) colored.recycle()
    }
}
