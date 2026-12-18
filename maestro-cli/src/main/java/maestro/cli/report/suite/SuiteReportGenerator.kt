package maestro.cli.report.suite

import maestro.orchestra.debug.FlowDebugOutput
import java.io.File

object SuiteReportGenerator {

    fun generate(
        suiteFile: File,
        executed: List<ExecutedRunFlow>,
        startedAtMs: Long?,
        durationMs: Long,
    ): SuiteReport? {
        val planned = SuiteFlowParser.parse(suiteFile)
        if (planned.isEmpty()) return null

        val unused = executed.toMutableList()
        val cases = planned.map { plan ->
            val description = SuiteFlowParser.descriptionFor(suiteFile, plan.file, plan.testCaseId)
            if (plan.commentedOut) {
                return@map SuiteCaseResult(
                    testCaseId = plan.testCaseId,
                    file = plan.file,
                    description = description,
                    section = plan.section,
                    status = SuiteCaseStatus.SKIPPED,
                    durationMs = null,
                    failureMessage = null,
                    skipReason = "Commented out in ${suiteFile.name}",
                )
            }

            val matchIndex = unused.indexOfFirst { SuiteFlowParser.pathsMatch(plan.file, it.sourceDescription) }
            if (matchIndex < 0) {
                SuiteCaseResult(
                    testCaseId = plan.testCaseId,
                    file = plan.file,
                    description = description,
                    section = plan.section,
                    status = SuiteCaseStatus.SKIPPED,
                    durationMs = null,
                    failureMessage = null,
                    skipReason = "Not run",
                )
            } else {
                val match = unused.removeAt(matchIndex)
                SuiteCaseResult(
                    testCaseId = plan.testCaseId,
                    file = plan.file,
                    description = description,
                    section = plan.section,
                    status = match.status,
                    durationMs = match.durationMs,
                    failureMessage = match.failureMessage,
                    skipReason = if (match.status == SuiteCaseStatus.SKIPPED) "Skipped" else null,
                )
            }
        }

        return SuiteReport(
            suiteName = suiteFile.nameWithoutExtension,
            suiteFile = suiteFile.path,
            startedAtMs = startedAtMs,
            durationMs = durationMs,
            cases = cases,
        )
    }

    fun generateFromDebugOutput(
        suiteFile: File,
        debugOutput: FlowDebugOutput,
        startedAtMs: Long?,
        durationMs: Long,
    ): SuiteReport? = generate(
        suiteFile = suiteFile,
        executed = SuiteResultCollector.fromDebugOutput(debugOutput),
        startedAtMs = startedAtMs,
        durationMs = durationMs,
    )

    fun generateFromCommandsJson(
        suiteFile: File,
        commandsJson: File,
        startedAtMs: Long?,
        durationMs: Long,
    ): SuiteReport? = generate(
        suiteFile = suiteFile,
        executed = SuiteResultCollector.fromCommandsJson(commandsJson),
        startedAtMs = startedAtMs,
        durationMs = durationMs,
    )
}
