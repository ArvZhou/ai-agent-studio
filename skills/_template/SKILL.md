---
name: _template
description: "Skill 模板。复制这个目录，修改 SKILL.md 和 scripts 即可添加新技能。"
version: 1.0.0
---

# Skill Template

这是一个最小可用的 skill 示例。创建新 skill 的步骤：

1. 复制 `skills/_template` 为 `skills/<你的技能名>`。
2. 修改本文件顶部的 `name` 和 `description`。`name` 必须匹配 `[A-Za-z0-9_-]`。
3. 把 Python / Node 脚本放进 `scripts/` 目录。
4. 在下面写清楚：**什么时候使用**、**脚本参数**、**输出格式**、**示例调用**。
5. 在页面上点击 Skills 面板右上角的刷新按钮，或调用 `POST /api/skills/reload`。

## 脚本

- `scripts/example.py` — 打印收到的参数。

## 调用方式

`run_skill_script(skill="_template", script="scripts/example.py", args=["hello", "world"])`

## 输出

脚本打印参数列表，退出码为 0。
