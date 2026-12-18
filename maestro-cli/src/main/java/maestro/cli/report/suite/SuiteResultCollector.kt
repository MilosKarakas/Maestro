package maestro.cli.report.suite

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import maestro.orchestra.MaestroCommand
import maestro.orchestra.debug.CommandStatus
import maestro.orchestra.debug.FlowDebugOutput
import java.io.File

object SuiteResultCollector {

    private val mapper = jacksonObjectMapper()

    fun fromDebugOutput(debugOutput: FlowDebugOutput): List<ExecutedRunFlow> {
        val steps = if (debugOutput.executedSteps.isNotEmpty()) {
            debugOutput.executedSteps.mapNotNull { metadata ->
                val command = metadata.command ?: return@mapNotNull null
                if (metadata.depth != 0) return@mapNotNull null
                toExecuted(command, metadata.status, metadata.duration, metadata.error?.message)
            }
        } else {
            debugOutput.commands.entries.mapNotNull { (command, metadata) ->
                toExecuted(command, metadata.status, metadata.duration, metadata.error?.message)
            }
        }
        return steps
    }

    fun fromCommandsJson(commandsJson: File): List<ExecutedRunFlow> {
        if (!commandsJson.isFile) return emptyList()
        val root = mapper.readTree(commandsJson)
        if (!root.isArray) return emptyList()
        return root.mapNotNull { node ->
            val depth = node.path("metadata").path("depth").asInt(0)
            if (depth != 0) return@mapNotNull null
            val runFlow = node.path("command").path("runFlowCommand")
            if (runFlow.isMissingNode || runFlow.isNull) return@mapNotNull null
            val source = runFlow.path("sourceDescription").asText(null) ?: return@mapNotNull null
            val statusText = node.path("metadata").path("status").asText("")
            val duration = node.path("metadata").path("duration").takeIf { !it.isMissingNode && !it.isNull }?.asLong()
            val error = node.path("metadata").path("error").asText(null)
                ?: node.path("metadata").path("errorMessage").asText(null)
            ExecutedRunFlow(
                sourceDescription = source,
                status = statusFrom(statusText),
                durationMs = duration,
                failureMessage = error,
            )
        }
    }

    fun findCommandsJson(searchRoots: List<File>): File? {
        searchRoots.forEach { root ->
            if (!root.exists()) return@forEach
            val direct = File(root, "commands.json")
            if (direct.isFile) return direct
            root.walkTopDown().maxDepth(4).firstOrNull { it.name == "commands.json" }?.let { return it }
        }
        return null
    }

    private fun toExecuted(
        command: MaestroCommand,
        status: CommandStatus?,
        durationMs: Long?,
        failureMessage: String?,
    ): ExecutedRunFlow? {
        val source = command.runFlowCommand?.sourceDescription ?: return null
        return ExecutedRunFlow(
            sourceDescription = source,
            status = statusFrom(status?.name ?: ""),
            durationMs = durationMs,
            failureMessage = failureMessage,
        )
    }

    private fun statusFrom(statusText: String): SuiteCaseStatus = when (statusText.uppercase()) {
        "FAILED", "ERROR" -> SuiteCaseStatus.FAILED
        "SKIPPED" -> SuiteCaseStatus.SKIPPED
        "PENDING", "RUNNING" -> SuiteCaseStatus.SKIPPED
        else -> SuiteCaseStatus.PASSED
    }
}
