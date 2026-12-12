---
name: calculator
description: "安全地计算数学表达式（加减乘除、幂、括号、sqrt/sin/cos/log 等函数）。"
version: 1.0.0
---

# Calculator

当用户需要进行算术计算、单位换算中的纯数学部分、或者验证一个算式时使用本 skill。

## 脚本

- `scripts/calc.py` — 使用 Python 的 AST 白名单求值，不会执行任意代码。

## 调用方式

调用 `run_skill_script`：

| 参数 | 值 |
| --- | --- |
| skill | `calculator` |
| script | `scripts/calc.py` |
| args | 表达式本身，作为一个字符串传入，例如 `["(2 + 3) * 4"]` |

## 输出

脚本会把结果打印到 stdout，例如：

```
20
```

如果表达式非法，脚本退出码为 2，并在 stderr 中说明原因。请把 stderr 的内容原样转述给用户，不要自己猜测结果。

## 示例

- `run_skill_script(skill="calculator", script="scripts/calc.py", args=["sqrt(144) + 2**5"])` → `32.0`
- `run_skill_script(skill="calculator", script="scripts/calc.py", args=["7 % 3"])` → `1`
