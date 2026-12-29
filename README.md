# Agent Studio

基于 **Spring AI Alibaba 1.1.2.2** 的本地 AI Agent 应用：`ReactAgent` + **FinXScope 风格智能体底座** + 前端聊天页 + 本地 Skills（Python / Node 脚本）+ MCP 客户端 + 文件解析（含图片多模态理解）。

整个应用是一个 Spring Boot 单体，启动后访问 `http://localhost:8080` 即可使用，不需要数据库。

## 功能

- **FinXScope 底座**：按 FinXScope 的六层 / 核心能力思路实现的本地运行底座，包含接入网关、意图引擎（NER / 查询改写 / 意图树 / 技能映射）、统一执行引擎、三层记忆（STM / LTM / UserProfile）、安全合规（Prompt 注入 / 权限 / 审计）、可观测性（结构化日志 / 指标）、TodoList 任务管理、YAML 声明式技能与 AG-UI 事件流。默认零外部依赖，详见 [docs/FINXSCOPE.md](docs/FINXSCOPE.md)。
- **Agent**：Spring AI Alibaba `ReactAgent`，支持多轮记忆、工具调用、流式输出（SSE）。
- **模型**：任意 OpenAI 兼容接口（OpenAI、DeepSeek、vLLM、DashScope 兼容模式等），通过环境变量切换；`FinXScopeChatModel` 装饰器统一注入 `X-Trace-Id` / `X-User-Id` 请求头并采集调用指标。
- **多 Agent Graph**：`finxscope/agents.xml` 用 XML 定义多个 Agent 角色、节点、边与条件分支，`MultiAgentGraphService` 将其编译为 Spring AI Alibaba `StateGraph` 执行，支持热重载。
- **知识检索（RAG）**：按 Spring AI 标准接口实现的本地 RAG——上传文件自动切块入库、`retrieve_knowledge` 工具供 Agent 检索；默认用确定性的哈希 embedding（离线可跑、可测），可替换为任意真实 `EmbeddingModel` 与 pgvector / Redis / Milvus。
- **Skills**：三层技能体系 —— `./skills/<name>/SKILL.md` + Python / Node 脚本、`./finxscope/skills.yml` 声明式 YAML 技能、Java `@Tool` Bean（计算 / 文本统计 / TodoList / MCP）；支持页面热加载。
- **MCP**：作为 MCP 客户端连接外部 MCP Server（stdio / SSE / streamable-http），把服务端工具注入 Agent；项目内附带一个可直接运行的 Node MCP Demo Server。
- **文件**：上传后立即解析并持久化，聊天时可把附件加入上下文；图片以多模态方式发送给支持视觉的模型。
- **Web UI**：单页聊天界面，含 FinXScope 底座状态 / Skills / MCP / 文件侧栏、流式打字效果、工具调用卡片、文件预览与拖拽上传。

## FinXScope 底座

当前项目中的 FinXScope 是**本地可运行的架构参考实现**（不是阿里云商业版 FinXScope），与现有 Spring AI Alibaba 聊天链路打通：

| 层 / 能力 | 本地实现 |
| --- | --- |
| 接入网关 | `FinXScopeFilter` 注入 `X-Trace-Id` / `X-User-Id` 到 MDC；`/api/chat/stream`（兼容旧事件）与 `/api/finxscope/chat/stream`（AG-UI 事件） |
| 意图引擎 | 金融实体识别 → 上下文指代消解 / 别名展开 / 术语标准化 → 意图树分类 → 技能映射；支持热更新、版本与回滚 |
| 统一执行引擎 | `FinXScopeGateway` 统一执行 安全 → 意图 → 技能权限 → 记忆装配 → Agent 执行 → 记忆写入 → 审计 / 指标；`WorkflowEngine` 支持 8 种编排策略 |
| 三层记忆 | STM 会话滑窗 + 规则压缩摘要；LTM 跨会话召回（bigram / token + 时间衰减）；UserProfile 结构化画像 |
| 三层技能 | YAML 声明式技能（`finxscope/skills.yml`）+ `SKILL.md`/脚本 + Java `@Tool` Bean |
| 安全合规 | Prompt 注入 / 敏感词输入拦截、User-Agent-Skill 三级权限（`NONE` / `FILTER` / `REJECT`）、全链路审计 `audit.jsonl` |
| 可观测性 | `finxscope.biz` 结构化 JSON 日志、内存事件与指标注册表（可桥接 Prometheus） |
| TodoList | 两级步骤（step / subStep）、单 `IN_PROGRESS` 约束、完成后自动激活下一步、7 个 Agent 工具（`create_todo`、`start_todo_step`、`complete_todo_step` 等） |
| 多 Agent Graph | `finxscope/agents.xml` 定义 Agent 角色与节点 / 边 / 条件分支；`MultiAgentGraphService` 构建 `StateGraph`，每个节点包装一个 `ReactAgent`，支持热重载与运行结果查看 |
| 知识检索（RAG） | `com.agentstudio.rag`：切块 → 哈希 embedding → `SimpleVectorStore`（本地 JSON 持久化）；上传自动入库、`retrieve_knowledge` 工具、`/api/rag/*` 接口 |

运行数据写入 `./data/finxscope/`（已忽略）：`audit.jsonl`、`biz.jsonl`、`ltm.json`、`profiles.json`、`todos.json`。

意图树与声明式技能可以直接改文件并热加载：

- `finxscope/intent-tree.yml` — 意图树（关键词、技能映射、优先级、子节点）
- `finxscope/skills.yml` — YAML 声明式技能（示例包含 `financial-compliance`、`market-brief`）
- `finxscope/agents.xml` — 多 Agent Graph（角色提示词、节点、边与条件分支；`POST /api/finxscope/agents/graph/reload` 热加载）

快速验证：

```bash
# 意图分析
curl -s -X POST http://localhost:8080/api/finxscope/intent/analyze \
  -H 'Content-Type: application/json' -d '{"text":"茅台最近咋样"}'

# 底座总览（各层状态、指标）
curl -s http://localhost:8080/api/finxscope/overview | head -c 800

# AG-UI 协议流式聊天
curl -N -X POST http://localhost:8080/api/finxscope/chat/stream \
  -H 'Content-Type: application/json' -d '{"message":"统计这段文字的字数：你好，FinXScope","threadId":"demo-1"}'
```

更多配置、API、扩展点与升级路径见 [docs/FINXSCOPE.md](docs/FINXSCOPE.md)。

## 普通模式下的多节点 Graph Agent

普通模式下除了单 Agent ReAct，还可以切换到 XML 定义的多节点 Graph（`finxscope/agents.xml` → Spring AI Alibaba `StateGraph`，每个节点包一个 `ReactAgent`）：

- 页面切到「普通模式」后，右上角会出现「单 Agent ReAct / 多节点 Graph」下拉框；选择「多节点 Graph」即可（会记住上次选择）
- 示例图：调研 → 分析 →（分析输出包含“风险”时）合规审核 → 汇总；修改 `finxscope/agents.xml` 后 `POST /api/finxscope/agents/graph/reload` 热加载
- 页面会渲染一张 SVG 节点图（按 XML 的节点 / 边自动布局）：节点未执行时灰暗，运行时琥珀色脉冲高亮，完成后绿色点亮，未命中的分支节点标记为跳过；节点下方的状态行实时显示当前调用、耗时与输出摘要，`查看各节点输出` 可展开完整内容
- 对应 SSE 事件：`graph_start`（节点、边、分支定义）、`graph_node_start`、`graph_node_end`（带 `preview`、`durationMs`）、`graph_done`（`visited`、`durationMs`），随后是最终答案的 `delta` 与 `done`
- 接口上等价于 `POST /api/chat/stream` 请求体加 `"agentForm": "graph"`（仅普通模式生效；FinXScope 模式仍走网关治理链路）
- 说明：Graph 模式下图片附件只传入解析文本，图片多模态未接入图节点；节点可用工具由 XML 中 `<agent>` 的 `<tools>` 决定（如 `list_skills`、`read_skill`、`run_skill_script` 或 MCP 工具名）
- FinXScope 模式同样有节点图可视化：网关会按处理顺序实时推送 `pipeline_start` / `pipeline_stage` 事件，页面依次点亮 输入安全 → 意图识别 → 权限校验 → 记忆装配 → Agent 执行 → 记忆写回 → 审计指标；被安全策略拦截时对应节点变红、后续节点标记跳过

## 技术栈与版本

| 组件 | 版本 |
| --- | --- |
| Java | 17+ |
| Spring Boot | 3.5.8 |
| Spring AI | 1.1.2 |
| Spring AI Alibaba | 1.1.2.2 |
| MCP Java SDK | 0.14.0（由 Spring AI BOM 管理） |
| PDFBox | 3.0.4 |
| Apache POI | 5.4.0 |

## 快速开始

前置条件：JDK 17+；Maven 3.9+ 可选（项目自带 `./mvnw` Maven Wrapper，会自动下载 Maven）。运行 Python / Node 脚本还需要 `python3` 和 `node`（Node 18+）。

### macOS 环境准备

先检查：

```bash
java -version
/usr/libexec/java_home -V
mvn -v
```

如果缺少 JDK 17 或 Maven，用 Homebrew 安装：

```bash
brew install --cask temurin@17
brew install maven
```

没有 Homebrew 的话先安装：

```bash
/bin/bash -c "$(curl -fsSL https://raw.githubusercontent.com/Homebrew/install/HEAD/install.sh)"
```

安装 JDK 17 不会改变系统默认 JDK。只想让这个项目使用 17，用项目自带的 `run.sh` 即可（见下一节）。

### 只用 JDK 17 启动本项目（系统默认仍是 21 也没关系）

`run.sh` 会依次查找：`JAVA_HOME_17` → 当前 `JAVA_HOME`（如果已是 17）→ `/usr/libexec/java_home -v 17` → 常见安装路径。它只对本次启动的进程生效，不会修改系统默认 JDK。

```bash
cd ai-agent-studio

# 可选：先确认脚本会使用哪个 JDK / Maven
./run.sh --check

# 启动（自动使用 JDK 17；优先使用项目自带的 Maven Wrapper）
./run.sh
```

等价的手动命令：

```bash
JAVA_HOME=$(/usr/libexec/java_home -v 17) mvn spring-boot:run
```

### 在 VS Code 中运行（可选，不需要 IDEA）

项目已经带好 `.vscode/settings.json` 和 `.vscode/launch.json`，只对当前工作区生效。

1. 安装扩展（也可以在打开项目时按右下角推荐安装）：

   ```bash
   code --install-extension vscjava.vscode-java-pack
   code --install-extension vmware.vscode-spring-boot
   ```

2. 用 VS Code 打开项目根目录：`File > Open Folder…` 选择 `ai-agent-studio`。

3. `.vscode/settings.json` 已把本项目的 Java 运行时设为 `JavaSE-17`。如果你的 JDK 17 路径不同，执行下面命令，把输出填到 `path`：

   ```bash
   /usr/libexec/java_home -v 17
   ```

4. 等 Java 扩展完成 Maven 导入（右下角进度条结束）。如果代码有大量红波浪线，执行命令面板的 `Java: Clean Java Language Server Workspace` 后重新导入。

5. 按 `F5`，选择 **Agent Studio (JDK 17)**；或打开左侧 Spring Boot Dashboard 点击 Run/Debug。MCP demo 使用 **Agent Studio + MCP demo profile** 配置。

6. 访问 <http://localhost:8080>。

`launch.json` 里设置了 `cwd` 为项目根目录，所以 `.env`、`skills/`、`data/` 都能被正确找到。不想用 VS Code 时，`./run.sh` 仍然可用。

### 配置与启动

```bash
cd ai-agent-studio
# 编辑项目根目录的 .env，把 OPENAI_API_KEY 换成你的 DeepSeek Key
# OPENAI_BASE_URL=https://api.deepseek.com
# OPENAI_MODEL=deepseek-chat

./run.sh
```

`.env` 会被 Spring Boot 自动加载（`spring.config.import`），不需要手动 `export`。也可以直接用环境变量覆盖 `.env` 中的值。

打开 <http://localhost:8080>。

> DeepSeek 用户请使用 `deepseek-chat`：`deepseek-reasoner` 不支持工具调用，而本 Agent 依赖工具。DeepSeek 的 Chat API 目前不支持图片输入，需要图片理解时请切换到视觉模型（如 `qwen-vl-max`）。

> 没有配置真实 Key 时应用也能启动（占位 Key），但第一次对话会返回 401。把 Key 写进项目根目录的 `.env` 即可，Spring Boot 会自动加载。

常用 OpenAI 兼容服务：

| 服务 | `OPENAI_BASE_URL` | `OPENAI_MODEL` 示例 |
| --- | --- | --- |
| OpenAI | `https://api.openai.com` | `gpt-4o-mini` / `gpt-4o` |
| DeepSeek | `https://api.deepseek.com` | `deepseek-chat` |
| 阿里云百炼（兼容模式） | `https://dashscope.aliyuncs.com/compatible-mode` | `qwen-plus`；视觉用 `qwen-vl-max` |
| 本地 vLLM | `http://localhost:8000` | 启动时指定的模型名 |

### 连接 MCP Demo Server

```bash
cd mcp-servers/demo
npm install
cd ../..

./run.sh -Dspring-boot.run.profiles=mcp-demo
```

页面左侧「MCP 工具」会出现 `get_time`、`add_numbers`、`echo` 三个工具，Agent 会自动调用它们。也可以直接用 `MCP_ENABLED=true` 并在 `application.yml` 中配置自己的连接。

## 配置

`src/main/resources/application.yml` 中的关键项：

| 配置 | 环境变量 | 默认值 | 说明 |
| --- | --- | --- | --- |
| `spring.ai.openai.api-key` | `OPENAI_API_KEY` | `sk-local-demo` | API Key，建议写在 `.env` |
| `spring.ai.openai.base-url` | `OPENAI_BASE_URL` | `https://api.deepseek.com` | OpenAI 兼容地址，不带 `/v1` |
| `spring.ai.openai.chat.options.model` | `OPENAI_MODEL` | `deepseek-chat` | 模型名 |
| `spring.ai.openai.chat.options.temperature` | `OPENAI_TEMPERATURE` | `0.3` | 温度 |
| `server.port` | `SERVER_PORT` | `8080` | 端口 |
| `ai.skills.dir` | `SKILLS_DIR` | `./skills` | 技能目录 |
| `ai.skills.python-command` | `PYTHON_COMMAND` | `python3` | Python 解释器 |
| `ai.skills.node-command` | `NODE_COMMAND` | `node` | Node 解释器 |
| `ai.skills.timeout-seconds` | - | `60` | 脚本默认超时 |
| `ai.files.dir` | `FILES_DIR` | `./data/uploads` | 上传目录 |
| `spring.ai.mcp.client.enabled` | `MCP_ENABLED` | `false` | MCP 客户端开关 |
| `ai.finxscope.enabled` | `FINXSCOPE_ENABLED` | `true` | 启动时默认模式：`true`=FinXScope 模式，`false`=普通模式（运行中可在页面右上角或 API 切换） |
| `ai.finxscope.data-dir` | `FINXSCOPE_DATA_DIR` | `./data/finxscope` | 审计 / 记忆 / Todo 数据目录 |
| `ai.finxscope.intent.tree-file` | `FINXSCOPE_INTENT_TREE` | `./finxscope/intent-tree.yml` | 意图树文件 |
| `ai.finxscope.security.mode` | `FINXSCOPE_PERMISSION_MODE` | `FILTER` | 技能权限模式：`NONE` / `FILTER` / `REJECT` |
| `ai.rag.enabled` | `RAG_ENABLED` | `true` | 知识检索总开关 |
| `ai.rag.auto-index-uploads` | `RAG_AUTO_INDEX_UPLOADS` | `true` | 上传文件解析后自动切块入库 |
| `ai.rag.data-file` | `RAG_DATA_FILE` | `./data/rag/vectorstore.json` | 向量库持久化文件 |
| `ai.rag.chunk-size` / `chunk-overlap` | - | `600` / `80` | 切块大小与重叠 |
| `ai.rag.top-k` / `min-score` | - | `4` / `0.0` | 检索数量与相似度阈值 |
| `ai.rag.embedding-dimensions` | - | `256` | 默认哈希 embedding 维度 |

FinXScope 其余配置（记忆窗口、LTM 召回、安全阈值、审计、TodoList 等）见 `application.yml` 与 [docs/FINXSCOPE.md](docs/FINXSCOPE.md)。

上传大小限制：单文件 25MB，单请求 60MB（`spring.servlet.multipart`）。

## 目录结构

```
ai-agent-studio/
├── pom.xml
├── src/main/java/com/agentstudio/
│   ├── AiAgentApplication.java
│   ├── agent/              # ReactAgent 封装 + SSE 流式事件 + ChatModel 装饰器（model/）
│   ├── config/             # 配置属性、MemorySaver、ChatModel 包装配置
│   ├── finxscope/          # ★ FinXScope 底座
│   │   ├── audit/          # 全链路审计
│   │   ├── config/         # 底座配置属性 / 线程池
│   │   ├── core/           # TraceContext / MDC
│   │   ├── gateway/        # 统一网关、AG-UI 事件转换
│   │   ├── graph/          # XML 多 Agent Graph：解析、校验、StateGraph 执行
│   │   ├── intent/         # NER、查询改写、意图树、分类与技能映射
│   │   ├── memory/         # STM / LTM / UserProfile / MemoryManager
│   │   ├── observability/  # BizLogger / MetricsRegistry
│   │   ├── security/       # 输入安全、User-Agent-Skill 权限
│   │   ├── skill/          # YAML 声明式技能
│   │   ├── todo/           # TodoList 服务与 7 个 Agent 工具
│   │   ├── web/            # FinXScopeFilter / 管理 API
│   │   └── workflow/       # 8 种编排策略的共享工作流引擎
│   ├── file/               # 文件存储、解析器（text/pdf/docx/xlsx/image）
│   ├── mcp/                # MCP 工具聚合
│   ├── rag/                # 知识检索（RAG）：切块、embedding、向量库、检索工具与 API
│   ├── skill/              # Skill 加载、热重载、脚本执行、Agent 工具
│   └── web/                # REST / SSE 控制器
├── src/main/resources/
│   ├── application.yml
│   ├── application-mcp-demo.yml
│   ├── finxscope/          # 默认意图树（classpath fallback）
│   └── static/             # 前端页面（index.html / styles.css / app.js）
├── finxscope/              # ★ FinXScope 可编辑配置
│   ├── intent-tree.yml     # 意图树
│   ├── skills.yml          # YAML 声明式技能
│   └── agents.xml          # 多 Agent Graph 定义
├── docs/FINXSCOPE.md       # ★ FinXScope 底座说明
├── skills/                 # ★ 本地技能（不在 resources 下）
│   ├── calculator/
│   ├── text-stats/
│   └── _template/
├── mcp-servers/demo/       # ★ Node MCP Server 示例
├── data/uploads/           # 上传文件与解析结果（运行时生成）
└── data/finxscope/         # 审计 / 记忆 / Todo 数据（运行时生成）
```

## Skills

每个 skill 是一个目录：

```
skills/my-skill/
├── SKILL.md
└── scripts/
    ├── main.py
    └── helper.mjs
```

`SKILL.md`：

```markdown
---
name: my-skill
description: "什么时候使用这个技能。"
version: 1.0.0
---

# My Skill

适用场景、参数格式、输出说明、示例调用……
```

加载规则：

- `name` 只能包含字母、数字、`_`、`-`，缺省时使用目录名。
- 只扫描 `./skills/*/SKILL.md`；脚本只识别 `.py` / `.js` / `.mjs` / `.cjs`。
- 页面点击 Skills 面板的刷新按钮，或 `POST /api/skills/reload`，即可热加载；Agent 会在下一次对话时用新技能重建（共享同一份会话记忆）。
- Agent 通过三个工具访问技能：`list_skills`、`read_skill`、`run_skill_script`。
- 页面上有两种运行方式：聊天中由模型自动调用（气泡里出现工具卡片，可展开查看输出）；或点击某个 skill → 「试运行脚本」，直接选脚本、传参数查看结果（不经过模型）。
- 也可以在输入框输入 `/` 打开技能选择器，↑↓ 选择、Enter 确认。选中后本次请求会强制使用该技能：后端会把它的 `SKILL.md` 注入提示词，并要求模型按其中说明调用 `run_skill_script`。不使用 `/` 时，仍由模型根据描述自动判断是否调用技能。

脚本执行约束：只允许执行 `<skill>/scripts/` 内的真实文件（拒绝 `..` 和逃逸的符号链接），工作目录为 skill 目录，超时默认 60 秒，输出截断到 2 万字符，参数数量与长度有限制。

> 注意：skill 脚本是任意本地代码，等同于你亲手运行的脚本。只加载信任的 skill。

新增技能最快的方式：复制 `skills/_template`，改名后修改 `SKILL.md`。

FinXScope 还提供第三层技能定义：`finxscope/skills.yml` 中的声明式技能（名称、描述、关联工具、说明内容），启动时自动注册到技能列表，页面刷新或 `POST /api/skills/reload` 即可热加载；同样支持 `/` 选择器与 Agent 自动调用。

## MCP

### 作为客户端连接 MCP Server

在 `application.yml` 中添加连接（或复制 `application-mcp-demo.yml` 修改）：

stdio：

```yaml
spring:
  ai:
    mcp:
      client:
        enabled: true
        stdio:
          connections:
            filesystem:
              command: npx
              args:
                - "-y"
                - "@modelcontextprotocol/server-filesystem"
                - "/Users/you/Documents"
```

SSE：

```yaml
spring:
  ai:
    mcp:
      client:
        enabled: true
        sse:
          connections:
            remote:
              url: http://localhost:3001/sse
```

streamable-http：

```yaml
spring:
  ai:
    mcp:
      client:
        enabled: true
        streamable-http:
          connections:
            remote:
              url: http://localhost:3001/mcp
```

启动后 `GET /api/mcp/tools` 可查看工具；`/api/status` 可查看 MCP 是否启用及工具数量。

### 自己写 MCP Server

`mcp-servers/demo` 是一个最小模板：

```javascript
const server = new McpServer({ name: "my-server", version: "1.0.0" });

server.tool("my_tool", "工具说明", { arg: z.string() }, async ({ arg }) => ({
    content: [{ type: "text", text: "result: " + arg }],
}));

await server.connect(new StdioServerTransport());
```

用 stdio 时不要让服务端往 stdout 打印日志，stdout 属于 MCP 协议；请使用 `console.error`。

## 文件解析

| 类型 | 扩展名 | 处理方式 |
| --- | --- | --- |
| 文本 | txt / md / csv / json / yaml / xml / html / 常见代码文件 | UTF-8 读取，最多 20 万字符 |
| PDF | pdf | PDFBox 提取文本（前 200 页）；扫描件不做 OCR |
| Word | docx | POI 提取段落与表格 |
| Excel | xlsx / xls / xlsm | POI 按工作表转成制表符分隔文本，最多 5000 行 |
| 图片 | png / jpg / jpeg / gif / webp / bmp / tif | 读取尺寸并作为多模态媒体随消息发送给模型；不做 OCR |
| 其他 | - | 可上传，但不解析内容 |

聊天时每份附件注入最多 8000 字符，单次请求附件总量最多 30000 字符；图片不受此文本限制（受模型自身的图片大小限制）。

## HTTP API

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/api/chat/stream` | SSE 聊天。请求体：`{"message":"...","threadId":"...","attachmentIds":["..."],"skill":"可选","agentForm":"react 或 graph（普通模式）"}` |
| GET | `/api/skills` | 技能列表 |
| GET | `/api/skills/{name}` | 技能详情（含 SKILL.md） |
| POST | `/api/skills/reload` | 重新扫描技能目录 |
| POST | `/api/skills/{name}/run` | 手动运行脚本（调试用） |
| GET | `/api/mcp/tools` | MCP 工具列表 |
| GET | `/api/status` | 模型、技能数、MCP 工具数、文件数 |
| POST | `/api/files` | 上传文件（multipart 字段名 `files`，支持多个） |
| GET | `/api/files` | 文件列表 |
| GET | `/api/files/{id}` | 文件元数据 + 解析文本 |
| GET | `/api/files/{id}/raw` | 原始文件（图片预览用） |
| POST | `/api/finxscope/chat/stream` | AG-UI 协议 SSE 聊天（`RUN_STARTED` / `TEXT_MESSAGE_*` / `TOOL_CALL_*` / `RUN_FINISHED` / `RUN_ERROR`） |
| GET | `/api/finxscope/overview` | FinXScope 各层状态、计数与指标 |
| GET | `/api/rag/status` | 知识库状态（chunks、切块参数、embedding 维度） |
| POST | `/api/rag/index` | 手动入库文本。请求体：`{"source":"...","text":"..."}` |
| POST | `/api/rag/search` | 相似检索。请求体：`{"query":"...","topK":2}` |
| POST | `/api/rag/clear`、`/api/rag/reload` | 清空 / 重新加载知识库 |
| GET | `/api/finxscope/agents/graph` | 查看多 Agent 图结构（解析后的 XML） |
| POST | `/api/finxscope/agents/graph/reload` | 热重载 `finxscope/agents.xml` |
| POST | `/api/finxscope/agents/graph/run` | 运行多 Agent 图。请求体：`{"input":"...","threadId":"..."}` |
| GET / POST | `/api/finxscope/mode` | 查看当前模式 / 切换模式（body: `{"mode":"normal"\|"finxscope"}`） |
| POST | `/api/finxscope/mode/toggle` | 一键在普通模式与 FinXScope 模式之间切换 |
| POST | `/api/finxscope/intent/analyze` | 意图分析（实体 / 改写 / 意图 / 技能映射） |
| GET / PUT | `/api/finxscope/intent/tree` | 读取 / 更新意图树（版本递增并落盘） |
| GET | `/api/finxscope/intent/versions` | 意图树历史版本 |
| POST | `/api/finxscope/intent/reload` | 从文件重新加载意图树 |
| POST | `/api/finxscope/intent/rollback/{version}` | 回滚到指定版本（生成新版本） |
| GET | `/api/finxscope/memory/{threadId}` | 会话 STM 快照、用户画像、LTM 条目（可带 `q` 测试召回） |
| POST | `/api/finxscope/memory/{threadId}/clear` | 清空会话 STM |
| GET | `/api/finxscope/audit` | 最近审计记录（`limit` 默认 50） |
| GET | `/api/finxscope/metrics` | 指标快照（计数器 + 耗时统计） |
| GET | `/api/finxscope/events` | 最近结构化业务事件 |
| GET / POST / DELETE | `/api/finxscope/todos`、`/api/finxscope/todos/{threadId}` | 查询 / 创建 / 删除 TodoList |
| POST | `/api/finxscope/security/check` | 输入安全检查（Prompt 注入 / 敏感词） |
| POST | `/api/finxscope/skills/reload` | 重新加载 YAML 声明式技能 + 目录技能 |
| GET | `/api/finxscope/workflows/strategies` | 工作流引擎支持的 8 种编排策略 |

SSE 事件（事件名 `message`，data 为 JSON；旧接口事件结构保持兼容，额外带 `traceId`、`runId`、`intent`、`skill` 等字段）：

```json
{"type":"start","threadId":"web-...","traceId":"fx-...","intent":{"id":"finance_research","name":"金融投研","confidence":0.8}}
{"type":"delta","text":"片段"}
{"type":"reasoning","text":"思考片段"}
{"type":"tool_call","id":"call_1","name":"run_skill_script","arguments":"{...}"}
{"type":"tool_result","name":"run_skill_script","preview":"exitCode: 0 ..."}
{"type":"done","traceId":"fx-...","durationMs":1234}
{"type":"error","message":"..."}
```

## 运行原理

1. 请求先进入 FinXScope 网关（`FinXScopeFilter` 注入 traceId / userId / sessionId）；`FinXScopeGateway` 依次执行输入安全、意图分析、技能权限与路由、三层记忆装配，再调用 `AgentService.runStream(...)`，结束后异步写记忆、关闭审计并采集指标。
2. `AgentService` 用 `ReactAgent.builder()` 组装 Agent：`ChatModel`（OpenAI starter）+ 技能工具（`@Tool` 方法）+ TodoList 工具 + MCP 工具（`ToolCallbackProvider`）+ `MemorySaver` + 模型调用次数上限 Hook。
3. 每次请求构建 `UserMessage`：文本 + 选中的技能说明 + `[FinXScope 会话上下文]` / `[FinXScope 记忆上下文]` + 解析后的附件文本 + 图片 `Media`，以 `threadId` 作为 `RunnableConfig` 的会话 ID，因此同一 `threadId` 会持续记住上下文。
4. 通过 `agent.stream(...)` 订阅 `StreamingOutput`，把模型增量、工具调用、工具结果转成事件；网关负责转成旧版 SSE 事件或 AG-UI 协议事件推给浏览器。
5. 技能目录或 YAML 技能变化后，下一次对话检测到版本变化会重建 Agent（工具列表和系统指令可能已变），但复用同一个 `MemorySaver`，历史不丢。
6. 运行模式可在页面右上角一键切换（或调用 `POST /api/finxscope/mode`）：**FinXScope 模式**走完整网关链路；**普通模式**下聊天直接走原始 `AgentService.stream`，不经过安全 / 意图 / 记忆 / 审计链路，Agent 使用原始系统指令且不加载 YAML 声明式技能与 TodoList 工具。`ai.finxscope.enabled` 决定启动时的默认模式。

## 常见问题

**401 / model not found**：检查 `OPENAI_API_KEY`、`OPENAI_BASE_URL`（是否多写了 `/v1`）、`OPENAI_MODEL` 是否为该服务真实存在的模型名。

**图片没有被理解**：确认模型支持视觉输入（如 `gpt-4o`、`qwen-vl-max`、`deepseek-vl` 等）；不支持视觉的模型会忽略或报错。

**MCP 工具为空**：确认 `MCP_ENABLED=true` 或使用了 `mcp-demo` profile；stdio 命令必须能直接执行，且工作目录是项目根目录；服务端日志不要写到 stdout。

**脚本执行失败**：检查 `python3` / `node` 是否在 PATH；页面 Skills 详情里能看到脚本相对路径；错误信息会原样返回给模型。

**扫描版 PDF 没有内容**：当前只做文本层提取，未集成 OCR。可以先在上传前用 OCR 工具转换成文本。

**修改了 SKILL.md 但没生效**：点 Skills 面板右上角刷新，或 `curl -X POST http://localhost:8080/api/skills/reload`。YAML 声明式技能修改后也可用 `POST /api/finxscope/skills/reload` 重新加载。

**FinXScope 相关**：`/api/finxscope/overview` 可查看各层状态；`/api/finxscope/audit?limit=20` 查看请求审计；`/api/finxscope/memory/{threadId}` 查看三层记忆；若要把所有历史请求从头开始，可清空 `data/finxscope/` 和 `data/uploads/`（或设置 `FINXSCOPE_DATA_DIR` 指向新目录）。默认 `FILTER` 权限模式下，`ai.finxscope.security.denied-skills` / `allowed-skills` 可限制技能；设为 `REJECT` 时显式指定无权技能会直接拒绝。

## 安全说明

这是一个本地开发/演示项目，默认没有鉴权。部署到公网前至少需要：加认证与权限、限制可访问的技能目录与文件目录、对脚本执行做容器化/沙箱隔离、限制上传类型与大小，并为 MCP Server 配置可信白名单。上传文件的内容属于不可信输入，可能包含提示注入，生产环境应做额外的内容隔离与审查。FinXScope 底座提供了本地输入拦截、技能权限、审计与 traceId 透传作为起点，但不等同于生产级合规/风控系统，真实金融场景仍需接入企业统一认证、敏感信息脱敏、沙箱与持久化存储。
