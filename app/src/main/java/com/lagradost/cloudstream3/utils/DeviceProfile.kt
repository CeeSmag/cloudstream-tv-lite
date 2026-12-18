package com.lagradost.cloudstream3.utils

import android.app.ActivityManager
import android.content.Context
import androidx.core.content.getSystemService

/**
 * One place that decides how much memory the app may use (TASKS.md F111).
 * Computed once per process; every low-end default (player buffers, image cache, search concurrency) reads it.
 */
object DeviceProfile {
    private const val GIB = 1024L * 1024L * 1024L

    @Volatile
    private var cached: Profile? = null

    data class Profile(
        /** System says low RAM, or the device has about 2 GB of RAM or less. */
        val isLowRam: Boolean,
        /** Per-app heap limit in MB without largeHeap. */
        val memoryClassMb: Int,
        /** Total device RAM in bytes (0 if unknown). */
        val totalRamBytes: Long,
        val cpuCores: Int,
    )

    fun get(context: Context): Profile = cached ?: synchronized(this) {
        cached ?: compute(context.applicationContext ?: context).also { cached = it }
    }

    fun isLowRam(context: Context): Boolean = get(context).isLowRam

    private fun compute(context: Context): Profile {
        val am = context.getSystemService<ActivityManager>()
        val totalRam = try {
            ActivityManager.MemoryInfo().also { am?.getMemoryInfo(it) }.totalMem
        } catch (_: Throwable) {
            0L
        }
        val memoryClass = am?.memoryClass ?: 0
        val lowRam = am == null ||
                am.isLowRamDevice ||
                memoryClass in 1..192 ||
                totalRam in 1..(5 * GIB / 2) // about 2.5 GB, covers "2 GB" boxes
        return Profile(
            isLowRam = lowRam,
            memoryClassMb = memoryClass,
            totalRamBytes = totalRam,
            cpuCores = Runtime.getRuntime().availableProcessors(),
        )
    }
}
