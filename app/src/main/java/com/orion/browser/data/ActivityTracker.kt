package com.orion.browser.data

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Tracks daily user activeness (launches, searches, page visits, game runs)
 * to power the GitHub-style contribution heatmap panel on Orion's homepage.
 */
class ActivityTracker(context: Context) {

    data class ActivitySnapshot(
        val dailyCounts: IntArray, // oldest -> newest (today is last element)
        val todayCount: Int,
        val totalPeriodCount: Int,
        val currentStreak: Int
    )

    private val appContext = context.applicationContext
    private val activityFile = File(appContext.filesDir, "user_activity.json")

    companion object {
        private const val MAX_STORED_DAYS = 180
        private val lock = Any()
        private val ioExecutor = Executors.newSingleThreadExecutor()

        @Volatile
        private var cachedMap: MutableMap<String, Int>? = null

        private fun formatDayKey(cal: Calendar): String {
            val year = cal.get(Calendar.YEAR)
            val month = cal.get(Calendar.MONTH) + 1
            val day = cal.get(Calendar.DAY_OF_MONTH)
            return String.format(Locale.US, "%04d-%02d-%02d", year, month, day)
        }
    }

    fun recordActivity(points: Int = 1) {
        if (points <= 0) return
        val todayKey = formatDayKey(Calendar.getInstance())
        val snapshotToSave: Map<String, Int>

        synchronized(lock) {
            val map = getOrLoadMapLocked()
            map[todayKey] = (map[todayKey] ?: 0) + points
            if (map.size > MAX_STORED_DAYS) {
                val sortedKeys = map.keys.sorted()
                val excess = map.size - MAX_STORED_DAYS
                for (i in 0 until excess) {
                    map.remove(sortedKeys[i])
                }
            }
            snapshotToSave = HashMap(map)
        }

        ioExecutor.execute { saveToDisk(snapshotToSave) }
    }

    fun getSnapshot(days: Int = 119): ActivitySnapshot {
        val map: Map<String, Int>
        synchronized(lock) {
            map = HashMap(getOrLoadMapLocked())
        }

        val counts = IntArray(days)
        val cal = Calendar.getInstance()
        cal.add(Calendar.DAY_OF_YEAR, -(days - 1))

        var total = 0
        for (i in 0 until days) {
            val key = formatDayKey(cal)
            val count = map[key] ?: 0
            counts[i] = count
            total += count
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }

        val todayCount = counts.lastOrNull() ?: 0

        // Compute current consecutive active days streak ending today (or yesterday)
        var streak = 0
        var idx = counts.lastIndex
        if (idx >= 0 && counts[idx] == 0 && idx - 1 >= 0 && counts[idx - 1] > 0) {
            idx--
        }
        while (idx >= 0 && counts[idx] > 0) {
            streak++
            idx--
        }

        return ActivitySnapshot(
            dailyCounts = counts,
            todayCount = todayCount,
            totalPeriodCount = total,
            currentStreak = streak
        )
    }

    private fun getOrLoadMapLocked(): MutableMap<String, Int> {
        cachedMap?.let { return it }
        val loaded = mutableMapOf<String, Int>()
        if (activityFile.exists()) {
            try {
                val obj = JSONObject(activityFile.readText())
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    loaded[k] = obj.optInt(k, 0)
                }
            } catch (_: Exception) {
            }
        }
        cachedMap = loaded
        return loaded
    }

    private fun saveToDisk(map: Map<String, Int>) {
        try {
            val obj = JSONObject()
            for ((k, v) in map) {
                obj.put(k, v)
            }
            activityFile.writeText(obj.toString())
        } catch (_: Exception) {
        }
    }
}
