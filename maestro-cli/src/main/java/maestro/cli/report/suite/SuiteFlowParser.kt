package maestro.cli.report.suite

import java.io.File

/**
 * Reads a suite YAML such as preRelease.yaml, including commented-out runFlow
 * entries. Nested helper flows inside a test case are ignored because only
 * top-level suite entries are collected.
 */
object SuiteFlowParser {

    private val sectionRegex = Regex("""^#+\s*-\s*(.+?)\s*-\s*#+\s*$""")
    private val activeRunFlowRegex = Regex("""^-\s*runFlow:\s*$""")
    private val commentedRunFlowRegex = Regex("""^#\s*-\s*runFlow:\s*$""")
    private val fileRegex = Regex("""^#?\s*file:\s*(.+?)\s*$""")
    private val testCaseFileRegex = Regex("""(?:^|.*/)(C_[A-Za-z0-9_]+)\.ya?ml$""")
    private val descriptionRegex = Regex("""^#\s*-\s*(C-[A-Z0-9-]+)\s*-\s*(.+?)\s*$""")

    fun isSuiteFile(flowFile: File): Boolean {
        if (!flowFile.isFile) return false
        return parse(flowFile).isNotEmpty()
    }

    fun parse(flowFile: File): List<SuiteCasePlan> {
        if (!flowFile.isFile) return emptyList()
        val lines = flowFile.readLines()
        val cases = mutableListOf<SuiteCasePlan>()
        var section: String? = null
        var index = 0
        while (index < lines.size) {
            val raw = lines[index]
            val trimmed = raw.trim()
            val sectionMatch = sectionRegex.matchEntire(trimmed)
            if (sectionMatch != null) {
                section = sectionMatch.groupValues[1].trim()
                index++
                continue
            }

            val commented = commentedRunFlowRegex.matches(trimmed)
            val active = activeRunFlowRegex.matches(trimmed)
            if (!commented && !active) {
                index++
                continue
            }

            val file = findFile(lines, index + 1, commented)
            if (file != null && isTestCaseFile(file)) {
                cases += SuiteCasePlan(
                    file = file,
                    testCaseId = testCaseIdFromPath(file),
                    section = section,
                    commentedOut = commented,
                )
            }
            index++
        }
        return cases
    }

    fun isTestCaseFile(path: String): Boolean {
        val normalized = path.replace('\\', '/')
        return testCaseFileRegex.containsMatchIn(normalized) ||
            normalized.contains("/tests/") ||
            normalized.startsWith("tests/")
    }

    fun testCaseIdFromPath(path: String): String {
        val name = File(path.replace('\\', '/')).nameWithoutExtension
        return if (name.startsWith("C_")) {
            name.replace('_', '-')
        } else {
            name
        }
    }

    fun descriptionFor(suiteFile: File, caseFile: String, testCaseId: String): String {
        val resolved = resolveCaseFile(suiteFile, caseFile) ?: return testCaseId
        if (!resolved.isFile) return testCaseId
        resolved.useLines { lines ->
            lines.forEach { line ->
                val match = descriptionRegex.matchEntire(line.trim())
                if (match != null) {
                    return match.groupValues[2].trim()
                }
            }
        }
        return testCaseId
    }

    fun resolveCaseFile(suiteFile: File, caseFile: String): File? {
        val relative = File(suiteFile.parentFile, caseFile)
        if (relative.isFile) return relative
        val absolute = File(caseFile)
        return if (absolute.isFile) absolute else relative
    }

    fun pathsMatch(planned: String, executed: String): Boolean {
        val left = normalize(planned)
        val right = normalize(executed)
        return left == right || left.endsWith("/$right") || right.endsWith("/$left")
    }

    private fun findFile(lines: List<String>, start: Int, commented: Boolean): String? {
        var index = start
        while (index < lines.size) {
            val trimmed = lines[index].trim()
            if (trimmed.isEmpty()) {
                index++
                continue
            }
            if (commented && !trimmed.startsWith("#")) return null
            if (!commented && trimmed.startsWith("#")) {
                index++
                continue
            }
            val match = fileRegex.matchEntire(trimmed) ?: return null
            return match.groupValues[1].trim().trim('"', '\'')
        }
        return null
    }

    private fun normalize(path: String): String =
        path.replace('\\', '/').removePrefix("./")
}
