package tm.veloxpass.core.model

object DuplicateBookingGuard {
    private val activeStatuses = setOf(
        TaskStatusDomain.PENDING,
        TaskStatusDomain.RUNNING,
        TaskStatusDomain.PAYING,
        TaskStatusDomain.BOOKING_LOCKED,
    )

    fun findConflictingTask(
        existingTasks: List<SniperTaskDomain>,
        mode: TransportVertical,
        originId: String,
        destinationId: String,
        travelDates: List<String>,
        passengers: List<PassengerDraft>,
    ): SniperTaskDomain? {
        val normalizedDates = travelDates.mapTo(HashSet()) {
            PassengerRules.normalizeToIsoDate(it) ?: it.trim()
        }
        if (normalizedDates.isEmpty() || passengers.isEmpty()) return null

        val candidateDocs = passengers
            .mapNotNull { normalizeDocKey(it) }
            .toSet()
        val candidateNames = passengers
            .mapNotNull { normalizeNameKey(it) }
            .toSet()

        return existingTasks.firstOrNull { task ->
            task.status in activeStatuses &&
                task.mode == mode &&
                task.originId.equals(originId, ignoreCase = true) &&
                task.destinationId.equals(destinationId, ignoreCase = true) &&
                task.travelDates.any { (PassengerRules.normalizeToIsoDate(it) ?: it.trim()) in normalizedDates } &&
                hasOverlappingPassenger(task.passengers, candidateDocs, candidateNames)
        }
    }

    private fun hasOverlappingPassenger(
        taskPassengers: List<PassengerDraft>,
        candidateDocs: Set<String>,
        candidateNames: Set<String>,
    ): Boolean = taskPassengers.any { pax ->
        val doc = normalizeDocKey(pax)
        val name = normalizeNameKey(pax)
        (doc != null && doc in candidateDocs) || (name != null && name in candidateNames)
    }

    private fun normalizeDocKey(pax: PassengerDraft): String? {
        val num = pax.identityNumber.filter { it.isLetterOrDigit() }.uppercase()
        if (num.isEmpty()) return null
        val prefix = pax.identityPrefix.filter { it.isLetterOrDigit() }.uppercase()
        return "$prefix:$num"
    }

    private fun normalizeNameKey(pax: PassengerDraft): String? {
        val surname = pax.surname.trim().uppercase()
        val name = pax.name.trim().uppercase()
        if (surname.isEmpty() || name.isEmpty()) return null
        return "$surname|$name"
    }
}
