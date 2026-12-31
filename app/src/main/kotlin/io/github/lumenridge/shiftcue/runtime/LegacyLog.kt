package io.github.lumenridge.shiftcue.runtime

import android.content.Context

// v1.0.x stored complete Chinese lines. Only this adapter recognizes the old text;
// never translate or rewrite it. Service failures used to omit their category.
internal data class LegacyLog(private val original: String) : LogEntry {
    override val category = when {
        "异常" in original -> LogCategory.ERROR
        "调度 · " in original -> LogCategory.SCHEDULE
        "定位 · " in original -> LogCategory.LOCATION
        "定位" in original || "精确位置权限" in original -> LogCategory.ERROR
        else -> LogCategory.OTHER
    }

    override fun resolve(context: Context) = original
}
