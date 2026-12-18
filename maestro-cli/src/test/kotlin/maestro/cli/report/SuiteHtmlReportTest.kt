package maestro.cli.report

import com.google.common.truth.Truth.assertThat
import maestro.cli.report.suite.ExecutedRunFlow
import maestro.cli.report.suite.SuiteCaseResult
import maestro.cli.report.suite.SuiteCaseStatus
import maestro.cli.report.suite.SuiteFlowParser
import maestro.cli.report.suite.SuiteHtmlReport
import maestro.cli.report.suite.SuiteReport
import maestro.cli.report.suite.SuiteReportGenerator
import maestro.cli.report.suite.SuiteResultCollector
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path

class SuiteHtmlReportTest {

    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `parses active and commented suite entries in file order`() {
        val suite = writeSuite()

        val planned = SuiteFlowParser.parse(suite)

        assertThat(planned.map { it.testCaseId }).containsExactly(
            "C-SRC-01",
            "C-SRC-02",
            "C-MSG-SUB-04",
            "C-ABS-01",
        ).inOrder()
        assertThat(planned.map { it.commentedOut }).containsExactly(false, false, true, false).inOrder()
        assertThat(planned[0].section).isEqualTo("Search Tests")
        assertThat(planned[2].section).isEqualTo("Messages Subthread Tests")
    }

    @Test
    fun `does not treat helper flows as suite test cases`() {
        val helper = tempDir.resolve("login.yaml").toFile()
        helper.writeText(
            """
            url: http://localhost:8080
            ---
            - runFlow:
                file: ../../flows/loginFlows/login.yaml
            """.trimIndent()
        )

        assertThat(SuiteFlowParser.parse(helper)).isEmpty()
        assertThat(SuiteFlowParser.isSuiteFile(helper)).isFalse()
    }

    @Test
    fun `report keeps suite order, marks commented tests skipped, and ignores other suites`() {
        val suite = writeSuite()
        writeTestCase("tests/searchTests/C_SRC_01.yaml", "C-SRC-01", "Search by title")
        writeTestCase("tests/searchTests/C_SRC_02.yaml", "C-SRC-02", "Search by body")
        writeTestCase("tests/messageSubthreads/C_MSG_SUB_04.yaml", "C-MSG-SUB-04", "Start a subthread")
        writeTestCase("tests/absenceTests/C_ABS_01.yaml", "C-ABS-01", "Create an absence")

        val report = SuiteReportGenerator.generate(
            suiteFile = suite,
            executed = listOf(
                ExecutedRunFlow("tests/searchTests/C_SRC_01.yaml", SuiteCaseStatus.PASSED, 1200, null),
                ExecutedRunFlow("flows/loginFlows/login.yaml", SuiteCaseStatus.PASSED, 300, null),
                ExecutedRunFlow("tests/searchTests/C_SRC_02.yaml", SuiteCaseStatus.FAILED, 800, "Element not found"),
            ),
            startedAtMs = 1_700_000_000_000,
            durationMs = 65_000,
        )!!

        assertThat(report.cases.map { it.testCaseId }).containsExactly(
            "C-SRC-01",
            "C-SRC-02",
            "C-MSG-SUB-04",
            "C-ABS-01",
        ).inOrder()
        assertThat(report.cases.map { it.status }).containsExactly(
            SuiteCaseStatus.PASSED,
            SuiteCaseStatus.FAILED,
            SuiteCaseStatus.SKIPPED,
            SuiteCaseStatus.SKIPPED,
        ).inOrder()
        assertThat(report.cases[2].skipReason).contains("Commented out")
        assertThat(report.cases[3].skipReason).isEqualTo("Not run")
        assertThat(report.passed).isEqualTo(1)
        assertThat(report.failed).isEqualTo(1)
        assertThat(report.skipped).isEqualTo(2)
        assertThat(report.cases.none { it.file.contains("C_MSG_REP") }).isTrue()

        val html = SuiteHtmlReport.render(report)
        assertThat(html).contains("C-SRC-01")
        assertThat(html).contains("C-SRC-02")
        assertThat(html).contains("C-MSG-SUB-04")
        assertThat(html).contains("C-ABS-01")
        assertThat(html).contains("Search by title")
        assertThat(html).contains("Skipped")
        assertThat(html).contains("Passed 1/4")
        assertThat(html).contains("Skipped 2/4")
        assertThat(html).contains("Failed 1/4")
        assertThat(html).contains("""<details class="group mixed" open>""")
        assertThat(html).contains("Passed 1/2")
        assertThat(html).contains("Failed 1/2")
        assertThat(html).contains("""<details class="group skipped">""")
        assertThat(html).doesNotContain("""<details class="group skipped" open>""")
        assertThat(html).contains("Duration: 1m 05s")
        assertThat(html).doesNotContain("C-MSG-REP-01")
        assertThat(html.indexOf("C-SRC-01")).isLessThan(html.indexOf("C-SRC-02"))
        assertThat(html.indexOf("C-SRC-02")).isLessThan(html.indexOf("C-MSG-SUB-04"))
    }

    @Test
    fun `collapses uniform passed and skipped groups and expands failed and mixed groups`() {
        val report = SuiteReport(
            suiteName = "sample",
            suiteFile = "sample.yaml",
            startedAtMs = null,
            durationMs = 1_000,
            cases = listOf(
                caseResult("Search Tests", SuiteCaseStatus.PASSED, "C-SRC-01"),
                caseResult("Search Tests", SuiteCaseStatus.PASSED, "C-SRC-02"),
                caseResult("Delete Tests", SuiteCaseStatus.FAILED, "C-DEL-01"),
                caseResult("Delete Tests", SuiteCaseStatus.FAILED, "C-DEL-02"),
                caseResult("Filter Tests", SuiteCaseStatus.PASSED, "C-FIL-01"),
                caseResult("Filter Tests", SuiteCaseStatus.FAILED, "C-FIL-02"),
                caseResult("Archive Tests", SuiteCaseStatus.SKIPPED, "C-ARC-01"),
            ),
        )

        val html = SuiteHtmlReport.render(report)

        assertThat(html).contains("""<details class="group passed">""")
        assertThat(html).contains("Passed 2/2")
        assertThat(html).doesNotContain("""<details class="group passed" open>""")
        assertThat(html).contains("""<details class="group failed" open>""")
        assertThat(html).contains("Failed 2/2")
        assertThat(html).contains("""<details class="group mixed" open>""")
        assertThat(html).contains("""<details class="group skipped">""")
        assertThat(html).contains("Skipped 1/1")
        assertThat(html).doesNotContain("""<details class="group skipped" open>""")
    }

    @Test
    fun `reads depth zero runFlow results from commands json`() {
        val commandsJson = tempDir.resolve("commands.json").toFile()
        commandsJson.writeText(
            """
            [
              {
                "command": { "openLinkCommand": { "link": "http://localhost:8080" } },
                "metadata": { "status": "COMPLETED", "duration": 10, "depth": 0 }
              },
              {
                "command": { "runFlowCommand": { "sourceDescription": "tests/searchTests/C_SRC_01.yaml" } },
                "metadata": { "status": "COMPLETED", "duration": 1500, "depth": 0 }
              },
              {
                "command": { "runFlowCommand": { "sourceDescription": "../../flows/loginFlows/login.yaml" } },
                "metadata": { "status": "COMPLETED", "duration": 400, "depth": 1 }
              },
              {
                "command": { "runFlowCommand": { "sourceDescription": "tests/searchTests/C_SRC_02.yaml" } },
                "metadata": { "status": "FAILED", "duration": 900, "depth": 0 }
              }
            ]
            """.trimIndent()
        )

        val executed = SuiteResultCollector.fromCommandsJson(commandsJson)
        assertThat(executed.map { it.sourceDescription }).containsExactly(
            "tests/searchTests/C_SRC_01.yaml",
            "tests/searchTests/C_SRC_02.yaml",
        ).inOrder()
        assertThat(executed[1].status).isEqualTo(SuiteCaseStatus.FAILED)
    }

    private fun writeSuite(): File {
        val tests = tempDir.resolve("tests").toFile()
        tests.mkdirs()
        val suite = tempDir.resolve("preRelease.yaml").toFile()
        suite.writeText(
            """
            url: http://localhost:8080

            ---

            - openLink: http://localhost:8080

            # - Search Tests - #
            - runFlow:
                file: tests/searchTests/C_SRC_01.yaml
            - runFlow:
                file: tests/searchTests/C_SRC_02.yaml

            # - Messages Subthread Tests - #
            #- runFlow:
            #    file: tests/messageSubthreads/C_MSG_SUB_04.yaml

            # - Absence Tests - #
            - runFlow:
                file: tests/absenceTests/C_ABS_01.yaml
            """.trimIndent()
        )
        return suite
    }

    private fun caseResult(section: String, status: SuiteCaseStatus, id: String) = SuiteCaseResult(
        testCaseId = id,
        file = "$id.yaml",
        description = id,
        section = section,
        status = status,
        durationMs = 1000,
        failureMessage = if (status == SuiteCaseStatus.FAILED) "failed" else null,
        skipReason = if (status == SuiteCaseStatus.SKIPPED) "Skipped" else null,
    )

    private fun writeTestCase(relativePath: String, id: String, description: String) {
        val file = tempDir.resolve(relativePath).toFile()
        file.parentFile.mkdirs()
        file.writeText(
            """
            url: http://localhost:8080
            ---
            # - $id - $description
            - launchApp
            """.trimIndent()
        )
    }
}
