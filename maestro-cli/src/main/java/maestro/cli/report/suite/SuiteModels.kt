package maestro.cli.report.suite

enum class SuiteCaseStatus {
    PASSED,
    FAILED,
    SKIPPED,
}

data class SuiteCasePlan(
    val file: String,
    val testCaseId: String,
    val section: String?,
    val commentedOut: Boolean,
)

data class SuiteCaseResult(
    val testCaseId: String,
    val file: String,
    val description: String,
    val section: String?,
    val status: SuiteCaseStatus,
    val durationMs: Long?,
    val failureMessage: String?,
    val skipReason: String?,
)

data class SuiteReport(
    val suiteName: String,
    val suiteFile: String,
    val startedAtMs: Long?,
    val durationMs: Long,
    val cases: List<SuiteCaseResult>,
) {
    val total: Int get() = cases.size
    val passed: Int get() = cases.count { it.status == SuiteCaseStatus.PASSED }
    val failed: Int get() = cases.count { it.status == SuiteCaseStatus.FAILED }
    val skipped: Int get() = cases.count { it.status == SuiteCaseStatus.SKIPPED }
}

data class ExecutedRunFlow(
    val sourceDescription: String,
    val status: SuiteCaseStatus,
    val durationMs: Long?,
    val failureMessage: String?,
)
