# Agent Studio

基于 **Spring AI Alibaba 1.1.2.2** 的本地 AI Agent 应用：`ReactAgent` + 前端聊天页 + 本地 Skills（Python / Node 脚本）+ MCP 客户端 + 文件解析（含图片多模态理解）。

整个应用是一个 Spring Boot 单体，启动后访问 `http://localhost:8080` 即可使用，不需要数据库。

## 功能

- **Agent**：Spring AI Alibaba `ReactAgent`，支持多轮记忆、工具调用、流式输出（SSE）。
- **模型**：任意 OpenAI 兼容接口（OpenAI、DeepSeek、vLLM、DashScope 兼容模式等），通过环境变量切换。
- **Skills**：技能目录放在项目根目录 `./skills`（不打进 jar），`SKILL.md` 描述流程，`scripts/` 下放 Python / Node 脚本；支持页面热加载，Agent 可读取技能并执行脚本。
- **MCP**：作为 MCP 客户端连接外部 MCP Server（stdio / SSE / streamable-http），把服务端工具注入 Agent；项目内附带一个可直接运行的 Node MCP Demo Server。
- **文件**：上传后立即解析并持久化，聊天时可把附件加入上下文；图片以多模态方式发送给支持视觉的模型。
- **Web UI**：单页聊天界面，含 Skills / MCP / 文件侧栏、流式打字效果、工具调用卡片、文件预览与拖拽上传。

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

上传大小限制：单文件 25MB，单请求 60MB（`spring.servlet.multipart`）。

## 目录结构

```
ai-agent-studio/
├── pom.xml
├── src/main/java/com/agentstudio/
│   ├── AiAgentApplication.java
│   ├── agent/              # ReactAgent 封装 + SSE 流式聊天
│   ├── config/             # 配置属性、MemorySaver
│   ├── file/               # 文件存储、解析器（text/pdf/docx/xlsx/image）
│   ├── mcp/                # MCP 工具聚合
│   ├── skill/              # Skill 加载、热重载、脚本执行、Agent 工具
│   └── web/                # REST / SSE 控制器
├── src/main/resources/
│   ├── application.yml
│   ├── application-mcp-demo.yml
│   └── static/             # 前端页面（index.html / styles.css / app.js）
├── skills/                 # ★ 本地技能（不在 resources 下）
│   ├── calculator/
│   ├── text-stats/
│   └── _template/
├── mcp-servers/demo/       # ★ Node MCP Server 示例
└── data/uploads/           # 上传文件与解析结果（运行时生成）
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
| POST | `/api/chat/stream` | SSE 聊天。请求体：`{"message":"...","threadId":"...","attachmentIds":["..."]}` |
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

SSE 事件（事件名 `message`，data 为 JSON）：

```json
{"type":"start","threadId":"web-..."}
{"type":"delta","text":"片段"}
{"type":"reasoning","text":"思考片段"}
{"type":"tool_call","id":"call_1","name":"run_skill_script","arguments":"{...}"}
{"type":"tool_result","name":"run_skill_script","preview":"exitCode: 0 ..."}
{"type":"done"}
{"type":"error","message":"..."}
```

## 运行原理

1. `AgentService` 用 `ReactAgent.builder()` 组装 Agent：`ChatModel`（OpenAI starter）+ 技能工具（`@Tool` 方法）+ MCP 工具（`ToolCallbackProvider`）+ `MemorySaver` + 模型调用次数上限 Hook。
2. 每次请求构建 `UserMessage`：文本 + 解析后的附件文本 + 图片 `Media`，以 `threadId` 作为 `RunnableConfig` 的会话 ID，因此同一 `threadId` 会持续记住上下文。
3. 通过 `agent.stream(...)` 订阅 `StreamingOutput`，把模型增量、工具调用、工具结果转成 SSE 推给浏览器。
4. 技能目录变化后，下一次对话检测到版本变化会重建 Agent（工具列表和系统指令可能已变），但复用同一个 `MemorySaver`，历史不丢。

## 常见问题

**401 / model not found**：检查 `OPENAI_API_KEY`、`OPENAI_BASE_URL`（是否多写了 `/v1`）、`OPENAI_MODEL` 是否为该服务真实存在的模型名。

**图片没有被理解**：确认模型支持视觉输入（如 `gpt-4o`、`qwen-vl-max`、`deepseek-vl` 等）；不支持视觉的模型会忽略或报错。

**MCP 工具为空**：确认 `MCP_ENABLED=true` 或使用了 `mcp-demo` profile；stdio 命令必须能直接执行，且工作目录是项目根目录；服务端日志不要写到 stdout。

**脚本执行失败**：检查 `python3` / `node` 是否在 PATH；页面 Skills 详情里能看到脚本相对路径；错误信息会原样返回给模型。

**扫描版 PDF 没有内容**：当前只做文本层提取，未集成 OCR。可以先在上传前用 OCR 工具转换成文本。

**修改了 SKILL.md 但没生效**：点 Skills 面板右上角刷新，或 `curl -X POST http://localhost:8080/api/skills/reload`。

## 安全说明

这是一个本地开发/演示项目，默认没有鉴权。部署到公网前至少需要：加认证与权限、限制可访问的技能目录与文件目录、对脚本执行做容器化/沙箱隔离、限制上传类型与大小，并为 MCP Server 配置可信白名单。上传文件的内容属于不可信输入，可能包含提示注入，生产环境应做额外的内容隔离与审查。
