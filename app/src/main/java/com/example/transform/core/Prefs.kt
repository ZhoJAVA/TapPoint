package com.example.transform.core

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Point
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** One click point profile. Each profile gets its own numbered floating button. */
data class TapTarget(
    val id: String,
    val x: Int,
    val y: Int,
    val count: Int,
    val intervalMs: Int,
    val screenWidth: Int,
    val screenHeight: Int,
    val label: String = "",
)

object Prefs {
    private const val FILE_NAME = "tap_prefs"

    const val KEY_TARGETS = "targets_json"
    const val KEY_RUNNING = "running"
    const val KEY_FLOATING_ENABLED = "floating_enabled"

    // Keys from the previous single-target version, used once for migration.
    private const val LEGACY_TARGET_X = "target_x"
    private const val LEGACY_TARGET_Y = "target_y"
    private const val LEGACY_TARGET_WIDTH = "target_width"
    private const val LEGACY_TARGET_HEIGHT = "target_height"
    private const val LEGACY_CLICK_COUNT = "click_count"
    private const val LEGACY_INTERVAL_MS = "interval_ms"
    private const val LEGACY_BUBBLE_X = "bubble_x"
    private const val LEGACY_BUBBLE_Y = "bubble_y"
    private const val LEGACY_FIRST_TARGET_ID = "t1"

    const val DEFAULT_INTERVAL_MS = 100
    const val MIN_INTERVAL_MS = 20
    const val MAX_INTERVAL_MS = 60000
    const val DEFAULT_CLICK_COUNT = 1
    const val MIN_CLICK_COUNT = 1
    const val MAX_CLICK_COUNT = 9999
    const val MAX_LABEL_LENGTH = 4

    fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    // ------------------------------------------------------------ targets

    @Synchronized
    fun targets(context: Context): List<TapTarget> {
        val p = prefs(context)
        val raw = p.getString(KEY_TARGETS, null)
        if (!raw.isNullOrBlank()) {
            val parsed = parseTargets(raw)
            if (parsed.isNotEmpty()) return parsed
        }
        val migrated = migrateLegacy(context)
        saveTargetsInternal(p, migrated)
        return migrated
    }

    fun findTarget(context: Context, id: String?): TapTarget? =
        if (id == null) null else targets(context).firstOrNull { it.id == id }

    @Synchronized
    fun saveTargets(context: Context, targets: List<TapTarget>) {
        if (targets.isEmpty()) return
        saveTargetsInternal(prefs(context), targets)
    }

    @Synchronized
    fun addTarget(context: Context): TapTarget {
        val list = targets(context).toMutableList()
        val info = ScreenMetrics.info(context)
        val target = TapTarget(
            id = UUID.randomUUID().toString(),
            x = info.width / 2,
            y = info.height / 2,
            count = DEFAULT_CLICK_COUNT,
            intervalMs = DEFAULT_INTERVAL_MS,
            screenWidth = info.width,
            screenHeight = info.height,
        )
        list.add(target)
        saveTargetsInternal(prefs(context), list)
        return target
    }

    @Synchronized
    fun setTargetPosition(context: Context, id: String, x: Int, y: Int): Boolean {
        val info = ScreenMetrics.info(context)
        val list = targets(context).toMutableList()
        val index = list.indexOfFirst { it.id == id }
        if (index < 0) return false
        list[index] = list[index].copy(
            x = x.coerceIn(0, (info.width - 1).coerceAtLeast(0)),
            y = y.coerceIn(0, (info.height - 1).coerceAtLeast(0)),
            screenWidth = info.width,
            screenHeight = info.height,
        )
        saveTargetsInternal(prefs(context), list)
        return true
    }

    @Synchronized
    fun setTargetParams(
        context: Context,
        id: String,
        count: Int,
        intervalMs: Int,
        label: String,
    ): Boolean {
        val list = targets(context).toMutableList()
        val index = list.indexOfFirst { it.id == id }
        if (index < 0) return false
        list[index] = list[index].copy(
            count = count.coerceIn(MIN_CLICK_COUNT, MAX_CLICK_COUNT),
            intervalMs = intervalMs.coerceIn(MIN_INTERVAL_MS, MAX_INTERVAL_MS),
            label = limitLabel(label),
        )
        saveTargetsInternal(prefs(context), list)
        return true
    }

    /** Cleans a custom floating-button label for display inside the round button. */
    fun limitLabel(raw: String): String {
        val cleaned = raw.replace('\n', ' ').replace('\r', ' ').trim()
        if (cleaned.isEmpty()) return ""
        val points = cleaned.codePointCount(0, cleaned.length)
        if (points <= MAX_LABEL_LENGTH) return cleaned
        return cleaned.substring(0, cleaned.offsetByCodePoints(0, MAX_LABEL_LENGTH)).trimEnd()
    }

    @Synchronized
    fun deleteTarget(context: Context, id: String): Boolean {
        val list = targets(context).toMutableList()
        if (list.size <= 1) return false
        val index = list.indexOfFirst { it.id == id }
        if (index < 0) return false
        list.removeAt(index)
        saveTargetsInternal(prefs(context), list)
        clearBubblePositionInternal(prefs(context), id)
        return true
    }

    // ------------------------------------------------- bubble positions (per target)

    private fun bubbleXKey(id: String): String = "bubble_${id}_x"
    private fun bubbleYKey(id: String): String = "bubble_${id}_y"

    fun bubblePosition(context: Context, targetId: String): Point? {
        val p = prefs(context)
        val kx = bubbleXKey(targetId)
        val ky = bubbleYKey(targetId)
        return if (p.contains(kx) && p.contains(ky)) {
            Point(p.getInt(kx, 0), p.getInt(ky, 0))
        } else {
            null
        }
    }

    fun setBubblePosition(context: Context, targetId: String, x: Int, y: Int) {
        prefs(context).edit()
            .putInt(bubbleXKey(targetId), x)
            .putInt(bubbleYKey(targetId), y)
            .apply()
    }

    private fun clearBubblePositionInternal(p: SharedPreferences, targetId: String) {
        p.edit().remove(bubbleXKey(targetId)).remove(bubbleYKey(targetId)).apply()
    }

    // ------------------------------------------------------------ flags

    fun isFloatingEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_FLOATING_ENABLED, false)

    fun setFloatingEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_FLOATING_ENABLED, enabled).apply()
    }

    fun isRunning(context: Context): Boolean =
        prefs(context).getBoolean(KEY_RUNNING, false)

    fun setRunning(context: Context, running: Boolean) {
        prefs(context).edit().putBoolean(KEY_RUNNING, running).apply()
    }

    // --------------------------------------------------------- persistence

    private fun saveTargetsInternal(p: SharedPreferences, targets: List<TapTarget>) {
        val array = JSONArray()
        targets.forEach { target ->
            array.put(
                JSONObject()
                    .put("id", target.id)
                    .put("x", target.x)
                    .put("y", target.y)
                    .put("count", target.count)
                    .put("interval_ms", target.intervalMs)
                    .put("screen_w", target.screenWidth)
                    .put("screen_h", target.screenHeight)
                    .put("label", target.label)
            )
        }
        p.edit().putString(KEY_TARGETS, array.toString()).apply()
    }

    private fun parseTargets(raw: String): List<TapTarget> {
        return try {
            val array = JSONArray(raw)
            val result = mutableListOf<TapTarget>()
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val id = obj.optString("id", "")
                if (id.isBlank()) continue
                result.add(
                    TapTarget(
                        id = id,
                        x = obj.optInt("x", 0).coerceAtLeast(0),
                        y = obj.optInt("y", 0).coerceAtLeast(0),
                        count = obj.optInt("count", DEFAULT_CLICK_COUNT)
                            .coerceIn(MIN_CLICK_COUNT, MAX_CLICK_COUNT),
                        intervalMs = obj.optInt("interval_ms", DEFAULT_INTERVAL_MS)
                            .coerceIn(MIN_INTERVAL_MS, MAX_INTERVAL_MS),
                        screenWidth = obj.optInt("screen_w", 0).coerceAtLeast(0),
                        screenHeight = obj.optInt("screen_h", 0).coerceAtLeast(0),
                        label = limitLabel(obj.optString("label", "")),
                    )
                )
            }
            result.distinctBy { it.id }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun migrateLegacy(context: Context): List<TapTarget> {
        val p = prefs(context)
        val info = ScreenMetrics.info(context)
        val maxX = (info.width - 1).coerceAtLeast(0)
        val maxY = (info.height - 1).coerceAtLeast(0)

        val hasStoredPoint = p.contains(LEGACY_TARGET_X) && p.contains(LEGACY_TARGET_Y)
        val x = if (hasStoredPoint) p.getInt(LEGACY_TARGET_X, 0) else info.width / 2
        val y = if (hasStoredPoint) p.getInt(LEGACY_TARGET_Y, 0) else info.height / 2
        val storedW = if (p.contains(LEGACY_TARGET_WIDTH)) p.getInt(LEGACY_TARGET_WIDTH, 0) else 0
        val storedH = if (p.contains(LEGACY_TARGET_HEIGHT)) p.getInt(LEGACY_TARGET_HEIGHT, 0) else 0

        val first = TapTarget(
            id = LEGACY_FIRST_TARGET_ID,
            x = x.coerceIn(0, maxX),
            y = y.coerceIn(0, maxY),
            count = p.getInt(LEGACY_CLICK_COUNT, DEFAULT_CLICK_COUNT)
                .coerceIn(MIN_CLICK_COUNT, MAX_CLICK_COUNT),
            intervalMs = p.getInt(LEGACY_INTERVAL_MS, DEFAULT_INTERVAL_MS)
                .coerceIn(MIN_INTERVAL_MS, MAX_INTERVAL_MS),
            screenWidth = storedW.coerceAtLeast(0),
            screenHeight = storedH.coerceAtLeast(0),
        )

        // Carry over the previous single floating button position so it stays put.
        if (p.contains(LEGACY_BUBBLE_X) && p.contains(LEGACY_BUBBLE_Y)) {
            p.edit()
                .putInt(bubbleXKey(first.id), p.getInt(LEGACY_BUBBLE_X, 0))
                .putInt(bubbleYKey(first.id), p.getInt(LEGACY_BUBBLE_Y, 0))
                .apply()
        }
        return listOf(first)
    }
}
