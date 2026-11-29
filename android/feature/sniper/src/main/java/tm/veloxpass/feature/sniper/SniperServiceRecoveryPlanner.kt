package tm.veloxpass.feature.sniper

import android.content.Context
import tm.veloxpass.core.model.PaymentPolicyKind
import tm.veloxpass.core.model.SniperTaskDomain
import tm.veloxpass.core.model.TaskStatusDomain

data class ActiveTaskEntry(
    val taskId: Long,
    val resumeLocked: Boolean,
)

/**
 * Pure JVM planner & codec for persisting and recovering multi-task foreground sniper runs
 * across Android OS process kills without duplicating holds or double-charging.
 */
object SniperServiceRecoveryPlanner {

    fun encodeEntries(entries: Collection<ActiveTaskEntry>): Set<String> =
        entries
            .asSequence()
            .filter { it.taskId > 0L }
            .map { "${it.taskId}:${if (it.resumeLocked) 1 else 0}" }
            .toSet()

    fun decodeEntries(raw: Set<String>): List<ActiveTaskEntry> {
        val deduped = linkedMapOf<Long, Boolean>()
        for (item in raw) {
            val parts = item.split(':')
            if (parts.size != 2) continue
            val taskId = parts[0].toLongOrNull() ?: continue
            if (taskId <= 0L) continue
            val resumeLocked = parts[1] == "1"
            deduped[taskId] = (deduped[taskId] == true) || resumeLocked
        }
        return deduped.entries.map { (id, resume) -> ActiveTaskEntry(id, resume) }
    }

    fun planRecoveries(
        persisted: List<ActiveTaskEntry>,
        tasks: List<SniperTaskDomain>,
    ): List<ActiveTaskEntry> {
        if (persisted.isEmpty() || tasks.isEmpty()) return emptyList()
        val byId = tasks.associateBy { it.id }
        val planned = mutableListOf<ActiveTaskEntry>()
        for (entry in persisted) {
            val task = byId[entry.taskId] ?: continue
            when (task.status) {
                TaskStatusDomain.PENDING -> {
                    if (!entry.resumeLocked) {
                        planned.add(ActiveTaskEntry(taskId = task.id, resumeLocked = false))
                    }
                }
                TaskStatusDomain.BOOKING_LOCKED -> {
                    if (entry.resumeLocked || task.paymentPolicyMode == PaymentPolicyKind.AUTO_PAY) {
                        planned.add(ActiveTaskEntry(taskId = task.id, resumeLocked = true))
                    }
                }
                TaskStatusDomain.RUNNING,
                TaskStatusDomain.PAYING,
                TaskStatusDomain.COMPLETED,
                TaskStatusDomain.FAILED,
                TaskStatusDomain.CANCELLED -> Unit
            }
        }
        return planned
    }
}

internal class ActiveSniperTaskStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE,
    )
    private val lock = Any()

    fun markActive(taskId: Long, resumeLocked: Boolean) {
        if (taskId <= 0L) return
        synchronized(lock) {
            val current = readLocked().associateBy { it.taskId }.toMutableMap()
            val prevResume = current[taskId]?.resumeLocked == true
            current[taskId] = ActiveTaskEntry(taskId, prevResume || resumeLocked)
            writeLocked(current.values)
        }
    }

    fun markInactive(taskId: Long) {
        synchronized(lock) {
            val current = readLocked().filterNot { it.taskId == taskId }
            writeLocked(current)
        }
    }

    fun replaceAll(entries: Collection<ActiveTaskEntry>) {
        synchronized(lock) {
            writeLocked(entries)
        }
    }

    fun list(): List<ActiveTaskEntry> = synchronized(lock) { readLocked() }

    private fun readLocked(): List<ActiveTaskEntry> {
        val raw = prefs.getStringSet(KEY_ACTIVE_ENTRIES, emptySet()) ?: emptySet()
        return SniperServiceRecoveryPlanner.decodeEntries(raw)
    }

    private fun writeLocked(entries: Collection<ActiveTaskEntry>) {
        val encoded = SniperServiceRecoveryPlanner.encodeEntries(entries)
        prefs.edit().putStringSet(KEY_ACTIVE_ENTRIES, encoded).apply()
    }

    companion object {
        private const val PREFS_NAME = "velox_sniper_active_tasks"
        private const val KEY_ACTIVE_ENTRIES = "active_entries"
    }
}
