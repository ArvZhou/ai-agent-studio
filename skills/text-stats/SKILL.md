---
name: text-stats
description: "统计文本的字符数、单词数、行数和中文字符数。提供 Python 和 Node 两个实现。"
version: 1.0.0
---

# Text Stats

当用户要求统计一段文字的规模，或在总结前需要判断文本长度时使用本 skill。

## 脚本

- `scripts/stats.py` — Python 实现
- `scripts/stats.mjs` — Node 实现（两者输出一致）

## 调用方式

通过 `run_skill_script` 调用，文本作为单个参数传入：

| 参数 | 值 |
| --- | --- |
| skill | `text-stats` |
| script | `scripts/stats.py` 或 `scripts/stats.mjs` |
| args | `["要统计的整段文本"]` |

如果没有传参数，脚本会尝试从 stdin 读取，但 Agent 调用时应当显式传入文本。

## 输出

每行一项，便于直接转述：

```
chars: 42
chars_no_space: 36
words: 7
lines: 1
cjk_chars: 24
```

## 示例

`run_skill_script(skill="text-stats", script="scripts/stats.py", args=["Agent 把模型、工具和文件连接在了一起。"])`

优先使用 `stats.py`；如果环境中没有 Python，再使用 `stats.mjs`。
