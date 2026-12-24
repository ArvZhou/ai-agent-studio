# FinXScope 底座的本地实现

本项目在原有 Spring AI Alibaba `ReactAgent` 应用之上，增加了一层 FinXScope 风格的智能体运行底座（包名 `com.agentstudio.finxscope`）。

> 说明：阿里云 FinXScope 是面向金融行业的商业级智能体底座产品。本仓库里的实现是一个**本地、可运行、可扩展的架构参考实现**，复用当前项目的 Spring AI Alibaba / Skills / MCP / 文件解析能力，不依赖数据库、Redis 或向量库。

## 1. 能力地图

| FinXScope 能力 | 本地实现 | 入口 / 代码 |
| --- | --- | --- |
| 接入网关引擎 | 请求协议适配（旧版 SSE + AG-UI）、traceId / userId / sessionId 注入、输入安全拦截、流式生命周期 | `FinXScopeFilter`、`FinXScopeGateway`、`AgUiEventTranslator` |
| 意图引擎 | 金融 NER（股票代码、公司、金额、百分比、日期）、查询改写（指代消解 / 别名展开 / 术语标准化）、意图树分类、技能映射 | `intent/` 包 |
| 统一执行引擎 | 所有聊天请求统一走网关前置 / 策略执行 / 后置闭环；共享执行上下文、拦截器式前后处理、工作流策略 | `FinXScopeGateway`、`workflow/WorkflowEngine` |
| 三层记忆系统 | STM（滑窗 + 规则压缩摘要）、LTM（CJK bigram / token 相似度 + 时间衰减 + JSON 持久化）、UserProfile（风险等级 / 金额 / 偏好 / 关注板块） | `memory/` 包 |
| 三层技能体系 | YAML 声明式技能 + `SKILL.md`/脚本技能 + Java `@Tool` Bean（现有管理/文本/计算/MCP/Todo 工具） | `finxscope/skills.yml`、`DeclarativeSkillRegistry`、`SkillRegistry`、`TodoTools` |
| 安全合规 | Prompt 注入检测、敏感词过滤、User-Agent-Skill 三级权限（NONE / FILTER / REJECT）、全链路审计留痕 | `security/` 包、`audit/` 包 |
| 可观测性 | 结构化 `finxscope.biz` 日志、内存事件环、指标注册表（可替换为 Prometheus）、审计 JSONL | `observability/` 包、`AuditService` |
| TodoList 任务管理 | 两级步骤（step / subStep）、单 IN_PROGRESS 约束、完成后自动激活下一步、7 个 Agent 工具 | `todo/` 包 |
| 双模 / 多编排执行底座 | 通用工作流引擎，支持 SEQUENTIAL / PARALLEL / LOOP / MSGHUB / DEBATE / GRAPH / ROUTING / SUPERVISOR 八种策略 | `workflow/WorkflowEngine` |
| 配置热更新 | 意图树文件热加载、REST 更新 / 版本列表 / 回滚；YAML 技能文件热加载；Skills 面板刷新 | `IntentTreeStore`、`DeclarativeSkillRegistry` |

## 2. 一次聊天请求的执行链路

```
Browser / API caller
   │  POST /api/chat/stream (legacy SSE)
   │  POST /api/finxscope/chat/stream (AG-UI SSE)
   ▼
FinXScopeFilter  ── 注入 X-Trace-Id / X-User-Id / X-Session-Id 到 MDC 与响应头
   ▼
FinXScopeGateway
   ├─ 1. 输入安全网关 InputSecurityGuard（PASS / WARN / BLOCK）
   ├─ 2. 意图引擎 IntentEngine（NER → 改写 → 意图树 → 技能映射）
   ├─ 3. 技能权限与路由 PermissionService（显式技能优先；否则按意图树映射）
   ├─ 4. 三层记忆装配 MemoryManager（STM 摘要 + LTM 召回 + UserProfile）
   ├─ 5. 发送 start / RUN_STARTED 事件（含 traceId、intent、skill 元数据）
   ├─ 6. AgentService.runStream 执行 ReAct + Skills + MCP + TodoList 工具
   │       └─ 原始事件：reasoning / delta / tool_call / tool_result / done / error
   └─ 7. 后置：记忆异步写入（STM 同步 + LTM/Profile 后台）→ 审计落盘 → 指标采集 → done / RUN_FINISHED
```

旧接口 `POST /api/chat/stream` 事件结构保持兼容，仅增加 `traceId`、`runId`、`intent`、`skill` 等字段；前端可以直接展示意图、技能与 trace 摘要。

## 3. 意图树

默认文件：`finxscope/intent-tree.yml`（优先）或打包内默认 `src/main/resources/finxscope/intent-tree.yml`。

节点字段：

```yaml
- id: finance_research
  name: 金融投研
  description: 行情、个股、基金、财报、估值等金融分析
  keywords: [股价, 行情, 走势, 估值, 财报, 茅台, 宁德时代]
  skills: []          # 命中后映射到的本地技能，可配置多个
  priority: 15
  enabled: true
  children: []
```

管理接口：

- `POST /api/finxscope/intent/analyze`：`{"text":"茅台最近咋样"}`，返回实体、改写、意图、技能映射。
- `GET /api/finxscope/intent/tree` / `PUT /api/finxscope/intent/tree`：读取 / 更新（自动版本号 +1 并写回文件）。
- `GET /api/finxscope/intent/versions` / `POST /api/finxscope/intent/reload` / `POST /api/finxscope/intent/rollback/{version}`。

## 4. 记忆与数据文件

运行数据默认写入 `data/finxscope/`（已加入 `.gitignore`）：

| 文件 | 内容 |
| --- | --- |
| `audit.jsonl` | 每次请求一条完整审计记录（输入、改写、意图、技能、安全结果、工具调用、耗时、状态） |
| `biz.jsonl` | 结构化业务事件日志（请求开始/结束、工具调用、记忆写入） |
| `ltm.json` | 长期记忆条目（按用户隔离） |
| `profiles.json` | 用户画像 |
| `todos.json` | TodoList 持久化 |

STM 保存在内存中（会话级），滑窗超限后把较早轮次压缩进摘要；LTM 召回使用 CJK bigram + 英文/数字 token 重叠度、时间衰减与重要性加权。升级到生产环境时可以按相同接口替换为 Redis（STM）与 PostgreSQL + pgvector（LTM）。

## 5. 安全与权限

- 输入安全：内置 Prompt 注入规则 + 可配置 `sensitive-words`；风险分 >= `block-threshold` 时直接拦截并记录审计。
- 权限模式 `ai.finxscope.security.mode`：
  - `NONE`：不限制；
  - `FILTER`：过滤/路由时跳过无权技能，显式指定无权技能时降级为普通回答；
  - `REJECT`：显式指定无权技能直接拒绝请求。
- 策略字段：`allowed-skills`、`denied-skills`、`user-denied-skills`（`userId -> [skill]`）。
- 审计：审计记录包含 `traceId/sessionId/userId/channel`，日志 MDC 与 `X-Trace-Id` 响应头贯穿全链路。

## 6. 配置项（`ai.finxscope.*`）

| 配置 | 默认值 | 说明 |
| --- | --- | --- |
| `enabled` | `true` | 总开关；关闭后回退到原始 `AgentService.stream` |
| `data-dir` | `./data/finxscope` | 运行数据目录 |
| `declarative-skills-file` | `./finxscope/skills.yml` | YAML 声明式技能文件 |
| `intent.tree-file` | `./finxscope/intent-tree.yml` | 意图树文件 |
| `intent.auto-route-skill` | `true` | 未显式选技能时按意图映射自动选技能 |
| `memory.stm-max-turns` / `stm-max-chars` | `12` / `6000` | STM 滑窗上限 |
| `memory.ltm-top-k` / `ltm-min-score` | `3` / `0.05` | LTM 召回数量与阈值 |
| `memory.async-write` | `true` | LTM/Profile 后台异步写入 |
| `memory.persist` | `true` | 是否写 `ltm.json` / `profiles.json` |
| `security.mode` | `FILTER` | `NONE` / `FILTER` / `REJECT` |
| `security.block-prompt-injection` | `true` | 是否拦截 Prompt 注入 |
| `security.block-threshold` | `0.8` | 风险分拦截阈值 |
| `security.allowed-skills` / `denied-skills` / `user-denied-skills` | 空 | 技能权限策略 |
| `security.sensitive-words` | 空 | 敏感词列表 |
| `audit.enabled` / `audit.persist` / `audit.max-entries` | `true` / `true` / `500` | 审计开关、落盘、内存保留条数 |
| `gateway.agui-enabled` | `true` | 是否启用 AG-UI 接口 |
| `gateway.max-input-chars` | `20000` | 单次输入上限 |
| `todo.enabled` / `todo.persist` / `todo.max-steps` | `true` / `true` / `20` | TodoList 配置 |

## 7. 扩展点

- **意图树 / 技能映射**：直接改 `finxscope/intent-tree.yml` 或调用 REST 更新 / 回滚。
- **声明式技能**：往 `finxscope/skills.yml` 加条目（`name` / `description` / `version` / `tools` / `content`），调用 `/api/skills/reload` 即可生效。
- **记忆后端**：`ShortTermMemory`、`LongTermMemory`、`UserProfileService` 是独立 Spring Bean，可替换实现为 Redis / PostgreSQL。
- **安全策略**：在 `InputSecurityGuard` 增加规则，或在 `PermissionService` 接入企业鉴权。
- **工作流**：注入 `WorkflowEngine` 即可使用八种编排策略；通过 `WorkflowContext` 在步骤间共享上下文和 transcript。
- **可观测性**：`MetricsRegistry` 的指标名保持 Prometheus 风格，可桥接到 Micrometer；`BizLogger` 输出 JSON Lines，可直接接日志平台。
