package com.trackin.app

import android.os.Build
import android.os.PerformanceHintManager
import android.os.Process

/** Tells Android how long this thread's work took against its deadline, so clocks rise before a frame is missed, not after. */
class PerfHint(private val targetNs: Long) {
    private var s: Any? = null

    init {
        if (Build.VERSION.SDK_INT >= 31) s = runCatching {
            app?.getSystemService(PerformanceHintManager::class.java)?.createHintSession(intArrayOf(Process.myTid()), targetNs)
        }.getOrNull()
    }

    fun report(ns: Long) { if (Build.VERSION.SDK_INT >= 31 && ns > 0) runCatching { (s as? PerformanceHintManager.Session)?.reportActualWorkDuration(ns) } }
    fun close() { if (Build.VERSION.SDK_INT >= 31) runCatching { (s as? PerformanceHintManager.Session)?.close() }; s = null }

    companion object { @Volatile var app: android.content.Context? = null }
}
