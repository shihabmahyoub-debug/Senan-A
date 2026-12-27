package com.senan.ai

import android.graphics.Bitmap
import kotlin.math.roundToInt

class LfmImageProcessor {

    companion object {
        const val IMAGE_SIZE = 512
        const val PATCH_SIZE = 16
        const val MAX_TILES = 10
        const val MAX_IMAGE_TOKENS = 256

        const val IMAGE_MEAN = 0.5f
        const val IMAGE_STD = 0.5f
    }

    data class ProcessedImage(
        val bitmap: Bitmap,
        val width: Int,
        val height: Int,
        val imageData: FloatArray
    )

    private fun normalize(value: Int): Float {
        val scaled = value / 255f
        return (scaled - IMAGE_MEAN) / IMAGE_STD
    }

    private fun toTensor(bitmap: Bitmap): FloatArray {
        val width = bitmap.width
        val height = bitmap.height

        val pixels = IntArray(width * height)

        bitmap.getPixels(
            pixels,
            0,
            width,
            0,
            0,
            width,
            height
        )

        val planeSize = width * height
        val output = FloatArray(planeSize * 3)

        for (i in pixels.indices) {
            val pixel = pixels[i]

            output[i] = normalize((pixel shr 16) and 0xFF)

            output[planeSize + i] =
                normalize((pixel shr 8) and 0xFF)

            output[planeSize * 2 + i] =
                normalize(pixel and 0xFF)
        }

        return output
    }

    fun process(bitmap: Bitmap): ProcessedImage {
        val resized = Bitmap.createScaledBitmap(
            bitmap,
            IMAGE_SIZE,
            IMAGE_SIZE,
            true
        )

        return ProcessedImage(
            bitmap = resized,
            width = IMAGE_SIZE,
            height = IMAGE_SIZE,
            imageData = toTensor(resized)
        )
    }
}
