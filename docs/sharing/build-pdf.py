#!/usr/bin/env python3
"""Build a print-ready PDF from docs/sharing/agent-framework-sharing.md.

Dependencies:
    pip install weasyprint markdown pygments
    graphviz is NOT required (the ReAct diagram is hand-written SVG).

Usage:
    python3 build-pdf.py [input.md] [output.pdf]
"""
import html
import re
import sys
from pathlib import Path

import markdown
from pygments.formatters import HtmlFormatter

ROOT = Path(__file__).resolve().parents[2]  # project root when placed at docs/sharing/
DEFAULT_MD = ROOT / "docs" / "sharing" / "agent-framework-sharing.md"
DEFAULT_PDF = ROOT / "docs" / "sharing" / "agent-framework-sharing.pdf"

REACT_SVG = """
<svg viewBox="0 0 720 196" xmlns="http://www.w3.org/2000/svg" class="react-svg">
  <defs>
    <style>
      .bx { fill:#ffffff; stroke:#b6c6e3; stroke-width:1.2; }
      .bx-hi { fill:#eff6ff; stroke:#93b4f5; }
      .bx-teal { fill:#f0fdfa; stroke:#8fd3c7; }
      .t { font-family:'Noto Sans CJK SC',sans-serif; font-size:12.5px; fill:#1f2937; text-anchor:middle; }
      .lbl { font-family:'Noto Sans CJK SC',sans-serif; font-size:9.5px; fill:#4b5563; text-anchor:middle; }
      .edge { stroke:#7c8da6; stroke-width:1.25; fill:none; }
      .tip { fill:#7c8da6; }
    </style>
  </defs>

  <!-- boxes -->
  <rect class="bx" x="14" y="48" width="112" height="44" rx="9"/>
  <text class="t" x="70" y="75">用户问题</text>

  <rect class="bx bx-hi" x="182" y="48" width="112" height="44" rx="9"/>
  <text class="t" x="238" y="75">模型推理</text>

  <rect class="bx bx-teal" x="350" y="48" width="112" height="44" rx="9"/>
  <text class="t" x="406" y="75">执行工具</text>

  <rect class="bx bx-hi" x="518" y="48" width="112" height="44" rx="9"/>
  <text class="t" x="574" y="75">最终回答</text>

  <!-- arrows: 用户问题 -> 模型推理 -->
  <path class="edge" d="M128,70 L170,70"/>
  <polygon class="tip" points="170,65 179,70 170,75"/>

  <!-- 模型推理 -> 执行工具 -->
  <path class="edge" d="M296,70 L338,70"/>
  <polygon class="tip" points="338,65 347,70 338,75"/>
  <text class="lbl" x="320" y="62">需要工具</text>

  <!-- 执行工具 -> 模型推理 (loop back, below) -->
  <path class="edge" d="M406,92 C392,140 256,140 240,110"/>
  <polygon class="tip" points="235,112 240,102 245,112"/>
  <rect x="291" y="111" width="62" height="17" fill="#ffffff"/>
  <text class="lbl" x="322" y="124">观察结果</text>

  <!-- 模型推理 -> 最终回答 (over the tool box) -->
  <path class="edge" d="M238,46 C270,8 542,8 574,40"/>
  <polygon class="tip" points="569,40 574,50 579,40"/>
  <rect x="375" y="22" width="62" height="17" fill="#ffffff"/>
  <text class="lbl" x="406" y="35">信息足够</text>
</svg>
"""


def arch_diagram_html() -> str:
    def layer(code: str, name: str, note: str, tone: str, nodes: list[tuple[str, str]]) -> str:
        cells = "".join(
            f'<td><div class="node {tone}">{title}<small>{sub}</small></div></td>'
            if sub else f'<td><div class="node {tone}">{title}</div></td>'
            for title, sub in nodes
        )
        note_html = f'<small>{note}</small>' if note else ""
        return f"""
        <table class="arch-row">
          <tr>
            <td class="arch-label {tone}"><span class="code">{code}</span><span class="name">{name}</span>{note_html}</td>
            <td class="arch-cells"><table class="nodes cols-{len(nodes)}"><tr>{cells}</tr></table></td>
          </tr>
        </table>"""

    arrow = '<div class="arch-arrow">▼</div>'
    return f"""
    <figure class="diagram">
      <div class="arch">
        {layer("L1", "接入层", "", "tone-blue", [
            ("Web UI / API 调用方", ""),
            ("FinXScopeFilter", "traceId / userId / sessionId → MDC"),
            ("SSE（旧协议）/ AG-UI 事件流", ""),
        ])}
        {arrow}
        {layer("L2", "网关治理层", "FinXScopeGateway", "tone-indigo", [
            ("输入安全", "Prompt 注入 / 敏感词"),
            ("意图引擎", "NER → 改写 → 意图树 → 技能映射"),
            ("权限与路由", "User-Agent-Skill 三级权限"),
            ("三层记忆装配", "STM / LTM / UserProfile"),
        ])}
        {arrow}
        {layer("L3", "Agent 执行层", "", "tone-teal", [
            ("ReactAgent", ""),
            ("Skills", "YAML / SKILL.md + 脚本 / @Tool"),
            ("MCP 工具", ""),
            ("TodoList 工具", ""),
        ])}
        {arrow}
        {layer("L4", "支撑层", "", "tone-slate", [
            ("记忆持久化", "data/finxscope/"),
            ("审计", "audit.jsonl"),
            ("可观测", "biz.jsonl / MetricsRegistry"),
            ("配置热更新", "意图树 / YAML 技能 / 版本回滚"),
        ])}
      </div>
      <figcaption>图 2&nbsp;&nbsp;本地 FinXScope 底座的分层结构与请求链路（支撑层通过记忆写入、审计、指标和配置热更新与上层关联）</figcaption>
    </figure>"""


CSS = r"""
@page {
  size: A4;
  margin: 22mm 18mm 20mm 18mm;
  @top-left {
    content: "从 ReAct 到 FinXScope：一个 AI Agent 框架落地过程中的设计与实现";
    font-family: "Noto Sans CJK SC", sans-serif;
    font-size: 7.5pt;
    color: #94a3b8;
  }
  @top-right {
    content: string(chapter);
    font-family: "Noto Sans CJK SC", sans-serif;
    font-size: 7.5pt;
    color: #94a3b8;
  }
  @bottom-center {
    content: "—  " counter(page) "  —";
    font-family: "Noto Sans Mono", monospace;
    font-size: 8pt;
    color: #94a3b8;
  }
}

@page cover {
  margin: 0;
  @top-left { content: none; }
  @top-right { content: none; }
  @bottom-center { content: none; }
}

@page toc {
  @top-left { content: none; }
  @top-right { content: none; }
}

html { font-size: 10.5pt; }
body {
  margin: 0;
  font-family: "Noto Serif CJK SC", "Noto Sans CJK SC", serif;
  color: #1f2937;
  line-height: 1.78;
  font-size: 10.5pt;
}
main { display: block; }

/* ---------- cover ---------- */
.cover {
  page: cover;
  position: relative;
  width: 210mm;
  height: 297mm;
  box-sizing: border-box;
  padding: 28mm 22mm 20mm 22mm;
  overflow: hidden;
  break-after: page;
  background: #fbfcfe;
  background-image:
    linear-gradient(rgba(37, 99, 235, 0.05) 1px, transparent 1px),
    linear-gradient(90deg, rgba(37, 99, 235, 0.05) 1px, transparent 1px),
    linear-gradient(155deg, #ffffff 0%, #f3f7ff 55%, #eef7f6 100%);
  background-size: 9mm 9mm, 9mm 9mm, 100% 100%;
}
.cover::before {
  content: "";
  position: absolute;
  top: 0; left: 0; right: 0;
  height: 7mm;
  background: linear-gradient(90deg, #1d4ed8 0%, #2563eb 45%, #0d9488 100%);
}
.cover-top { position: relative; }
.cover-kicker {
  font-family: "Noto Sans CJK SC", sans-serif;
  font-size: 8.5pt;
  letter-spacing: 0.24em;
  color: #64748b;
}
.cover-rule {
  width: 34mm; height: 2.4pt;
  margin-top: 8mm;
  background: linear-gradient(90deg, #1d4ed8, #0d9488);
  border-radius: 2pt;
}
.cover-main { margin-top: 42mm; position: relative; }
.cover h1 {
  margin: 0;
  font-family: "Noto Sans CJK SC", sans-serif;
  font-size: 35pt;
  line-height: 1.28;
  letter-spacing: -0.5pt;
  color: #0f172a;
  font-weight: 900;
  bookmark-level: 1;
}
.cover h1 .accent { color: #1d4ed8; }
.cover-sub {
  margin-top: 8mm;
  font-family: "Noto Sans CJK SC", sans-serif;
  font-size: 15.5pt;
  color: #334155;
  letter-spacing: 0.02em;
}
.cover-desc {
  margin-top: 5mm;
  font-family: "Noto Sans CJK SC", sans-serif;
  font-size: 9.5pt;
  color: #64748b;
  letter-spacing: 0.05em;
}
.cover-tags { margin-top: 12mm; }
.cover-tags span {
  display: inline-block;
  margin: 0 2.2mm 2.2mm 0;
  padding: 1.6mm 3.4mm;
  border: 0.7pt solid #c7d7f5;
  border-radius: 20pt;
  background: rgba(255,255,255,0.75);
  font-family: "Noto Sans CJK SC", sans-serif;
  font-size: 8.5pt;
  color: #1e40af;
}
.cover-foot {
  position: absolute;
  left: 22mm; right: 22mm; bottom: 20mm;
}
.cover-foot .line {
  height: 0.6pt;
  background: #cbd5e1;
  margin-bottom: 5mm;
}
.cover-meta {
  display: flex;
  justify-content: space-between;
  font-family: "Noto Sans CJK SC", sans-serif;
  font-size: 9pt;
  color: #475569;
}
.cover-meta small { display: block; font-size: 7.6pt; color: #94a3b8; letter-spacing: 0.08em; margin-bottom: 1mm; }
.cover-note {
  margin-top: 6mm;
  font-family: "Noto Sans CJK SC", sans-serif;
  font-size: 8pt;
  color: #64748b;
  line-height: 1.7;
}
.cover-motif {
  position: absolute;
  right: -30mm;
  bottom: 55mm;
  width: 150mm;
  opacity: 0.55;
}

/* ---------- toc ---------- */
.toc-page {
  page: toc;
  break-after: page;
}
.toc-kicker {
  font-family: "Noto Sans CJK SC", sans-serif;
  font-size: 8pt;
  letter-spacing: 0.26em;
  color: #94a3b8;
}
.toc-title {
  margin: 1mm 0 4.5mm 0;
  font-family: "Noto Sans CJK SC", sans-serif;
  font-size: 25pt;
  font-weight: 900;
  color: #0f172a;
  letter-spacing: 0.05em;
}
.toc-title::after {
  content: "";
  display: block;
  width: 26mm;
  height: 2pt;
  margin-top: 4mm;
  background: linear-gradient(90deg, #1d4ed8, #0d9488);
}
.toc ul { margin: 0; padding: 0; list-style: none; }
.toc li { margin: 0; }
.toc a {
  display: block;
  color: #1f2937;
  text-decoration: none;
  font-family: "Noto Sans CJK SC", sans-serif;
}
.toc a::after {
  content: leader(".") " " target-counter(attr(href), page);
  color: #64748b;
  font-family: "Noto Sans Mono", monospace;
  font-size: 8.5pt;
}
.toc li.lvl-2 { margin-top: 2.4mm; }
.toc li.lvl-2 a { font-size: 10.4pt; font-weight: 700; color: #0f172a; line-height: 1.5; }
.toc li.lvl-3 { margin-top: 0.05mm; padding-left: 6mm; }
.toc li.lvl-3 a { font-size: 8.9pt; font-weight: 400; color: #334155; line-height: 1.5; }

/* ---------- preamble ---------- */
.preamble-head {
  string-set: chapter "前言与说明";
  margin: 0 0 6mm 0;
  padding-bottom: 3mm;
  border-bottom: 1.6pt solid #1d4ed8;
  font-family: "Noto Sans CJK SC", sans-serif;
  font-size: 20pt;
  font-weight: 900;
  color: #0f172a;
  letter-spacing: 0.04em;
  bookmark-level: 1;
  bookmark-label: "前言与说明";
}
.preamble blockquote {
  margin: 0 0 7mm 0;
  padding: 5mm 6mm;
  border-left: 3pt solid #2563eb;
  background: #f1f6ff;
  border-radius: 0 8pt 8pt 0;
  font-family: "Noto Sans CJK SC", sans-serif;
  font-size: 9.3pt;
  line-height: 1.75;
  color: #1e3a5f;
}
.preamble blockquote p { margin: 0; text-align: left; }

/* ---------- headings ---------- */
h1, h2, h3, h4 {
  font-family: "Noto Sans CJK SC", sans-serif;
  color: #0f172a;
  break-after: avoid;
}
h2 {
  break-before: page;
  string-set: chapter content();
  margin: 0 0 6mm 0;
  padding-bottom: 3mm;
  border-bottom: 1.6pt solid #1d4ed8;
  font-size: 19pt;
  font-weight: 900;
  letter-spacing: 0.01em;
  line-height: 1.35;
  bookmark-level: 1;
  bookmark-label: content();
}
h2::before {
  content: "";
  display: block;
  width: 18mm;
  height: 2.2pt;
  margin-bottom: 3mm;
  background: linear-gradient(90deg, #0d9488, #1d4ed8);
  border-radius: 2pt;
}
h3 {
  margin: 7mm 0 2.6mm 0;
  font-size: 13.5pt;
  font-weight: 700;
  color: #12305e;
  line-height: 1.45;
  bookmark-level: 2;
  bookmark-label: content();
}
h4 {
  margin: 5mm 0 2mm 0;
  font-size: 11pt;
  font-weight: 700;
  color: #1e3a8a;
  line-height: 1.45;
}

/* ---------- text ---------- */
p { margin: 0 0 2.6mm 0; text-align: left; orphans: 2; widows: 2; }
strong { font-weight: 700; color: #0f172a; }
a { color: #1d4ed8; text-decoration: none; }
a[href^="http"]::after {
  content: " (" attr(href) ")";
  font-family: "Noto Sans Mono", monospace;
  font-size: 7.4pt;
  color: #64748b;
  word-break: break-all;
}
ul, ol { margin: 0 0 3mm 0; padding-left: 6.5mm; }
li { margin: 0.9mm 0; text-align: left; }
li > p { margin: 0; }
hr { display: none; }
em { color: #64748b; font-style: normal; }

/* inline code */
code {
  font-family: "Noto Sans Mono", "Noto Sans CJK SC", monospace;
  font-size: 8.7pt;
  background: #f1f5f9;
  color: #0f172a;
  padding: 0.3mm 1.2mm;
  border-radius: 2.4pt;
  overflow-wrap: anywhere;
}

/* ---------- code blocks ---------- */
.codehilite {
  margin: 2.4mm 0 4mm 0;
  border: 0.6pt solid #e2e8f0;
  border-radius: 7pt;
  background: #f8fafc;
  break-inside: avoid;
}
.codehilite pre {
  margin: 0;
  padding: 3.2mm 4mm;
  font-family: "Noto Sans Mono", "Noto Sans CJK SC", monospace;
  font-size: 7.9pt;
  line-height: 1.55;
  color: #1f2937;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
.codehilite pre code { background: none; padding: 0; font-size: inherit; }

/* ---------- tables ---------- */
table {
  width: 100%;
  border-collapse: collapse;
  margin: 2.6mm 0 4.2mm 0;
  font-family: "Noto Sans CJK SC", sans-serif;
  font-size: 8.6pt;
  line-height: 1.55;
}
thead { display: table-header-group; }
tr { break-inside: avoid; }
th {
  background: #f1f5f9;
  color: #0f172a;
  font-weight: 700;
  text-align: left;
  padding: 1.8mm 2.2mm;
  border-bottom: 1pt solid #cbd5e1;
  border-top: 0.6pt solid #e2e8f0;
}
td {
  padding: 1.5mm 2.2mm;
  border-bottom: 0.5pt solid #e2e8f0;
  vertical-align: top;
}
td code, th code { font-size: 7.8pt; word-break: break-all; background: transparent; padding: 0; }

/* ---------- diagrams ---------- */
.diagram {
  margin: 4mm 0 5mm 0;
  break-inside: avoid;
  text-align: center;
}
.diagram figcaption {
  margin-top: 2.4mm;
  font-family: "Noto Sans CJK SC", sans-serif;
  font-size: 8.2pt;
  color: #64748b;
}
figure.diagram > .react-svg,
figure.diagram svg.react-svg {
  width: 100%;
  max-width: 168mm;
  height: auto;
  display: block;
  margin: 0 auto;
}
.react-wrap {
  background: #f8fafc;
  border: 0.6pt solid #e2e8f0;
  border-radius: 10pt;
  padding: 5mm 4mm 3mm 4mm;
}

/* architecture (table-based diagram) */
.arch {
  background: #f8fafc;
  border: 0.6pt solid #e2e8f0;
  border-radius: 10pt;
  padding: 4mm 4mm 3mm 4mm;
  text-align: left;
}
.arch-row { width: 100%; border-collapse: collapse; margin: 0; }
.arch-row td { border: 0; padding: 0; vertical-align: middle; }
.arch-label {
  width: 27mm;
  padding: 2.2mm 2mm !important;
  border-radius: 7pt;
  text-align: center;
  font-family: "Noto Sans CJK SC", sans-serif;
  line-height: 1.35;
}
.arch-label .code { display: block; font-family: "Noto Sans Mono", monospace; font-size: 7pt; letter-spacing: 0.08em; opacity: 0.75; }
.arch-label .name { display: block; font-size: 8.8pt; font-weight: 700; }
.arch-label small { display: block; font-size: 6.6pt; font-weight: 400; margin-top: 0.8mm; opacity: 0.8; }
.arch-cells { padding-left: 2.4mm !important; }
table.nodes { width: 100%; border-collapse: separate; border-spacing: 1.8mm 0; margin: 0 0 0 -1.8mm; table-layout: fixed; }
table.nodes td { padding: 0; border: 0; vertical-align: top; }
.node {
  border: 0.6pt solid #cbd5e1;
  border-radius: 6pt;
  background: #ffffff;
  padding: 2.2mm 1.6mm;
  text-align: center;
  font-family: "Noto Sans CJK SC", sans-serif;
  font-size: 7.7pt;
  font-weight: 600;
  color: #1f2937;
  line-height: 1.4;
}
.node small { display: block; font-size: 6.5pt; font-weight: 400; color: #64748b; margin-top: 0.6mm; line-height: 1.35; }
.arch-arrow { text-align: center; color: #94a3b8; font-size: 7.5pt; line-height: 1; margin: 1mm 0; }
.tone-blue { background: #eff6ff; border-color: #bfdbfe; color: #1e40af; }
.arch-label.tone-blue { background: #dbeafe; border: 0; }
.node.tone-blue { border-color: #bfdbfe; }
.tone-indigo { background: #eef2ff; border-color: #c7d2fe; color: #3730a3; }
.arch-label.tone-indigo { background: #e0e7ff; border: 0; }
.node.tone-indigo { border-color: #c7d2fe; }
.tone-teal { background: #f0fdfa; border-color: #99f6e4; color: #115e59; }
.arch-label.tone-teal { background: #ccfbf1; border: 0; }
.node.tone-teal { border-color: #99f6e4; }
.tone-slate { background: #f8fafc; border-color: #e2e8f0; color: #334155; }
.arch-label.tone-slate { background: #e2e8f0; border: 0; }
.node.tone-slate { border-color: #cbd5e1; }
"""

PYGMENTS_CSS = HtmlFormatter(style="friendly").get_style_defs(".codehilite")

COVER = """
<section class="cover">
  <div class="cover-top">
    <div class="cover-kicker">TECHNICAL SHARING&nbsp;&nbsp;·&nbsp;&nbsp;AI AGENT FRAMEWORK</div>
    <div class="cover-rule"></div>
  </div>

  <div class="cover-main">
    <h1>从 ReAct 到 <span class="accent">FinXScope</span></h1>
    <div class="cover-sub">一个 AI Agent 框架落地过程中的设计与实现</div>
    <div class="cover-desc">REACT LOOP&nbsp;&nbsp;·&nbsp;&nbsp;GRAPH ORCHESTRATION&nbsp;&nbsp;·&nbsp;&nbsp;AGENT FOUNDATION&nbsp;&nbsp;·&nbsp;&nbsp;SKILLS / MCP / RAG</div>
    <div class="cover-tags">
      <span>ReAct 循环</span><span>Graph 编排</span><span>FinXScope 底座</span><span>Skills</span><span>MCP</span><span>RAG</span><span>流式与可观测</span>
    </div>
  </div>

  <div class="cover-foot">
    <div class="line"></div>
    <div class="cover-meta">
      <div><small>配套项目</small>ai-agent-studio</div>
      <div><small>文档版本</small>2026-12-27</div>
      <div><small>文档类型</small>技术分享</div>
    </div>
    <div class="cover-note">
      说明：本文的写作与项目设计受到行内实现框架的启发，是在对其设计思路做抽象的基础上完成的本地实践；文中不涉及内部包名、类名、具体配置或业务数据。
    </div>
  </div>
</section>
"""


def make_md() -> markdown.Markdown:
    counter = {"n": 0}

    def slugify(value, separator):
        counter["n"] += 1
        return f"sec-{counter['n']}"

    return markdown.Markdown(
        extensions=["tables", "fenced_code", "codehilite", "toc", "sane_lists"],
        extension_configs={
            "codehilite": {"guess_lang": False, "linenums": False, "css_class": "codehilite"},
            "toc": {"slugify": slugify, "separator": "-"},
        },
        output_format="html5",
    )


def strip_tags(value: str) -> str:
    return re.sub(r"<[^>]+>", "", value)


def build(input_md: Path, output_pdf: Path) -> None:
    source = input_md.read_text(encoding="utf-8").replace("\r\n", "\n")
    lines = source.split("\n")

    # title line
    title = lines[0].lstrip("# ").strip()
    main_part = title.split("：", 1)[0] if "：" in title else title
    sub_part = title.split("：", 1)[1] if "：" in title else ""

    body = "\n".join(lines[1:])
    m = re.search(r"^## ", body, flags=re.M)
    preamble_src = body[: m.start()].strip()
    main_src = body[m.start():]

    # --- diagrams ---
    mermaid_blocks = re.findall(r"```mermaid\n(.*?)```", main_src, flags=re.S)
    if len(mermaid_blocks) >= 2:
        diagram1 = (
            '<figure class="diagram"><div class="react-wrap">' + REACT_SVG + '</div>'
            '<figcaption>图 1&nbsp;&nbsp;ReAct 循环：推理 → 行动 → 观察 → 再推理</figcaption></figure>'
        )
        diagram2 = arch_diagram_html()
        counter = {"i": 0}

        def repl(_mm):
            i = counter["i"]
            counter["i"] += 1
            return "@@DIAGRAM1@@" if i == 0 else "@@DIAGRAM2@@"

        main_src = re.sub(r"```mermaid\n.*?```", repl, main_src, flags=re.S)
    else:
        diagram1 = diagram2 = ""

    # --- convert markdown ---
    md_main = make_md()
    main_html = md_main.convert(main_src)
    main_html = main_html.replace("<p>@@DIAGRAM1@@</p>", diagram1).replace("<p>@@DIAGRAM2@@</p>", diagram2)

    md_pre = make_md()
    pre_html = md_pre.convert(preamble_src)

    # --- TOC ---
    entries = [(2, "前言与说明", "#preamble")]
    def walk(tokens):
        for tok in tokens:
            lvl = tok["level"]
            if lvl in (2, 3):
                entries.append((lvl, strip_tags(tok["name"]), "#" + tok["id"]))
            walk(tok.get("children", []))
    walk(md_main.toc_tokens)

    toc_items = "\n".join(
        f'<li class="lvl-{lvl}"><a href="{href}">{html.escape(name)}</a></li>'
        for lvl, name, href in entries
    )

    toc_html = f"""
<section class="toc-page">
  <div class="toc-kicker">CONTENTS</div>
  <div class="toc-title">目录</div>
  <nav class="toc"><ul>
    {toc_items}
  </ul></nav>
</section>"""

    preamble_html = f"""
<section class="preamble" id="preamble">
  <div class="preamble-head">前言与说明</div>
  {pre_html}
</section>"""

    doc = f"""<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<title>{html.escape(title)}</title>
<meta name="author" content="ai-agent-studio">
<meta name="description" content="ReAct、Graph 编排、FinXScope 风格智能体底座与 Skills / MCP / RAG 的工程实践">
<style>
{CSS}
{PYGMENTS_CSS}
</style>
</head>
<body>
{COVER}
{toc_html}
{preamble_html}
<main>
{main_html}
</main>
</body>
</html>"""

    output_pdf.parent.mkdir(parents=True, exist_ok=True)

    import logging
    logging.basicConfig(level=logging.WARNING)
    from weasyprint import HTML
    HTML(string=doc, base_url=str(input_md.parent)).write_pdf(str(output_pdf))
    print(f"Wrote {output_pdf}")


if __name__ == "__main__":
    input_md = Path(sys.argv[1]) if len(sys.argv) > 1 else DEFAULT_MD
    output_pdf = Path(sys.argv[2]) if len(sys.argv) > 2 else DEFAULT_PDF
    build(input_md, output_pdf)
