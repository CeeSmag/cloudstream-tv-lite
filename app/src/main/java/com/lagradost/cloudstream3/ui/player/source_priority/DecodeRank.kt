package com.lagradost.cloudstream3.ui.player.source_priority

import android.content.Context
import android.hardware.display.DisplayManager
import android.media.MediaCodecInfo
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaCodecList
import android.os.Build
import android.util.Log
import android.view.Display
import com.lagradost.cloudstream3.CloudStreamApp
import com.lagradost.cloudstream3.utils.ExtractorLink

/**
 * TV lite (F121): puts sources this TV can decode ahead of the ones it can't. Used as the first
 * sort key in front of the official quality/source priority, so the player starts on a source
 * that works instead of failing through a list of 4K/10-bit/AV1 files first.
 *
 * The codec, bit depth and resolution are read from the source name ("WEB-DL H265 HDR 2160p",
 * "AV1 1080p", ...) and the link quality, and compared with the TV's hardware decoders and screen.
 * A source with nothing in its name to go on ranks as decodable.
 *
 * Rank 0: no known problem. 1: plays, but is wasteful or may show wrong colours (4K on a 1080p
 * screen, Dolby Vision without a Dolby Vision decoder). 2: the TV has no hardware decoder for it.
 */
object DecodeRank {
    private const val TAG = "DecodeRank"

    const val OK = 0
    const val RISKY = 1
    const val UNPLAYABLE = 2

    private enum class Codec(val mime: String) {
        H264("video/avc"), HEVC("video/hevc"), AV1("video/av01")
    }

    private class CodecSupport(val hardware: Boolean, val tenBit: Boolean, val uhd: Boolean)

    private class Device(
        val codecs: Map<Codec, CodecSupport>,
        val dolbyVision: Boolean,
        val screenHeight: Int,
    )

    private val av1Regex = Regex("""\bav1\b""")
    private val hevcRegex = Regex("""\b(h\.?265|hevc|x265)\b""")
    private val h264Regex = Regex("""\b(h\.?264|x264|avc)\b""")
    private val tenBitRegex = Regex("""\b(10\s?-?bits?|hdr(10\+?|10plus)?|dv|dovi|dolby\s?vision|hlg)\b""")
    private val dolbyVisionRegex = Regex("""\b(dv|dovi|dolby\s?vision)\b""")
    private val resolutionRegex = Regex("""\b(\d{3,4})p\b""")
    private val uhdRegex = Regex("""\b(4k|uhd)\b""")

    private val device: Device by lazy { readDevice() }

    /** Rank for a link; null (a local file) is always [OK]. */
    fun of(link: ExtractorLink?): Int {
        if (link == null) return OK
        return try {
            rank(link.name, link.quality)
        } catch (t: Throwable) {
            Log.e(TAG, "rank failed for ${link.name}", t)
            OK
        }
    }

    private fun rank(name: String, quality: Int): Int {
        val text = name.lowercase().replace('_', ' ')
        val codec = when {
            av1Regex.containsMatchIn(text) -> Codec.AV1
            hevcRegex.containsMatchIn(text) -> Codec.HEVC
            h264Regex.containsMatchIn(text) -> Codec.H264
            else -> null
        }
        val tenBit = tenBitRegex.containsMatchIn(text)
        val dolbyVision = dolbyVisionRegex.containsMatchIn(text)
        // The name wins over the link quality: some extractors give 2160 when they don't know
        val height = resolutionRegex.findAll(text).mapNotNull { it.groupValues[1].toIntOrNull() }
            .filter { it in 240..4320 }.maxOrNull()
            ?: if (uhdRegex.containsMatchIn(text)) 2160 else quality
        val uhd = height > 1440

        var rank = OK
        val support = device.codecs[codec ?: Codec.H264]
        if (codec != null && codec != Codec.H264) {
            if (support == null || !support.hardware) return UNPLAYABLE
            // 10-bit needs a 10-bit capable decoder (Dolby Vision files are 10-bit HEVC/AV1)
            if (tenBit && !support.tenBit) return UNPLAYABLE
        }
        if (uhd) {
            if (support != null && support.hardware && !support.uhd) return UNPLAYABLE
            if (device.screenHeight in 1 until 2160) rank = RISKY
        }
        if (dolbyVision && !device.dolbyVision) rank = RISKY
        return rank
    }

    private fun isHardware(info: MediaCodecInfo): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return info.isHardwareAccelerated && !info.isSoftwareOnly
        }
        val n = info.name.lowercase()
        return !(n.startsWith("omx.google.") || n.startsWith("c2.android.") ||
                n.startsWith("c2.google.") || !(n.startsWith("omx.") || n.startsWith("c2.")))
    }

    private val tenBitProfiles = mapOf(
        Codec.HEVC to setOf(
            CodecProfileLevel.HEVCProfileMain10,
            CodecProfileLevel.HEVCProfileMain10HDR10,
            CodecProfileLevel.HEVCProfileMain10HDR10Plus,
        ),
        // AV1ProfileMain10 / Main10HDR10 / Main10HDR10Plus (API 29 constants)
        Codec.AV1 to setOf(0x2, 0x1000, 0x2000),
    )

    private fun readDevice(): Device {
        val infos = try {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { !it.isEncoder }
        } catch (t: Throwable) {
            Log.e(TAG, "MediaCodecList failed", t)
            emptyList()
        }

        val codecs = Codec.entries.associateWith { codec ->
            val decoders = infos.filter { info ->
                info.supportedTypes.any { it.equals(codec.mime, ignoreCase = true) }
            }
            val hardware = decoders.filter { isHardware(it) }
            // With no hardware decoder, judge the software ones (they are what would be used)
            val used = hardware.ifEmpty { decoders }
            var tenBit = false
            var uhd = false
            for (info in used) {
                val caps = try {
                    info.getCapabilitiesForType(codec.mime)
                } catch (_: Throwable) {
                    continue
                }
                val profiles = tenBitProfiles[codec].orEmpty()
                if (caps.profileLevels.any { it.profile in profiles }) tenBit = true
                if (caps.videoCapabilities?.isSizeSupported(3840, 2160) == true) uhd = true
            }
            CodecSupport(hardware = hardware.isNotEmpty(), tenBit = tenBit, uhd = uhd)
        }

        val dolbyVision = infos.any { info ->
            isHardware(info) &&
                    info.supportedTypes.any { it.equals("video/dolby-vision", ignoreCase = true) }
        }

        val screenHeight = try {
            val context: Context? = CloudStreamApp.context
            val display = (context?.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager)
                ?.getDisplay(Display.DEFAULT_DISPLAY)
            display?.mode?.let { minOf(it.physicalWidth, it.physicalHeight) } ?: 0
        } catch (_: Throwable) {
            0
        }

        return Device(codecs, dolbyVision, screenHeight).also {
            Log.i(
                TAG,
                "decoders: " + codecs.entries.joinToString { (c, s) ->
                    "$c(hw=${s.hardware}, 10bit=${s.tenBit}, 4k=${s.uhd})"
                } + ", dolbyVision=$dolbyVision, screen=${screenHeight}p"
            )
        }
    }
}
