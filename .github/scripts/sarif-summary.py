#!/usr/bin/env python3
"""Print a Markdown summary of one or more SARIF files (for $GITHUB_STEP_SUMMARY).

Usage: sarif-summary.py "<title>" <file.sarif> [<file.sarif> ...]
"""
import collections
import glob
import json
import os
import sys

MAX_FINDINGS = 25
MAX_RULES = 15
LEVELS = ("error", "warning", "note", "none")


def cell(text, limit=140):
    text = " ".join(str(text or "").split()).replace("|", "\\|")
    return text if len(text) <= limit else text[: limit - 1] + "…"


def load(paths):
    findings = []
    files = []
    for pattern in paths:
        files += glob.glob(pattern)
    for path in sorted(files):
        with open(path, encoding="utf-8") as handle:
            sarif = json.load(handle)
        for run in sarif.get("runs", []):
            tool = run.get("tool", {}).get("driver", {}).get("name", "?")
            rules = {rule.get("id"): rule for rule in run.get("tool", {}).get("driver", {}).get("rules", [])}
            for result in run.get("results", []):
                rule_id = result.get("ruleId", "?")
                rule = rules.get(rule_id, {})
                level = result.get("level") or rule.get("defaultConfiguration", {}).get("level") or "warning"
                location = (result.get("locations") or [{}])[0].get("physicalLocation", {})
                uri = location.get("artifactLocation", {}).get("uri", "?")
                line = location.get("region", {}).get("startLine")
                findings.append({
                    "tool": tool,
                    "level": level,
                    "rule": rule_id,
                    "where": f"{uri}:{line}" if line else uri,
                    "message": result.get("message", {}).get("text", ""),
                })
    return files, findings


def main():
    title, paths = sys.argv[1], sys.argv[2:]
    files, findings = load(paths)
    repo = os.environ.get("GITHUB_REPOSITORY")
    server = os.environ.get("GITHUB_SERVER_URL", "https://github.com")

    print(f"## {title}\n")
    if not files:
        print("No SARIF file was produced, so there is nothing to summarize. Check the logs of the previous step.")
        return
    if not findings:
        print(f"✅ **No findings** in {len(files)} SARIF file(s).")
    else:
        by_level = collections.Counter(f["level"] for f in findings)
        counts = ", ".join(f"{by_level[l]} {l}" for l in LEVELS if by_level[l])
        print(f"**{len(findings)} finding(s)**: {counts}\n")

        order = {l: i for i, l in enumerate(LEVELS)}
        by_rule = collections.Counter((f["level"], f["rule"]) for f in findings)
        print("### By rule\n\n| Level | Rule | Count |\n|---|---|---|")
        for (level, rule), count in sorted(by_rule.items(), key=lambda kv: (order.get(kv[0][0], 9), -kv[1]))[:MAX_RULES]:
            print(f"| {level} | `{cell(rule, 80)}` | {count} |")

        print(f"\n### Findings (first {min(len(findings), MAX_FINDINGS)} of {len(findings)})\n")
        print("| Level | Rule | Location | Message |\n|---|---|---|---|")
        for f in sorted(findings, key=lambda f: order.get(f["level"], 9))[:MAX_FINDINGS]:
            print(f"| {f['level']} | `{cell(f['rule'], 60)}` | `{cell(f['where'], 70)}` | {cell(f['message'])} |")
    if repo:
        print(f"\n[Open code scanning alerts]({server}/{repo}/security/code-scanning) · the full SARIF is attached to this run as an artifact.")


if __name__ == "__main__":
    main()
