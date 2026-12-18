package maestro.cli.report.suite

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object SuiteHtmlReport {

    private val timestampFormat: DateTimeFormatter =
        DateTimeFormatter.ofPattern("MMM d, yyyy, HH:mm:ss z", Locale.ENGLISH)

    fun render(report: SuiteReport, zoneId: ZoneId = ZoneId.systemDefault()): String {
        val started = report.startedAtMs?.let {
            Instant.ofEpochMilli(it).atZone(zoneId).format(timestampFormat)
        }
        val groups = StringBuilder()
        groupCases(report.cases).forEach { group ->
            val status = groupStatus(group.cases)
            val statusClass = status.name.lowercase()
            val expanded = status == GroupStatus.FAILED || status == GroupStatus.MIXED
            val caseRows = group.cases.joinToString("\n") { indexed ->
                val caseResult = indexed.result
                val rowStatus = caseResult.status.name.lowercase()
                val duration = caseResult.durationMs?.let { formatDuration(it) } ?: "—"
                val details = when {
                    caseResult.status == SuiteCaseStatus.FAILED && !caseResult.failureMessage.isNullOrBlank() ->
                        escape(caseResult.failureMessage)
                    caseResult.status == SuiteCaseStatus.SKIPPED ->
                        escape(caseResult.skipReason ?: "Skipped")
                    else -> ""
                }
                """
                <tr class="$rowStatus">
                  <td class="num">${indexed.number}</td>
                  <td class="id">${escape(caseResult.testCaseId)}</td>
                  <td>${escape(caseResult.description)}</td>
                  <td><span class="badge $rowStatus">${label(caseResult.status)}</span></td>
                  <td class="duration">$duration</td>
                  <td class="details">$details</td>
                </tr>
                """.trimIndent()
            }
            groups.append(
                """
                <details class="group $statusClass"${if (expanded) " open" else ""}>
                  <summary>
                    <span class="group-name">${escape(group.name)}</span>
                    <span class="badge $statusClass">${groupLabel(status)}</span>
                    <span class="group-count">${groupCount(group.cases, status)}</span>
                  </summary>
                  <table>
                    <tbody>
                      $caseRows
                    </tbody>
                  </table>
                </details>
                """.trimIndent()
            )
        }

        val summary =
            """<span class="tally passed">Passed ${report.passed}/${report.total}</span>""" +
                """ - <span class="tally skipped">Skipped ${report.skipped}/${report.total}</span>""" +
                """ - <span class="tally failed">Failed ${report.failed}/${report.total}</span>"""

        return """
<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="utf-8">
  <title>${escape(report.suiteName)} — Maestro Suite Report</title>
  <style>
    :root { color-scheme: light; }
    body { font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif; margin: 0; background: #f4f6f8; color: #1f2933; }
    header { background: #102a43; color: white; padding: 28px 36px; }
    header h1 { margin: 0 0 8px; font-size: 28px; }
    header p { margin: 4px 0; color: #d9e2ec; }
    main { padding: 24px 36px 120px; }
    table { width: 100%; border-collapse: collapse; background: white; }
    .columns { box-shadow: 0 1px 3px rgba(16,42,67,.12); margin-bottom: 8px; }
    th:nth-child(1), td:nth-child(1) { width: 3rem; white-space: nowrap; }
    th:nth-child(2), td:nth-child(2) { white-space: nowrap; }
    th:nth-child(4), td:nth-child(4), th:nth-child(5), td:nth-child(5) { white-space: nowrap; }
    th, td { text-align: left; padding: 10px 12px; border-bottom: 1px solid #e4e7eb; vertical-align: top; }
    th { background: #f0f4f8; font-size: 12px; letter-spacing: .04em; text-transform: uppercase; color: #52606d; }
    tr.failed { background: #fff5f5; }
    tr.skipped { background: #fffbeb; color: #7c5e10; }
    details.group { background: white; box-shadow: 0 1px 3px rgba(16,42,67,.12); margin-bottom: 8px; }
    details.group > summary {
      list-style: none; cursor: pointer; display: flex; align-items: center; gap: 12px;
      padding: 12px 16px; font-weight: 700; color: #243b53;
    }
    details.group > summary::-webkit-details-marker { display: none; }
    details.group > summary::before { content: "▸"; width: 1rem; color: #52606d; }
    details.group[open] > summary::before { content: "▾"; }
    details.group.passed > summary { background: #e7f8ee; }
    details.group.skipped > summary { background: #fffbeb; }
    details.group.failed > summary { background: #fff5f5; }
    details.group.mixed > summary { background: #fff4e6; }
    .group-name { flex: 1; }
    .group-count { font-weight: 700; white-space: nowrap; }
    .num, .duration { white-space: nowrap; color: #52606d; }
    .id { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-weight: 700; white-space: nowrap; }
    .badge { display: inline-block; padding: 2px 8px; border-radius: 999px; font-size: 12px; font-weight: 700; }
    .badge.passed { background: #d3f9d8; color: #0b6a2b; }
    .badge.failed { background: #ffd6d6; color: #9b1c1c; }
    .badge.skipped { background: #fde68a; color: #7c5e10; }
    .badge.mixed { background: #ffe8cc; color: #9a3412; }
    .group-count .tally.passed { color: #0b6a2b; }
    .group-count .tally.skipped { color: #7c5e10; }
    .group-count .tally.failed { color: #9b1c1c; }
    .details { color: #7b8794; font-size: 13px; }
    footer.summary {
      position: sticky; bottom: 0; background: #102a43; color: white;
      padding: 16px 36px; display: flex; justify-content: space-between; gap: 16px; flex-wrap: wrap;
      font-size: 18px; font-weight: 700;
    }
    footer.summary .tally.passed { color: #3ddc84; }
    footer.summary .tally.skipped { color: #f5d90a; }
    footer.summary .tally.failed { color: #ff6b6b; }
  </style>
</head>
<body>
  <header>
    <h1>${escape(report.suiteName)} report</h1>
    <p>Suite file: ${escape(report.suiteFile)}</p>
    ${if (started != null) "<p>Started: ${escape(started)}</p>" else ""}
    <p>Tests in this suite: ${report.total}</p>
  </header>
  <main>
    <table class="columns">
      <thead>
        <tr>
          <th>#</th>
          <th>Test Case ID</th>
          <th>Description</th>
          <th>Status</th>
          <th>Duration</th>
          <th>Details</th>
        </tr>
      </thead>
    </table>
    $groups
  </main>
  <footer class="summary">
    <div>Duration: ${escape(formatDuration(report.durationMs))}</div>
    <div>$summary</div>
  </footer>
</body>
</html>
        """.trimIndent()
    }

    private data class IndexedCase(val number: Int, val result: SuiteCaseResult)

    private data class CaseGroup(val name: String, val cases: List<IndexedCase>)

    private enum class GroupStatus { PASSED, SKIPPED, FAILED, MIXED }

    private fun groupCases(cases: List<SuiteCaseResult>): List<CaseGroup> {
        val groups = mutableListOf<CaseGroup>()
        var name: String? = null
        var current = mutableListOf<IndexedCase>()
        cases.forEachIndexed { index, caseResult ->
            val section = caseResult.section ?: "Ungrouped"
            if (current.isNotEmpty() && section != name) {
                groups += CaseGroup(name ?: "Ungrouped", current.toList())
                current = mutableListOf()
            }
            name = section
            current += IndexedCase(index + 1, caseResult)
        }
        if (current.isNotEmpty()) {
            groups += CaseGroup(name ?: "Ungrouped", current.toList())
        }
        return groups
    }

    private fun groupStatus(cases: List<IndexedCase>): GroupStatus {
        val statuses = cases.map { it.result.status }.toSet()
        return when {
            statuses == setOf(SuiteCaseStatus.PASSED) -> GroupStatus.PASSED
            statuses == setOf(SuiteCaseStatus.SKIPPED) -> GroupStatus.SKIPPED
            statuses == setOf(SuiteCaseStatus.FAILED) -> GroupStatus.FAILED
            else -> GroupStatus.MIXED
        }
    }

    private fun groupLabel(status: GroupStatus): String = when (status) {
        GroupStatus.PASSED -> "Passed"
        GroupStatus.SKIPPED -> "Skipped"
        GroupStatus.FAILED -> "Failed"
        GroupStatus.MIXED -> "Mixed"
    }

    private fun groupCount(cases: List<IndexedCase>, status: GroupStatus): String {
        val total = cases.size
        val passed = cases.count { it.result.status == SuiteCaseStatus.PASSED }
        val skipped = cases.count { it.result.status == SuiteCaseStatus.SKIPPED }
        val failed = cases.count { it.result.status == SuiteCaseStatus.FAILED }
        return when (status) {
            GroupStatus.PASSED -> """<span class="tally passed">Passed $passed/$total</span>"""
            GroupStatus.SKIPPED -> """<span class="tally skipped">Skipped $skipped/$total</span>"""
            GroupStatus.FAILED -> """<span class="tally failed">Failed $failed/$total</span>"""
            GroupStatus.MIXED ->
                """<span class="tally passed">Passed $passed/$total</span>""" +
                    """ - <span class="tally skipped">Skipped $skipped/$total</span>""" +
                    """ - <span class="tally failed">Failed $failed/$total</span>"""
        }
    }

    fun formatDuration(durationMs: Long): String {
        val totalSeconds = (durationMs / 1000).coerceAtLeast(0)
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        val millis = durationMs % 1000
        return when {
            hours > 0 -> "%dh %02dm %02ds".format(hours, minutes, seconds)
            minutes > 0 -> "%dm %02ds".format(minutes, seconds)
            durationMs < 1000 -> "${durationMs}ms"
            else -> "%d.%03ds".format(seconds, millis)
        }
    }

    private fun label(status: SuiteCaseStatus): String = when (status) {
        SuiteCaseStatus.PASSED -> "Passed"
        SuiteCaseStatus.FAILED -> "Failed"
        SuiteCaseStatus.SKIPPED -> "Skipped"
    }

    private fun escape(value: String): String = buildString(value.length) {
        value.forEach { ch ->
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                else -> append(ch)
            }
        }
    }
}
