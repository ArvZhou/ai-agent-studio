# Skills

每个子目录是一个 skill：

```
skills/
└── my-skill/
    ├── SKILL.md          # 必需：frontmatter + 使用说明
    └── scripts/
        ├── main.py       # 可选：Python 脚本
        └── helper.mjs    # 可选：Node 脚本
```

`SKILL.md` 示例：

```markdown
---
name: my-skill
description: "一句话说明什么时候使用这个技能。"
version: 1.0.0
---

# My Skill

详细说明：适用场景、参数格式、输出示例。

## 调用方式

run_skill_script(skill="my-skill", script="scripts/main.py", args=["arg1", "arg2"])
```

规则：

- `name` 只能包含字母、数字、`_`、`-`，且在全部 skills 中唯一。
- 脚本必须放在 `scripts/` 目录内，只支持 `.py`、`.js`、`.mjs`、`.cjs`。
- 脚本以 skill 目录作为工作目录执行，参数会作为命令行参数逐个传入。
- 修改后点击页面上的刷新按钮即可热加载，无需重启应用。
