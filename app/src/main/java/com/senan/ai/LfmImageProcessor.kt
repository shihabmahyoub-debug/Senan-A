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
    val tiles: List<Bitmap>,
    val thumbnail: Bitmap?,
    val numRows: Int,
    val numCols: Int,
    val imageData: List<FloatArray>,
    val thumbnailData: FloatArray?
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

    val tiles: List<Bitmap>
    val thumbnail: Bitmap?
    val numRows: Int
    val numCols: Int

    if (isImageTooLarge(bitmap.height, bitmap.width)) {

        val result = highResPreprocessor(bitmap)

        tiles = result.first
        numRows = result.second
        numCols = result.third

        thumbnail = createLfmThumbnail(bitmap)

    } else {

        val resized = createLfmThumbnail(bitmap)

        tiles = listOf(resized)
        thumbnail = null
        numRows = 1
        numCols = 1
    }

    val imageData = tiles.map { tile ->
        toTensor(tile)
    }

    val thumbnailData = thumbnail?.let { image ->
        toTensor(image)
    }

    return ProcessedImage(
        tiles = tiles,
        thumbnail = thumbnail,
        numRows = numRows,
        numCols = numCols,
        imageData = imageData,
        thumbnailData = thumbnailData
    )
}



private fun roundByFactor(
    number: Double,
    factor: Int
): Int {
    return (number / factor).roundToInt() * factor
}


fun smartResize(
    height: Int,
    width: Int
): Pair<Int, Int> {

    require(height > 0 && width > 0)

    val factor = PATCH_SIZE * 2

    val minPixels =
        64L * PATCH_SIZE * PATCH_SIZE * 4

    val maxPixels =
        MAX_IMAGE_TOKENS.toLong() * PATCH_SIZE * PATCH_SIZE * 4

    var newHeight = maxOf(
        factor,
        roundByFactor(height.toDouble(), factor)
    )

    var newWidth = maxOf(
        factor,
        roundByFactor(width.toDouble(), factor)
    )

    if (newHeight.toLong() * newWidth > maxPixels) {

        val beta = kotlin.math.sqrt(
            height.toDouble() * width / maxPixels
        )

        newHeight = (
            kotlin.math.floor(
                height / beta / factor
            ) * factor
        ).toInt()

        newWidth = (
            kotlin.math.floor(
                width / beta / factor
            ) * factor
        ).toInt()

    } else if (newHeight.toLong() * newWidth < minPixels) {

        val beta = kotlin.math.sqrt(
            minPixels.toDouble() /
                (height.toDouble() * width)
        )

        newHeight = (
            kotlin.math.ceil(
                height * beta / factor
            ) * factor
        ).toInt()

        newWidth = (
            kotlin.math.ceil(
                width * beta / factor
            ) * factor
        ).toInt()
    }

    return Pair(newWidth, newHeight)
}



fun isImageTooLarge(
    height: Int,
    width: Int
): Boolean {

    val factor = PATCH_SIZE * 2

    val adjustedHeight = maxOf(
        PATCH_SIZE,
        roundByFactor(height.toDouble(), factor)
    )

    val adjustedWidth = maxOf(
        PATCH_SIZE,
        roundByFactor(width.toDouble(), factor)
    )

    val maxPixels =
        MAX_IMAGE_TOKENS.toDouble() *
        PATCH_SIZE *
        PATCH_SIZE *
        4 *
        2.0

    return adjustedHeight.toDouble() *
        adjustedWidth > maxPixels
}

private data class GridSize(
    val width: Int,
    val height: Int
)

private fun selectBestGrid(width: Int, height: Int): GridSize {
    val candidates = mutableListOf<GridSize>()

    for (n in 2..MAX_TILES) {
        for (w in 1..n) {
            for (h in 1..n) {
                if (w * h in 2..MAX_TILES) {
                    candidates.add(GridSize(w, h))
                }
            }
        }
    }

    val sortedCandidates = candidates
        .distinct()
        .sortedBy { it.width * it.height }

    if (sortedCandidates.isEmpty()) {
        return GridSize(1, 1)
    }

    val aspectRatio = width.toDouble() / height.toDouble()
    val originalArea = width.toDouble() * height.toDouble()

    var bestGrid = GridSize(1, 1)
    var bestDiff = Double.POSITIVE_INFINITY

    for (grid in sortedCandidates) {
        val targetRatio =
            grid.width.toDouble() / grid.height.toDouble()

        val diff = kotlin.math.abs(aspectRatio - targetRatio)

        if (diff < bestDiff) {
            bestDiff = diff
            bestGrid = grid
        } else if (diff == bestDiff) {
            val targetArea =
                IMAGE_SIZE.toDouble() *
                IMAGE_SIZE.toDouble() *
                grid.width.toDouble() *
                grid.height.toDouble()

            if (originalArea > 0.5 * targetArea) {
                bestGrid = grid
            }
        }
    }

    return bestGrid
}
private fun splitIntoTiles(bitmap: Bitmap): List<Bitmap> {

    val grid = selectBestGrid(
        bitmap.width,
        bitmap.height
    )

    val targetWidth = IMAGE_SIZE * grid.width
    val targetHeight = IMAGE_SIZE * grid.height

    val resized = Bitmap.createScaledBitmap(
        bitmap,
        targetWidth,
        targetHeight,
        true
    )

    val tiles = mutableListOf<Bitmap>()

    for (row in 0 until grid.height) {
        for (column in 0 until grid.width) {

            val left = column * IMAGE_SIZE
            val top = row * IMAGE_SIZE

            val tile = Bitmap.createBitmap(
                resized,
                left,
                top,
                IMAGE_SIZE,
                IMAGE_SIZE
            )

            tiles.add(tile)
        }
    }

    return tiles
}
private fun createLfmThumbnail(bitmap: Bitmap): Bitmap {

    val (newWidth, newHeight) = smartResize(
        bitmap.height,
        bitmap.width
    )

    return Bitmap.createScaledBitmap(
        bitmap,
        newWidth,
        newHeight,
        true
    )
}


private fun highResPreprocessor(
    bitmap: Bitmap
): Triple<List<Bitmap>, Int, Int> {

    val grid = selectBestGrid(
        bitmap.width,
        bitmap.height
    )

    val targetWidth = IMAGE_SIZE * grid.width
    val targetHeight = IMAGE_SIZE * grid.height

    val resized = Bitmap.createScaledBitmap(
        bitmap,
        targetWidth,
        targetHeight,
        true
    )

    val patches = mutableListOf<Bitmap>()

    try {
        for (row in 0 until grid.height) {
            for (col in 0 until grid.width) {

                val left = col * IMAGE_SIZE
                val top = row * IMAGE_SIZE

                val patch = Bitmap.createBitmap(
                    resized,
                    left,
                    top,
                    IMAGE_SIZE,
                    IMAGE_SIZE
                )

                patches.add(patch)
            }
        }
    } finally {
        if (resized !== bitmap && !resized.isRecycled) {
            resized.recycle()
        }
    }

    return Triple(
        patches,
        grid.height,
        grid.width
    )
}


fun buildImageTokenSequence(
    tiles: List<Bitmap>,
    numRows: Int,
    numCols: Int,
    thumbnail: Bitmap?
): List<String> {

    require(tiles.size == numRows * numCols) {
        "عدد Tiles لا يطابق عدد الصفوف والأعمدة"
    }

    val tokens = mutableListOf<String>()

    tokens.add("<|image_start|>")

    var tileIndex = 0

    for (row in 0 until numRows) {
        for (col in 0 until numCols) {

            val tile = tiles[tileIndex++]

            tokens.add(
                "<|img_row_${row + 1}_col_${col + 1}|>"
            )

            val tokenCount = getImageTokenCount(
                tile.width,
                tile.height
            )

            repeat(tokenCount) {
                tokens.add("<image>")
            }
        }
    }

    if (thumbnail != null) {

        tokens.add("<|img_thumbnail|>")

        val thumbnailTokenCount = getImageTokenCount(
            thumbnail.width,
            thumbnail.height
        )

        repeat(thumbnailTokenCount) {
            tokens.add("<image>")
        }
    }

    tokens.add("<|image_end|>")

    return tokens
}

private fun getImageTokenCount(
    width: Int,
    height: Int
): Int {

    val factor = PATCH_SIZE * 2

    require(width > 0 && height > 0)

    require(width % factor == 0 && height % factor == 0) {
        "أبعاد الصورة ليست من مضاعفات $factor"
    }

    return (width / factor) * (height / factor)
}


}



