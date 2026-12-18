package maestro.cli.report.suite

import maestro.cli.util.CiUtils
import maestro.cli.util.PrintUtils
import maestro.orchestra.debug.FlowDebugOutput
import org.slf4j.LoggerFactory
import java.awt.Desktop
import java.io.File

object SuiteReportPublisher {

    private val logger = LoggerFactory.getLogger(SuiteReportPublisher::class.java)

    fun publishAfterRun(
        suiteFile: File,
        debugOutput: FlowDebugOutput?,
        searchRoots: List<File>,
        startedAtMs: Long,
        durationMs: Long,
        openReport: Boolean = true,
    ): File? {
        if (!SuiteFlowParser.isSuiteFile(suiteFile)) return null

        val executed = when {
            debugOutput != null && (debugOutput.executedSteps.isNotEmpty() || debugOutput.commands.isNotEmpty()) ->
                SuiteResultCollector.fromDebugOutput(debugOutput)
            else -> {
                val commandsJson = SuiteResultCollector.findCommandsJson(searchRoots)
                if (commandsJson != null) SuiteResultCollector.fromCommandsJson(commandsJson) else emptyList()
            }
        }

        val report = SuiteReportGenerator.generate(
            suiteFile = suiteFile,
            executed = executed,
            startedAtMs = startedAtMs,
            durationMs = durationMs,
        ) ?: return null

        val outputDir = searchRoots.firstOrNull { it.exists() } ?: suiteFile.parentFile
        outputDir.mkdirs()
        val outputFile = File(outputDir, "${suiteFile.nameWithoutExtension}-report.html")
        outputFile.writeText(SuiteHtmlReport.render(report))

        PrintUtils.message(
            "Suite report: ${outputFile.absolutePath}\n" +
                "Passed ${report.passed}/${report.total} - Skipped ${report.skipped}/${report.total} - Failed ${report.failed}/${report.total}\n" +
                "Duration: ${SuiteHtmlReport.formatDuration(report.durationMs)}"
        )

        if (openReport) {
            open(outputFile)
        }
        return outputFile
    }

    fun open(reportFile: File) {
        if (CiUtils.getCiProvider() != null) return
        try {
            val os = System.getProperty("os.name")
            when {
                os.contains("mac", ignoreCase = true) ->
                    ProcessBuilder("open", reportFile.absolutePath).start()
                Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE) ->
                    Desktop.getDesktop().browse(reportFile.toURI())
                os.contains("win", ignoreCase = true) ->
                    ProcessBuilder("cmd", "/c", "start", "", reportFile.absolutePath).start()
                else ->
                    ProcessBuilder("xdg-open", reportFile.absolutePath).start()
            }
        } catch (e: Exception) {
            logger.warn("Could not open suite report ${reportFile.absolutePath}", e)
        }
    }
}
