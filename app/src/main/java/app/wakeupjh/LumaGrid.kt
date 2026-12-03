package app.wakeupjh

import androidx.camera.core.ImageProxy

/** 32×24 luma samples from the Y plane; the frame itself is never copied or kept. */
object LumaGrid {
    const val COLUMNS = 32
    const val ROWS = 24
    fun sample(image: ImageProxy): ByteArray {
        val plane = image.planes[0]
        val buffer = plane.buffer
        val origin = buffer.position()
        val frame = ByteArray(COLUMNS * ROWS)
        for (y in 0 until ROWS) for (x in 0 until COLUMNS) {
            val row = y * image.height / ROWS
            val col = x * image.width / COLUMNS
            frame[y * COLUMNS + x] = buffer.get(origin + row * plane.rowStride + col * plane.pixelStride)
        }
        return frame
    }
}
