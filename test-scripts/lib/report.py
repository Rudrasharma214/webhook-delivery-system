#!/usr/bin/env python3
"""Turns the result log of a test script into one self-contained HTML report made of tables.

Usage: report.py <log> <title> <started epoch> <exit code> <output html>
Each log line is tab separated and starts with a kind: meta, section, pass, fail, note, thead, trow.
"""
import datetime
import html
import json
import re
import sys
import time

log_path, title, started, exit_code, out_path = sys.argv[1:6]
exit_code = int(exit_code)
duration = max(0, int(time.time()) - int(started))
esc = html.escape

sections = []  # each: {"name", "items": [(kind, text, detail, http)], "tables": [{"head", "rows"}]}; http is a dict or None
meta = []


def current():
    if not sections:
        sections.append({"name": "General", "items": [], "tables": []})
    return sections[-1]


for line in open(log_path, encoding="utf-8"):
    fields = line.rstrip("\n").split("\t")
    kind, rest = fields[0], fields[1:]
    if kind == "meta" and len(rest) >= 2:
        meta.append((rest[0], rest[1]))
    elif kind == "section" and rest:
        sections.append({"name": rest[0], "items": [], "tables": []})
    elif kind in ("pass", "fail", "note") and rest:
        http = None
        if len(rest) >= 9 and rest[2]:
            http = {"method": rest[2], "path": rest[3], "tenant": rest[4], "request": rest[5], "status": rest[6],
                    "response": rest[7], "headers": rest[8] if len(rest) > 8 else ""}
        current()["items"].append((kind, rest[0], rest[1] if len(rest) > 1 else "", http))
    elif kind == "thead":
        current()["tables"].append({"head": rest, "rows": []})
    elif kind == "trow":
        sec = current()
        if not sec["tables"]:
            sec["tables"].append({"head": [], "rows": []})
        sec["tables"][-1]["rows"].append(rest)


def counts(section):
    passed = sum(1 for k, _, _, _ in section["items"] if k == "pass")
    failed = sum(1 for k, _, _, _ in section["items"] if k == "fail")
    return passed, failed


passed = sum(counts(s)[0] for s in sections)
failed = sum(counts(s)[1] for s in sections)
has_rows = any(t["rows"] for s in sections for t in s["tables"])

if failed or exit_code != 0:
    status, cls = "FAILED", "bad"
elif passed:
    status, cls = "PASSED", "good"
elif has_rows:
    status, cls = "COMPLETED", "good"
else:
    status, cls = "NO RESULTS", "warn"

now = datetime.datetime.now()
generated = f"{now.day} {now:%B %Y} at {now:%I:%M %p}".replace(" 0", " ")
took = f"{duration // 60} min {duration % 60:02d} s" if duration >= 60 else f"{duration} s"


def split_status(text):
    """'create tenant 1 [201]' -> ('create tenant 1', '201')."""
    m = re.search(r"\s*\[(\d{3})\]\s*$", text)
    return (text[: m.start()], m.group(1)) if m else (text, "")


def codes_cell(text):
    """Colours the status codes of a throughput row: 2xx green, anything else red."""
    parts = []
    for token in text.split():
        m = re.match(r"(\d{3})x(\d+)$", token)
        ok = bool(m) and m.group(1).startswith("2")
        parts.append(f'<span class="{"c-ok" if ok else "c-bad"}">{esc(token)}</span>')
    return " ".join(parts)


def render_data_table(t):
    head = t["head"]
    code_col = next((i for i, h in enumerate(head) if "status code" in h.lower()), None)
    out = ['<table class="grid">']
    if head:
        out.append("<thead><tr>" + "".join(f"<th>{esc(h)}</th>" for h in head) + "</tr></thead>")
    out.append("<tbody>")
    for row in t["rows"]:
        cells = "".join(f"<td>{codes_cell(c) if i == code_col else esc(c)}</td>" for i, c in enumerate(row))
        out.append(f"<tr>{cells}</tr>")
    out.append("</tbody></table>")
    return "".join(out)


SECRET_FIELDS = {"apikey", "secret"}
MAX_CHARS = 1500


def hide_secrets(value):
    """API keys and webhook secrets are shown only partly, so a report is safe to share."""
    if isinstance(value, dict):
        return {k: (v[:8] + "... (hidden)" if k.lower() in SECRET_FIELDS and isinstance(v, str) and len(v) > 8
                    else hide_secrets(v)) for k, v in value.items()}
    if isinstance(value, list):
        return [hide_secrets(v) for v in value]
    return value


def json_cell(text, headers=""):
    """Request or response data: pretty JSON when it is JSON, the plain text otherwise."""
    text = (text or "").strip()
    shown = ""
    if text:
        try:
            shown = json.dumps(hide_secrets(json.loads(text)), indent=2, ensure_ascii=False)
        except ValueError:
            shown = text
    if len(shown) > MAX_CHARS:
        shown = shown[:MAX_CHARS] + f"\n... ({len(shown) - MAX_CHARS} more characters)"
    lines = [h.strip() for h in headers.split(";") if h.strip()]
    head = "".join(f'<div class="hdr">{esc(h)}</div>' for h in lines)
    if not shown and not head:
        return '<span class="none">&mdash;</span>'
    body = f'<pre class="json">{esc(shown)}</pre>' if shown else ""
    return head + body


def method_tag(method):
    return f'<span class="method m-{esc(method.lower())}">{esc(method)}</span>'


def render_checks_table(items):
    with_http = any(http for _, _, _, http in items)
    rows = []
    number = 0
    for kind, text, detail, http in items:
        columns = 8 if with_http else 4
        if kind == "note":
            span = columns - 2
            rows.append(f'<tr class="note"><td></td><td colspan="{span}">{esc(text)}</td><td><span class="tag info">NOTE</span></td></tr>')
            continue
        number += 1
        name, expected = split_status(text)
        extra = f'<div class="detail">{esc(detail)}</div>' if detail else ""
        tag = '<span class="tag good">PASS</span>' if kind == "pass" else '<span class="tag bad">FAIL</span>'
        if not with_http:
            rows.append(
                f'<tr class="{kind}"><td class="num">{number}</td><td>{esc(name)}{extra}</td>'
                f'<td class="http">{esc(expected) or "&mdash;"}</td><td>{tag}</td></tr>'
            )
            continue
        if http:
            tenant = esc(http["tenant"]) if http["tenant"] else '<span class="none">&mdash;</span>'
            api = f'{method_tag(http["method"])}<div class="path">{esc(http["path"])}</div>'
            request = json_cell(http["request"], http["headers"])
            response = json_cell(http["response"])
            status = esc(http["status"]) or "&mdash;"
        else:
            tenant = api = request = response = '<span class="none">&mdash;</span>'
            status = '<span class="none">&mdash;</span>'
        rows.append(
            f'<tr class="{kind}"><td class="num">{number}</td><td class="what">{esc(name)}{extra}</td>'
            f'<td class="tenant">{tenant}</td><td class="api">{api}</td><td>{request}</td><td>{response}</td>'
            f'<td class="http"><strong>{status}</strong></td><td class="res">{tag}</td></tr>'
        )
    if with_http:
        head = ('<th class="num">No.</th><th>Check</th><th>Tenant ID</th><th>API</th><th>Request data</th>'
                '<th>Response data</th><th class="http">HTTP status</th><th class="res">Result</th>')
        return f'<table class="grid checks wide"><thead><tr>{head}</tr></thead><tbody>{"".join(rows)}</tbody></table>'
    head = '<th class="num">No.</th><th>Check</th><th class="http">HTTP status</th><th class="res">Result</th>'
    return f'<table class="grid checks"><thead><tr>{head}</tr></thead><tbody>{"".join(rows)}</tbody></table>'


def render_section(index, s):
    p, f = counts(s)
    pills = ""
    if p:
        pills += f'<span class="tag good">{p} passed</span>'
    if f:
        pills += f'<span class="tag bad">{f} failed</span>'
    body = render_checks_table(s["items"]) if s["items"] else ""
    body += "".join(render_data_table(t) for t in s["tables"])
    return (
        f'<section class="block" id="sec-{index}"><h2><span>{esc(s["name"])}</span>'
        f'<span class="pills">{pills}</span></h2>{body}</section>'
    )


# ---------------------------------------------------------------------------------- page parts

cards = ""
total = passed + failed
if total:
    cards += f'<div class="card"><div class="big">{total}</div><div class="label">Checks</div></div>'
    cards += f'<div class="card good"><div class="big">{passed}</div><div class="label">Passed</div></div>'
    cards += f'<div class="card {"bad" if failed else ""}"><div class="big">{failed}</div><div class="label">Failed</div></div>'
else:
    rows_total = sum(len(t["rows"]) for s in sections for t in s["tables"])
    cards += f'<div class="card"><div class="big">{rows_total}</div><div class="label">Rows measured</div></div>'
cards += f'<div class="card"><div class="big">{esc(took)}</div><div class="label">Run time</div></div>'

meta_block = ""
if meta:
    meta_rows = "".join(f"<tr><th>{esc(k)}</th><td>{esc(v)}</td></tr>" for k, v in meta)
    meta_block = f'<table class="meta">{meta_rows}</table>'

failure_block = ""
failures = [(s["name"], text, detail, http) for s in sections for k, text, detail, http in s["items"] if k == "fail"]
if failures:
    fail_http = any(http for _, _, _, http in failures)
    fail_rows = ""
    for i, (name, text, detail, http) in enumerate(failures, 1):
        label, _ = split_status(text)
        if fail_http and http:
            tenant = esc(http["tenant"]) if http["tenant"] else '<span class="none">&mdash;</span>'
            more = (f'<td class="tenant">{tenant}</td><td class="api">{method_tag(http["method"])}<div class="path">{esc(http["path"])}</div></td>'
                    f'<td>{json_cell(http["request"], http["headers"])}</td><td>{json_cell(http["response"])}</td>'
                    f'<td class="http"><strong>{esc(http["status"]) or "&mdash;"}</strong></td>')
        elif fail_http:
            more = '<td></td><td></td><td></td><td></td><td></td>'
        else:
            more = ""
        fail_rows += (f'<tr class="fail"><td class="num">{i}</td><td>{esc(name)}</td><td>{esc(label)}</td>{more}'
                      f'<td class="detail">{esc(detail)}</td></tr>')
    if fail_http:
        head = ('<th class="num">No.</th><th>Section</th><th>Check</th><th>Tenant ID</th><th>API</th><th>Request data</th>'
                '<th>Response data</th><th class="http">HTTP status</th><th>What went wrong</th>')
        table_class = "grid wide failwide"
    else:
        head = '<th class="num">No.</th><th>Section</th><th>Check</th><th>What went wrong</th>'
        table_class = "grid"
    failure_block = (
        f'<section class="block failures"><h2><span>Failed checks</span><span class="pills"><span class="tag bad">{len(failures)}</span></span></h2>'
        f'<table class="{table_class}"><thead><tr>{head}</tr></thead><tbody>{fail_rows}</tbody></table></section>'
    )

overview_block = ""
check_sections = [(i, s) for i, s in enumerate(sections) if s["items"]]
if len(check_sections) > 1:
    ov_rows = ""
    for i, s in check_sections:
        p, f = counts(s)
        result = '<span class="tag bad">FAIL</span>' if f else '<span class="tag good">PASS</span>'
        ov_rows += (
            f'<tr><td><a href="#sec-{i}">{esc(s["name"])}</a></td><td class="num">{p + f}</td>'
            f'<td class="num">{p}</td><td class="num">{f}</td><td class="res">{result}</td></tr>'
        )
    ov_rows += (
        f'<tr class="total"><td>Total</td><td class="num">{total}</td><td class="num">{passed}</td>'
        f'<td class="num">{failed}</td><td class="res"><span class="tag {"bad" if failed else "good"}">{"FAIL" if failed else "PASS"}</span></td></tr>'
    )
    overview_block = (
        '<section class="block"><h2><span>Summary by section</span></h2>'
        '<table class="grid"><thead><tr><th>Section</th><th class="num">Checks</th><th class="num">Passed</th>'
        f'<th class="num">Failed</th><th class="res">Result</th></tr></thead><tbody>{ov_rows}</tbody></table></section>'
    )

sections_html = "".join(render_section(i, s) for i, s in enumerate(sections)) or (
    "<p>No results were recorded. The script stopped before running any check.</p>"
)

page = f"""<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>{esc(title)}</title>
<style>
  :root {{ --good:#166534; --good-bg:#dcfce7; --bad:#991b1b; --bad-bg:#fee2e2; --warn:#854d0e; --warn-bg:#fef3c7;
          --ink:#0f172a; --muted:#64748b; --line:#e2e8f0; --bg:#f1f5f9; --head:#f8fafc; }}
  * {{ box-sizing:border-box; }}
  body {{ margin:0; background:var(--bg); color:var(--ink); font:15px/1.5 -apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,sans-serif; }}
  main {{ max-width:1500px; margin:0 auto; padding:32px 20px 64px; }}
  header {{ display:flex; align-items:center; gap:14px; flex-wrap:wrap; }}
  h1 {{ margin:0; font-size:28px; }}
  .badge {{ padding:5px 16px; border-radius:999px; font-weight:800; font-size:14px; letter-spacing:.05em; }}
  .badge.good {{ background:var(--good-bg); color:var(--good); }} .badge.bad {{ background:var(--bad-bg); color:var(--bad); }}
  .badge.warn {{ background:var(--warn-bg); color:var(--warn); }}
  .sub {{ color:var(--muted); margin:6px 0 22px; }}
  .cards {{ display:flex; gap:12px; flex-wrap:wrap; margin-bottom:24px; }}
  .card {{ background:#fff; border:1px solid var(--line); border-radius:10px; padding:14px 22px; min-width:140px; }}
  .card .big {{ font-size:28px; font-weight:800; }} .card .label {{ color:var(--muted); font-size:13px; }}
  .card.good .big {{ color:var(--good); }} .card.bad .big {{ color:var(--bad); }}
  table.meta {{ border-collapse:collapse; margin:0 0 24px; }}
  table.meta th {{ text-align:left; color:var(--muted); font-weight:500; padding:2px 18px 2px 0; }}
  .block {{ background:#fff; border:1px solid var(--line); border-radius:10px; margin-bottom:20px; overflow:hidden; }}
  .block > h2 {{ margin:0; padding:14px 18px; font-size:18px; display:flex; justify-content:space-between; gap:12px; border-bottom:1px solid var(--line); }}
  .block.failures {{ border-color:#fca5a5; }} .block.failures > h2 {{ background:var(--bad-bg); color:var(--bad); }}
  .pills {{ display:flex; gap:6px; }}
  table.grid {{ width:100%; border-collapse:collapse; }}
  table.grid th {{ text-align:left; background:var(--head); color:var(--muted); font-size:12.5px; font-weight:700; text-transform:uppercase;
                   letter-spacing:.04em; padding:9px 18px; border-bottom:1px solid var(--line); }}
  table.grid td {{ padding:9px 18px; border-bottom:1px solid var(--line); vertical-align:top; }}
  table.grid tbody tr:last-child td {{ border-bottom:0; }}
  table.grid tbody tr:nth-child(even) {{ background:#fcfdff; }}
  table.grid tbody tr:hover {{ background:#f1f5f9; }}
  table.grid tr.fail td {{ background:var(--bad-bg); }}
  table.grid tr.total td {{ font-weight:700; background:var(--head); }}
  table.grid tr.note td {{ color:var(--muted); font-style:italic; }}
  .num {{ width:70px; text-align:right; color:var(--muted); font-variant-numeric:tabular-nums; }}
  td.num {{ color:var(--ink); }} table.checks td.num {{ color:var(--muted); }}
  .http {{ width:130px; font-variant-numeric:tabular-nums; }} .res {{ width:110px; }}
  .detail {{ font:12.5px/1.4 ui-monospace,SFMono-Regular,Menlo,monospace; color:#7f1d1d; margin-top:3px; word-break:break-word; }}
  td.detail {{ margin:0; }}
  .tag {{ display:inline-block; padding:2px 10px; border-radius:999px; font-size:12.5px; font-weight:800; letter-spacing:.03em; }}
  .tag.good {{ background:var(--good-bg); color:var(--good); }} .tag.bad {{ background:var(--bad-bg); color:var(--bad); }}
  .tag.info {{ background:var(--line); color:var(--muted); }}
  .c-ok {{ color:var(--good); font-weight:700; }} .c-bad {{ color:var(--bad); font-weight:800; }}
  table.grid th.num {{ text-align:right; }}
  table.wide.failwide th:nth-child(2) {{ width:11%; }} table.wide.failwide th:nth-child(3) {{ width:13%; }} table.wide.failwide th:nth-child(4) {{ width:8%; }}
  table.wide.failwide th:nth-child(5) {{ width:9%; }} table.wide.failwide th:nth-child(6), table.wide.failwide th:nth-child(7) {{ width:16%; }}
  table.wide.failwide th.http {{ width:6%; }} table.wide.failwide th:nth-child(9) {{ width:auto; }}
  table.wide {{ table-layout:fixed; }}
  table.wide th, table.wide td {{ padding:8px 10px; }}
  table.wide th.num, table.wide td.num {{ width:46px; }}
  table.wide th:nth-child(2) {{ width:17%; }} table.wide th:nth-child(3) {{ width:9%; }} table.wide th:nth-child(4) {{ width:12%; }}
  table.wide th:nth-child(5), table.wide th:nth-child(6) {{ width:20%; }} table.wide th.http {{ width:7%; }} table.wide th.res {{ width:7%; }}
  td.what {{ word-break:break-word; }} td.tenant {{ font:12.5px ui-monospace,SFMono-Regular,Menlo,monospace; word-break:break-all; }}
  td.api .path {{ font:12.5px ui-monospace,SFMono-Regular,Menlo,monospace; word-break:break-all; margin-top:3px; }}
  .method {{ display:inline-block; padding:1px 8px; border-radius:6px; font-size:12px; font-weight:800; color:#fff; background:#64748b; }}
  .m-get {{ background:#2563eb; }} .m-post {{ background:#16a34a; }} .m-put {{ background:#d97706; }}
  .m-delete {{ background:#dc2626; }} .m-patch {{ background:#7c3aed; }} .m-options {{ background:#475569; }}
  pre.json {{ margin:0; max-height:170px; overflow:auto; background:#f8fafc; border:1px solid var(--line); border-radius:6px;
             padding:6px 8px; font:11.5px/1.4 ui-monospace,SFMono-Regular,Menlo,monospace; white-space:pre-wrap; word-break:break-word; }}
  .hdr {{ font:11.5px ui-monospace,SFMono-Regular,Menlo,monospace; color:#475569; margin-bottom:3px; word-break:break-all; }}
  .none {{ color:#94a3b8; }}
  a {{ color:#1d4ed8; text-decoration:none; }} a:hover {{ text-decoration:underline; }}
</style>
</head>
<body>
<main>
<header><h1>{esc(title)}</h1><span class="badge {cls}">{status}</span></header>
<p class="sub">Generated on {esc(generated)}</p>
<div class="cards">{cards}</div>
{meta_block}
{failure_block}
{overview_block}
{sections_html}
</main>
</body>
</html>
"""

with open(out_path, "w", encoding="utf-8") as out:
    out.write(page)
