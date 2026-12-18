(function () {
  if (window.__maestroSuiteReportInstalled) return;
  window.__maestroSuiteReportInstalled = true;

  const fs = window.require ? window.require("fs") : null;
  const path = window.require ? window.require("path") : null;
  let lastOpenedKey = null;

  const OriginalEventSource = window.EventSource;
  function WrappedEventSource(url, config) {
    const source = new OriginalEventSource(url, config);
    if (String(url).includes("/flowStatus/sse")) {
      source.addEventListener("message", function (event) {
        try {
          const snapshot = JSON.parse(event.data);
          if (snapshot.flowStatus === "COMPLETED" || snapshot.flowStatus === "FAILED") {
            showSuiteReport(snapshot);
          }
        } catch (error) {
          console.error("[SuiteReport] Failed to read flow status", error);
        }
      });
    }
    return source;
  }
  WrappedEventSource.prototype = OriginalEventSource.prototype;
  WrappedEventSource.CONNECTING = OriginalEventSource.CONNECTING;
  WrappedEventSource.OPEN = OriginalEventSource.OPEN;
  WrappedEventSource.CLOSED = OriginalEventSource.CLOSED;
  window.EventSource = WrappedEventSource;

  function showSuiteReport(snapshot) {
    try {
      const suiteFile = snapshot.filepath;
      if (!suiteFile || !fs || !path) return;
      const suiteText = fs.readFileSync(suiteFile, "utf8");
      const planned = parseSuite(suiteText);
      if (!planned.length) return;

      const executed = collectExecuted(snapshot.commandStatuses || []);
      const report = buildReport(suiteFile, planned, executed, snapshot);
      const openKey = suiteFile + "|" + snapshot.flowStatus + "|" + report.startedAtMs + "|" + report.durationMs;
      if (openKey === lastOpenedKey) return;
      lastOpenedKey = openKey;

      const html = renderHtml(report);
      const reportPath = path.join(path.dirname(suiteFile), path.basename(suiteFile, path.extname(suiteFile)) + "-report.html");
      fs.writeFileSync(reportPath, html, "utf8");
      openInBrowser(reportPath);
    } catch (error) {
      console.error("[SuiteReport] Failed to generate suite report", error);
    }
  }

  function openInBrowser(reportPath) {
    const childProcess = window.require ? window.require("child_process") : null;
    const electron = window.require ? window.require("electron") : null;
    if (childProcess) {
      try {
        childProcess.execFileSync("open", [reportPath], { timeout: 8000 });
        return;
      } catch (error) {
        console.error("[SuiteReport] Could not open the report", error);
      }
    }
    if (electron && electron.shell && electron.shell.openPath) {
      electron.shell.openPath(reportPath);
    }
  }

  function parseSuite(text) {
    const lines = text.split(/\r?\n/);
    const cases = [];
    let section = null;
    for (let i = 0; i < lines.length; i++) {
      const trimmed = lines[i].trim();
      const sectionMatch = trimmed.match(/^#+\s*-\s*(.+?)\s*-\s*#+\s*$/);
      if (sectionMatch) {
        section = sectionMatch[1].trim();
        continue;
      }
      const commented = /^#\s*-\s*runFlow:\s*$/.test(trimmed);
      const active = /^-\s*runFlow:\s*$/.test(trimmed);
      if (!commented && !active) continue;
      const file = findFile(lines, i + 1, commented);
      if (file && isTestCaseFile(file)) {
        cases.push({
          file: file,
          testCaseId: testCaseIdFromPath(file),
          section: section,
          commentedOut: commented,
        });
      }
    }
    return cases;
  }

  function findFile(lines, start, commented) {
    for (let i = start; i < lines.length; i++) {
      const trimmed = lines[i].trim();
      if (!trimmed) continue;
      if (commented && !trimmed.startsWith("#")) return null;
      if (!commented && trimmed.startsWith("#")) continue;
      const match = trimmed.match(/^#?\s*file:\s*(.+?)\s*$/);
      return match ? match[1].trim().replace(/^['"]|['"]$/g, "") : null;
    }
    return null;
  }

  function isTestCaseFile(file) {
    const normalized = file.replace(/\\/g, "/");
    return /(?:^|.*\/)(C_[A-Za-z0-9_]+)\.ya?ml$/.test(normalized) ||
      normalized.includes("/tests/") ||
      normalized.startsWith("tests/");
  }

  function testCaseIdFromPath(file) {
    const name = file.replace(/\\/g, "/").split("/").pop().replace(/\.ya?ml$/, "");
    return name.startsWith("C_") ? name.replace(/_/g, "-") : name;
  }

  function descriptionFor(suiteFile, caseFile, testCaseId) {
    const resolved = path.resolve(path.dirname(suiteFile), caseFile);
    if (!fs.existsSync(resolved)) return testCaseId;
    const lines = fs.readFileSync(resolved, "utf8").split(/\r?\n/);
    for (const line of lines) {
      const match = line.trim().match(/^#\s*-\s*(C-[A-Z0-9-]+)\s*-\s*(.+?)\s*$/);
      if (match) return match[2].trim();
    }
    return testCaseId;
  }

  function collectExecuted(commandStatuses) {
    return commandStatuses
      .filter(function (command) {
        return command && command.indexParent == null;
      })
      .map(function (command) {
        const description = command.description || command.command || "";
        const match = description.match(/^Run\s+(.+?)(?:\s+when\s+.*)?$/);
        if (!match) return null;
        const source = match[1].trim();
        if (!isTestCaseFile(source)) return null;
        const status = String(command.status || "").toUpperCase();
        const started = command.timestamp;
        const ended = command.endTimestamp;
        return {
          sourceDescription: source,
          status: status === "FAILED" || status === "ERROR" ? "FAILED" : status === "SKIPPED" ? "SKIPPED" : "PASSED",
          durationMs: started && ended ? Math.max(0, ended - started) : null,
          failureMessage: command.error || null,
        };
      })
      .filter(Boolean);
  }

  function pathsMatch(planned, executed) {
    const left = planned.replace(/\\/g, "/").replace(/^\.\//, "");
    const right = executed.replace(/\\/g, "/").replace(/^\.\//, "");
    return left === right || left.endsWith("/" + right) || right.endsWith("/" + left);
  }

  function buildReport(suiteFile, planned, executed, snapshot) {
    const unused = executed.slice();
    const cases = planned.map(function (plan) {
      const description = descriptionFor(suiteFile, plan.file, plan.testCaseId);
      if (plan.commentedOut) {
        return {
          testCaseId: plan.testCaseId,
          description: description,
          section: plan.section,
          status: "SKIPPED",
          durationMs: null,
          details: "Commented out in " + path.basename(suiteFile),
        };
      }
      const matchIndex = unused.findIndex(function (item) {
        return pathsMatch(plan.file, item.sourceDescription);
      });
      if (matchIndex < 0) {
        return {
          testCaseId: plan.testCaseId,
          description: description,
          section: plan.section,
          status: "SKIPPED",
          durationMs: null,
          details: "Not run",
        };
      }
      const match = unused.splice(matchIndex, 1)[0];
      return {
        testCaseId: plan.testCaseId,
        description: description,
        section: plan.section,
        status: match.status,
        durationMs: match.durationMs,
        details: match.status === "FAILED" ? match.failureMessage || "" : match.status === "SKIPPED" ? "Skipped" : "",
      };
    });

    const timestamps = [];
    (snapshot.commandStatuses || []).forEach(function (command) {
      if (command.timestamp) timestamps.push(command.timestamp);
      if (command.endTimestamp) timestamps.push(command.endTimestamp);
    });
    const startedAtMs = timestamps.length ? Math.min.apply(null, timestamps) : snapshot.timestamp || Date.now();
    const endedAtMs = timestamps.length ? Math.max.apply(null, timestamps) : Date.now();

    return {
      suiteName: path.basename(suiteFile, path.extname(suiteFile)),
      suiteFile: suiteFile,
      startedAtMs: startedAtMs,
      durationMs: Math.max(0, endedAtMs - startedAtMs),
      cases: cases,
      total: cases.length,
      passed: cases.filter(function (item) { return item.status === "PASSED"; }).length,
      failed: cases.filter(function (item) { return item.status === "FAILED"; }).length,
      skipped: cases.filter(function (item) { return item.status === "SKIPPED"; }).length,
    };
  }

  function formatDuration(durationMs) {
    const totalSeconds = Math.max(0, Math.floor(durationMs / 1000));
    const hours = Math.floor(totalSeconds / 3600);
    const minutes = Math.floor((totalSeconds % 3600) / 60);
    const seconds = totalSeconds % 60;
    const millis = durationMs % 1000;
    if (hours > 0) return hours + "h " + String(minutes).padStart(2, "0") + "m " + String(seconds).padStart(2, "0") + "s";
    if (minutes > 0) return minutes + "m " + String(seconds).padStart(2, "0") + "s";
    if (durationMs < 1000) return durationMs + "ms";
    return seconds + "." + String(millis).padStart(3, "0") + "s";
  }

  function escapeHtml(value) {
    return String(value || "")
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;");
  }

  function groupCases(cases) {
    const groups = [];
    let current = null;
    cases.forEach(function (caseResult, index) {
      const name = caseResult.section || "Ungrouped";
      if (!current || current.name !== name) {
        current = { name: name, cases: [] };
        groups.push(current);
      }
      current.cases.push({ number: index + 1, result: caseResult });
    });
    return groups;
  }

  function groupStatus(cases) {
    const statuses = {};
    cases.forEach(function (item) { statuses[item.result.status] = true; });
    const names = Object.keys(statuses);
    if (names.length === 1 && names[0] === "PASSED") return "passed";
    if (names.length === 1 && names[0] === "SKIPPED") return "skipped";
    if (names.length === 1 && names[0] === "FAILED") return "failed";
    return "mixed";
  }

  function groupLabel(status) {
    if (status === "passed") return "Passed";
    if (status === "skipped") return "Skipped";
    if (status === "failed") return "Failed";
    return "Mixed";
  }

  function groupCount(cases, status) {
    const total = cases.length;
    const passed = cases.filter(function (item) { return item.result.status === "PASSED"; }).length;
    const skipped = cases.filter(function (item) { return item.result.status === "SKIPPED"; }).length;
    const failed = cases.filter(function (item) { return item.result.status === "FAILED"; }).length;
    if (status === "passed") return '<span class="tally passed">Passed ' + passed + "/" + total + "</span>";
    if (status === "skipped") return '<span class="tally skipped">Skipped ' + skipped + "/" + total + "</span>";
    if (status === "failed") return '<span class="tally failed">Failed ' + failed + "/" + total + "</span>";
    return '<span class="tally passed">Passed ' + passed + "/" + total + "</span>" +
      ' - <span class="tally skipped">Skipped ' + skipped + "/" + total + "</span>" +
      ' - <span class="tally failed">Failed ' + failed + "/" + total + "</span>";
  }

  function renderHtml(report) {
    const groups = groupCases(report.cases).map(function (group) {
      const status = groupStatus(group.cases);
      const expanded = status === "failed" || status === "mixed";
      const caseRows = group.cases.map(function (indexed) {
        const caseResult = indexed.result;
        const statusClass = caseResult.status.toLowerCase();
        const label = caseResult.status === "PASSED" ? "Passed" : caseResult.status === "FAILED" ? "Failed" : "Skipped";
        return (
          '<tr class="' + statusClass + '">' +
          '<td class="num">' + indexed.number + "</td>" +
          '<td class="id">' + escapeHtml(caseResult.testCaseId) + "</td>" +
          "<td>" + escapeHtml(caseResult.description) + "</td>" +
          '<td><span class="badge ' + statusClass + '">' + label + "</span></td>" +
          '<td class="duration">' + (caseResult.durationMs != null ? formatDuration(caseResult.durationMs) : "—") + "</td>" +
          '<td class="details">' + escapeHtml(caseResult.details) + "</td>" +
          "</tr>"
        );
      }).join("");
      return (
        '<details class="group ' + status + '"' + (expanded ? " open" : "") + ">" +
        "<summary><span class=\"group-name\">" + escapeHtml(group.name) + "</span>" +
        '<span class="badge ' + status + '">' + groupLabel(status) + "</span>" +
        '<span class="group-count">' + groupCount(group.cases, status) + "</span></summary>" +
        "<table><tbody>" + caseRows + "</tbody></table></details>"
      );
    }).join("");

    const started = report.startedAtMs ? new Date(report.startedAtMs).toLocaleString() : "";
    const summary =
      '<span class="tally passed">Passed ' + report.passed + "/" + report.total + "</span>" +
      ' - <span class="tally skipped">Skipped ' + report.skipped + "/" + report.total + "</span>" +
      ' - <span class="tally failed">Failed ' + report.failed + "/" + report.total + "</span>";

    return (
      "<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"utf-8\">" +
      "<title>" + escapeHtml(report.suiteName) + " — Maestro Suite Report</title>" +
      "<style>" +
      "body{font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',sans-serif;margin:0;background:#f4f6f8;color:#1f2933}" +
      "header{background:#102a43;color:#fff;padding:28px 36px}" +
      "header h1{margin:0 0 8px;font-size:28px}" +
      "header p{margin:4px 0;color:#d9e2ec}" +
      "main{padding:24px 36px 120px}" +
      "table{width:100%;border-collapse:collapse;background:#fff}" +
      ".columns{box-shadow:0 1px 3px rgba(16,42,67,.12);margin-bottom:8px}" +
      "th:nth-child(1),td:nth-child(1){width:3rem;white-space:nowrap}th:nth-child(2),td:nth-child(2){white-space:nowrap}th:nth-child(4),td:nth-child(4),th:nth-child(5),td:nth-child(5){white-space:nowrap}" +
      "th,td{text-align:left;padding:10px 12px;border-bottom:1px solid #e4e7eb;vertical-align:top}" +
      "th{background:#f0f4f8;font-size:12px;letter-spacing:.04em;text-transform:uppercase;color:#52606d}" +
      "tr.failed{background:#fff5f5}tr.skipped{background:#fffbeb;color:#7c5e10}" +
      "details.group{background:#fff;box-shadow:0 1px 3px rgba(16,42,67,.12);margin-bottom:8px}" +
      "details.group>summary{list-style:none;cursor:pointer;display:flex;align-items:center;gap:12px;padding:12px 16px;font-weight:700;color:#243b53}" +
      "details.group>summary::-webkit-details-marker{display:none}" +
      "details.group>summary::before{content:'▸';width:1rem;color:#52606d}" +
      "details.group[open]>summary::before{content:'▾'}" +
      "details.group.passed>summary{background:#e7f8ee}" +
      "details.group.skipped>summary{background:#fffbeb}" +
      "details.group.failed>summary{background:#fff5f5}" +
      "details.group.mixed>summary{background:#fff4e6}" +
      ".group-name{flex:1}.group-count{font-weight:700;white-space:nowrap}" +
      ".num,.duration{white-space:nowrap;color:#52606d}" +
      ".id{font-family:ui-monospace,SFMono-Regular,Menlo,monospace;font-weight:700;white-space:nowrap}" +
      ".badge{display:inline-block;padding:2px 8px;border-radius:999px;font-size:12px;font-weight:700}" +
      ".badge.passed{background:#d3f9d8;color:#0b6a2b}" +
      ".badge.failed{background:#ffd6d6;color:#9b1c1c}" +
      ".badge.skipped{background:#fde68a;color:#7c5e10}" +
      ".badge.mixed{background:#ffe8cc;color:#9a3412}" +
      ".group-count .tally.passed{color:#0b6a2b}.group-count .tally.skipped{color:#7c5e10}.group-count .tally.failed{color:#9b1c1c}" +
      ".details{color:#7b8794;font-size:13px}" +
      "footer.summary{position:sticky;bottom:0;background:#102a43;color:#fff;padding:16px 36px;display:flex;justify-content:space-between;gap:16px;flex-wrap:wrap;font-size:18px;font-weight:700}" +
      "footer.summary .tally.passed{color:#3ddc84}footer.summary .tally.skipped{color:#f5d90a}footer.summary .tally.failed{color:#ff6b6b}" +
      "</style></head><body>" +
      "<header><h1>" + escapeHtml(report.suiteName) + " report</h1>" +
      "<p>Suite file: " + escapeHtml(report.suiteFile) + "</p>" +
      (started ? "<p>Started: " + escapeHtml(started) + "</p>" : "") +
      "<p>Tests in this suite: " + report.total + "</p></header>" +
      "<main><table class=\"columns\"><thead><tr><th>#</th><th>Test Case ID</th><th>Description</th><th>Status</th><th>Duration</th><th>Details</th></tr></thead></table>" +
      groups +
      "</main>" +
      "<footer class=\"summary\"><div>Duration: " + escapeHtml(formatDuration(report.durationMs)) + "</div><div>" + summary + "</div></footer>" +
      "</body></html>"
    );
  }
})();
