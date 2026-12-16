package io.github.gazzycodes.storagexray.core

/** A size limit for an app (key = package) or a folder (key = absolute path). */
data class Budget(val key: String, val isApp: Boolean, val limit: Long, val lastAlertAt: Long = 0, val over: Boolean = false)

data class BudgetCheck(val budget: Budget, val current: Long, val alertNow: Boolean, val nowOver: Boolean)

object Budgets {
    const val REMIND_MS = 7 * Units.DAY_MS

    /**
     * Alerts the first time a budget is crossed, then once a week while it stays over.
     * Going back under resets it, so the next crossing alerts at once.
     */
    fun check(b: Budget, current: Long, now: Long): BudgetCheck {
        val over = current > b.limit
        val alert = over && (!b.over || now - b.lastAlertAt >= REMIND_MS)
        return BudgetCheck(b, current, alert, over)
    }
}
