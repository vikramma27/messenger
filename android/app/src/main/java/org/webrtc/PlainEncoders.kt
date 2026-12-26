package org.webrtc

import android.media.MediaCodecList

/**
 * Android's own encoder, for a phone that names no chip for this kind of picture (every virtual phone). It is WebRTC's own class for
 * encoders, only told which one to take; that class can be reached from this package alone.
 */
object PlainEncoders {
    fun make(info: VideoCodecInfo, context: EglBase.Context?): VideoEncoder? {
        val type = runCatching { VideoCodecMimeType.valueOf(info.name) }.getOrNull() ?: return null
        val mime = type.mimeType()
        val c = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.firstOrNull { x -> x.isEncoder && x.supportedTypes.any { it.equals(mime, true) } } ?: return null
        val can = c.getCapabilitiesForType(mime)
        val plain = MediaCodecUtils.selectColorFormat(MediaCodecUtils.ENCODER_COLOR_FORMATS, can) ?: return null
        val surface = MediaCodecUtils.selectColorFormat(MediaCodecUtils.TEXTURE_COLOR_FORMATS, can)
        return HardwareVideoEncoder(MediaCodecWrapperFactoryImpl(), c.name, type, surface, plain, info.params, KEY_EVERY_S, 0, BaseBitrateAdjuster(), context as? EglBase14.Context)
    }

    private const val KEY_EVERY_S = 3600
}
