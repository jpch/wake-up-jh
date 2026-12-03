package app.wakeupjh

import android.media.MediaCodec
import android.media.MediaFormat
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import com.pedro.encoder.video.FormatVideoEncoder
import com.pedro.encoder.video.GetVideoData
import com.pedro.encoder.video.VideoEncoder
import java.nio.ByteBuffer
import java.util.concurrent.Executor

/**
 * Hardware H.264 (MediaCodec via RootEncoder's VideoEncoder, surface input) fed by a CameraX
 * Preview use case on the same camera binding as motion analysis. Output goes only to [RtspServer].
 */
class StreamEncoder(private val server: RtspServer, private val executor: Executor) : GetVideoData {
    private val lock = Any()
    private var encoder: VideoEncoder? = null

    val surfaceProvider = Preview.SurfaceProvider { request -> provide(request) }

    private fun provide(request: SurfaceRequest) {
        val width = request.resolution.width and 1.inv()
        val height = request.resolution.height and 1.inv()
        val next = VideoEncoder(this)
        val prepared = try {
            next.prepareVideoEncoder(width, height, FPS, BITRATE, 0, KEY_FRAME_SECONDS, FormatVideoEncoder.SURFACE)
        } catch (_: RuntimeException) { false }
        val surface = next.inputSurface
        if (!prepared || surface == null) { request.willNotProvideSurface(); return }
        synchronized(lock) { encoder?.stop(); encoder = next }
        next.start()
        request.provideSurface(surface, executor) {
            synchronized(lock) { if (encoder === next) encoder = null }
            next.stop()
        }
    }

    fun requestKeyFrame() { synchronized(lock) { encoder?.takeIf { it.isRunning }?.requestKeyframe() } }

    fun stop() { synchronized(lock) { encoder?.stop(); encoder = null } }

    override fun onVideoInfo(sps: ByteBuffer, pps: ByteBuffer?, vps: ByteBuffer?) {
        if (pps == null) return
        server.setParameterSets(bytes(sps), bytes(pps))
    }

    override fun getVideoData(videoBuffer: ByteBuffer, info: MediaCodec.BufferInfo) {
        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0 || info.size <= 0) return
        val view = videoBuffer.duplicate()
        if (view.remaining() != info.size) { view.limit(info.offset + info.size); view.position(info.offset) }
        val data = ByteArray(view.remaining()).also { view.get(it) }
        server.sendAccessUnit(data, info.presentationTimeUs, info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0)
    }

    override fun onVideoFormat(mediaFormat: MediaFormat) = Unit

    private fun bytes(buffer: ByteBuffer): ByteArray { val view = buffer.duplicate(); view.rewind(); return ByteArray(view.remaining()).also { view.get(it) } }

    companion object {
        const val WIDTH = 1280
        const val HEIGHT = 720
        const val FPS = 15
        const val BITRATE = 2_000_000
        const val KEY_FRAME_SECONDS = 2
    }
}
