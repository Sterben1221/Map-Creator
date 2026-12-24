package com.mapcreator.render2d

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.mapcreator.core.Image
import com.mapcreator.core.ImageCodec
import com.mapcreator.core.ImageDecoder

fun Image.toBitmap(): Bitmap = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)

/** Lee JPG (y cualquier otro formato que soporte Android), reduciendo durante la lectura si supera maxSide. */
class AndroidImageDecoder(private val maxSide: Int = 1024) : ImageDecoder {
    override fun decode(bytes: ByteArray): Image? {
        val o = BitmapFactory.Options(); o.inJustDecodeBounds = true; BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        if (o.outWidth <= 0 || o.outHeight <= 0) return null
        var s = 1; while (maxOf(o.outWidth, o.outHeight) / s > maxSide) s *= 2
        o.inJustDecodeBounds = false; o.inSampleSize = s; o.inPremultiplied = false; o.inPreferredConfig = Bitmap.Config.ARGB_8888; o.inScaled = false
        val b = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o) ?: return null
        if (b.width > ImageCodec.MAX_SIDE || b.height > ImageCodec.MAX_SIDE) return null
        val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        return Image(b.width, b.height, px).also { b.recycle() }
    }
}
