package com.iwankurnia.gallery.feature.organise

import java.util.concurrent.TimeUnit
import kotlin.math.ceil

/** Pure helpers for selection and Trash, kept free of Android so they are unit-tested. */
object SelectionLogic {
    /**
     * Drag-to-select: the range between the tile where the drag began ([anchor]) and the tile under
     * the finger ([current]) is added to [base] when the drag began on an unselected tile, or removed
     * from it when it began on a selected one. Dragging back shrinks the range again.
     */
    fun <K> dragRange(base: Set<K>, order: List<K>, anchor: Int, current: Int, adding: Boolean): Set<K> {
        if (anchor !in order.indices) return base
        val cur = current.coerceIn(order.indices)
        val range = order.subList(minOf(anchor, cur), maxOf(anchor, cur) + 1)
        return if (adding) base + range else base - range.toSet()
    }

    /** Whole days until Android deletes a trashed item (rounded up; 0 when due). */
    fun daysLeft(expiresAtMillis: Long, nowMillis: Long): Int {
        if (expiresAtMillis <= nowMillis) return 0
        return ceil((expiresAtMillis - nowMillis).toDouble() / TimeUnit.DAYS.toMillis(1)).toInt()
    }

    fun daysLeftLabel(days: Int): String = if (days == 1) "1 day" else "$days days"

    /** Items about to go get the error colours. */
    fun isSoon(days: Int): Boolean = days <= 7

    fun items(n: Int): String = if (n == 1) "1 item" else "${"%,d".format(n)} items"

    /** Speed (px per frame) for auto-scroll while dragging near the top or bottom edge; 0 elsewhere. */
    fun autoScrollSpeed(y: Float, height: Float, edge: Float, maxSpeed: Float): Float = when {
        height <= 0f || edge <= 0f -> 0f
        y < edge -> -maxSpeed * ((edge - y) / edge).coerceIn(0f, 1f)
        y > height - edge -> maxSpeed * ((y - (height - edge)) / edge).coerceIn(0f, 1f)
        else -> 0f
    }
}
