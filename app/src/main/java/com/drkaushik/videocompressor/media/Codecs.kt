package com.drkaushik.videocompressor.media

import android.media.MediaCodecInfo
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaCodecInfo.EncoderCapabilities
import android.media.MediaCodecList
import android.os.Build

data class EncoderInfo(
    val name: String,
    val mime: String,
    val hardware: Boolean,
    val software: Boolean,
    val vendor: Boolean,
    val modes: List<String>,      // CQ, VBR, CBR, CBR-FD
    val maxW: Int,
    val maxH: Int,
    val maxBitrate: Int,
    val tenBit: Boolean
) {
    val codecLabel get() = codecLabel(mime)
}

fun codecLabel(mime: String) = when (mime) {
    "video/avc" -> "H.264"
    "video/hevc" -> "H.265"
    "video/av01" -> "AV1"
    "video/x-vnd.on2.vp9" -> "VP9"
    "video/x-vnd.on2.vp8" -> "VP8"
    else -> mime
}

fun codecMime(codec: String) = when (codec) {
    "hevc" -> "video/hevc"
    "av1" -> "video/av01"
    else -> "video/avc"
}

object Codecs {
    val encoders: List<EncoderInfo> by lazy { detect() }

    fun forCodec(codec: String) = encoders.filter { it.mime == codecMime(codec) }
    fun has(codec: String) = forCodec(codec).isNotEmpty()
    fun hasHw(codec: String) = forCodec(codec).any { it.hardware }
    fun hasSw(codec: String) = forCodec(codec).any { it.software }

    /** Rate-control modes offered for a codec + encoder choice (only VBR/CBR, which Media3 can request). */
    fun modesFor(codec: String, encoder: String): List<String> {
        val list = forCodec(codec).filter { when (encoder) { "hw" -> it.hardware; "sw" -> it.software; else -> true } }
        val first = list.firstOrNull() ?: return listOf("VBR")
        return first.modes.filter { it == "VBR" || it == "CBR" }.ifEmpty { listOf("VBR") }
    }

    private fun detect(): List<EncoderInfo> {
        val out = ArrayList<EncoderInfo>()
        val wanted = setOf("video/avc", "video/hevc", "video/av01", "video/x-vnd.on2.vp9")
        for (info in MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos) {
            if (!info.isEncoder) continue
            for (type in info.supportedTypes) {
                if (type !in wanted) continue
                try {
                    val caps = info.getCapabilitiesForType(type)
                    val enc = caps.encoderCapabilities
                    val modes = ArrayList<String>()
                    if (enc.isBitrateModeSupported(EncoderCapabilities.BITRATE_MODE_CQ)) modes += "CQ"
                    if (enc.isBitrateModeSupported(EncoderCapabilities.BITRATE_MODE_VBR)) modes += "VBR"
                    if (enc.isBitrateModeSupported(EncoderCapabilities.BITRATE_MODE_CBR)) modes += "CBR"
                    if (Build.VERSION.SDK_INT >= 31 && enc.isBitrateModeSupported(EncoderCapabilities.BITRATE_MODE_CBR_FD)) modes += "CBR-FD"
                    val v = caps.videoCapabilities
                    val tenBit = caps.profileLevels.any {
                        it.profile == CodecProfileLevel.HEVCProfileMain10 || it.profile == CodecProfileLevel.HEVCProfileMain10HDR10 ||
                            it.profile == CodecProfileLevel.AV1ProfileMain10
                    }
                    out += EncoderInfo(
                        name = info.name, mime = type,
                        hardware = info.isHardwareAccelerated, software = info.isSoftwareOnly, vendor = info.isVendor,
                        modes = modes,
                        maxW = v?.supportedWidths?.upper ?: 0, maxH = v?.supportedHeights?.upper ?: 0,
                        maxBitrate = v?.bitrateRange?.upper ?: 0, tenBit = tenBit
                    )
                } catch (_: Exception) {}
            }
        }
        return out.sortedWith(compareBy({ it.mime }, { !it.hardware }))
    }

    @Suppress("unused") private fun isHw(i: MediaCodecInfo) = i.isHardwareAccelerated
}
