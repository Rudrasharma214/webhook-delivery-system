#!/usr/bin/env python3
"""Summarize one or more SARIF files.

Prints a Markdown summary to stdout (append it to $GITHUB_STEP_SUMMARY) and, with --html,
also writes a self-contained HTML report.

Usage: sarif-summary.py [--html report.html] "<title>" <file.sarif> [<file.sarif> ...]
"""
import argparse
import collections
import datetime
import glob
import html
import json
import os

MAX_MD_FINDINGS = 25
MAX_MD_RULES = 15
MAX_HTML_FINDINGS = 2000
LEVELS = ("error", "warning", "note", "none")
ORDER = {level: index for index, level in enumerate(LEVELS)}


def cell(text, limit=140):
    text = " ".join(str(text or "").split()).replace("|", "\\|")
    return text if len(text) <= limit else text[: limit - 1] + "…"


def load(patterns):
    files = []
    for pattern in patterns:
        files += glob.glob(pattern)
    findings = []
    for path in sorted(files):
        with open(path, encoding="utf-8") as handle:
            sarif = json.load(handle)
        for run in sarif.get("runs", []):
            driver = run.get("tool", {}).get("driver", {})
            rules = {rule.get("id"): rule for rule in driver.get("rules", [])}
            for result in run.get("results", []):
                rule_id = result.get("ruleId", "?")
                rule = rules.get(rule_id, {})
                level = result.get("level") or rule.get("defaultConfiguration", {}).get("level") or "warning"
                location = (result.get("locations") or [{}])[0].get("physicalLocation", {})
                uri = location.get("artifactLocation", {}).get("uri", "?")
                line = location.get("region", {}).get("startLine")
                findings.append({
                    "tool": driver.get("name", "?"),
                    "level": level,
                    "rule": rule_id,
                    "where": f"{uri}:{line}" if line else uri,
                    "message": result.get("message", {}).get("text", ""),
                })
    findings.sort(key=lambda f: (ORDER.get(f["level"], 9), f["where"]))
    return files, findings


def code_scanning_url():
    repo = os.environ.get("GITHUB_REPOSITORY")
    server = os.environ.get("GITHUB_SERVER_URL", "https://github.com")
    return f"{server}/{repo}/security/code-scanning" if repo else None


def markdown(title, files, findings):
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
        by_rule = collections.Counter((f["level"], f["rule"]) for f in findings)
        print("### By rule\n\n| Level | Rule | Count |\n|---|---|---|")
        for (level, rule), count in sorted(by_rule.items(), key=lambda kv: (ORDER.get(kv[0][0], 9), -kv[1]))[:MAX_MD_RULES]:
            print(f"| {level} | `{cell(rule, 80)}` | {count} |")
        print(f"\n### Findings (first {min(len(findings), MAX_MD_FINDINGS)} of {len(findings)})\n")
        print("| Level | Rule | Location | Message |\n|---|---|---|---|")
        for f in findings[:MAX_MD_FINDINGS]:
            print(f"| {f['level']} | `{cell(f['rule'], 60)}` | `{cell(f['where'], 70)}` | {cell(f['message'])} |")
    url = code_scanning_url()
    if url:
        print(f"\n[Open code scanning alerts]({url}) · the full HTML report is attached to this run as an artifact.")


CSS = """
body{font:15px/1.5 -apple-system,Segoe UI,Roboto,sans-serif;margin:0;background:#f6f8fa;color:#1f2328}
main{max-width:1100px;margin:0 auto;padding:32px 24px}
h1{margin:0 0 4px;font-size:26px} h2{margin:32px 0 12px;font-size:18px}
.meta{color:#59636e;font-size:13px;margin-bottom:24px} .meta a{color:#0969da}
.cards{display:flex;gap:12px;flex-wrap:wrap}
.card{background:#fff;border:1px solid #d1d9e0;border-radius:8px;padding:14px 20px;min-width:120px}
.card b{display:block;font-size:28px;line-height:1.1} .card span{color:#59636e;font-size:13px}
.ok{background:#dafbe1;border:1px solid #4ac26b;border-radius:8px;padding:16px 20px;font-weight:600}
table{width:100%;border-collapse:collapse;background:#fff;border:1px solid #d1d9e0;border-radius:8px;overflow:hidden}
th,td{text-align:left;padding:8px 12px;border-bottom:1px solid #d1d9e0;vertical-align:top;font-size:14px}
th{background:#f6f8fa} tr:last-child td{border-bottom:0}
code{font:13px ui-monospace,SFMono-Regular,Menlo,monospace;word-break:break-all}
.badge{display:inline-block;padding:1px 8px;border-radius:12px;font-size:12px;font-weight:600}
.error{background:#ffebe9;color:#cf222e}.warning{background:#fff8c5;color:#9a6700}
.note,.none{background:#ddf4ff;color:#0969da}
.note-text{color:#59636e;font-size:13px;margin-top:8px}
"""


def render_html(title, files, findings):
    esc = html.escape
    env = os.environ
    repo, sha, run = env.get("GITHUB_REPOSITORY"), env.get("GITHUB_SHA", "")[:7], env.get("GITHUB_RUN_ID")
    server = env.get("GITHUB_SERVER_URL", "https://github.com")
    meta = [datetime.datetime.now(datetime.timezone.utc).strftime("Generated %Y-%m-%d %H:%M UTC")]
    if repo:
        meta.append(esc(repo))
    if sha:
        meta.append(f"commit <code>{esc(sha)}</code>")
    if repo and run:
        meta.append(f'<a href="{server}/{repo}/actions/runs/{esc(run)}">workflow run</a>')
    url = code_scanning_url()
    if url:
        meta.append(f'<a href="{url}">code scanning alerts</a>')

    out = [f"<!doctype html><html lang='en'><head><meta charset='utf-8'><title>{esc(title)}</title>",
           f"<style>{CSS}</style></head><body><main><h1>{esc(title)}</h1>",
           f"<div class='meta'>{' · '.join(meta)}</div>"]
    if not files:
        out.append("<div class='card'>No SARIF file was produced, so there is nothing to report. "
                   "Check the logs of the scan step.</div>")
    elif not findings:
        out.append(f"<div class='ok'>✅ No findings ({len(files)} SARIF file(s) analyzed)</div>")
    else:
        by_level = collections.Counter(f["level"] for f in findings)
        out.append("<div class='cards'>")
        out.append(f"<div class='card'><b>{len(findings)}</b><span>findings</span></div>")
        out += [f"<div class='card'><b>{by_level[l]}</b><span>{l}</span></div>" for l in LEVELS if by_level[l]]
        out.append("</div><h2>By rule</h2><table><tr><th>Level</th><th>Rule</th><th>Count</th></tr>")
        by_rule = collections.Counter((f["level"], f["rule"]) for f in findings)
        for (level, rule), count in sorted(by_rule.items(), key=lambda kv: (ORDER.get(kv[0][0], 9), -kv[1])):
            out.append(f"<tr><td><span class='badge {esc(level)}'>{esc(level)}</span></td>"
                       f"<td><code>{esc(rule)}</code></td><td>{count}</td></tr>")
        out.append("</table><h2>Findings</h2><table><tr><th>Level</th><th>Rule</th><th>Location</th><th>Message</th></tr>")
        for f in findings[:MAX_HTML_FINDINGS]:
            out.append(f"<tr><td><span class='badge {esc(f['level'])}'>{esc(f['level'])}</span></td>"
                       f"<td><code>{esc(f['rule'])}</code></td><td><code>{esc(f['where'])}</code></td>"
                       f"<td>{esc(f['message'])}</td></tr>")
        out.append("</table>")
        if len(findings) > MAX_HTML_FINDINGS:
            out.append(f"<p class='note-text'>Showing the first {MAX_HTML_FINDINGS} of {len(findings)} findings.</p>")
    out.append("</main></body></html>")
    return "".join(out)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--html", help="also write a self-contained HTML report to this path")
    parser.add_argument("title")
    parser.add_argument("sarif", nargs="+")
    args = parser.parse_args()

    files, findings = load(args.sarif)
    markdown(args.title, files, findings)
    if args.html:
        os.makedirs(os.path.dirname(os.path.abspath(args.html)), exist_ok=True)
        with open(args.html, "w", encoding="utf-8") as handle:
            handle.write(render_html(args.title, files, findings))


if __name__ == "__main__":
    main()
