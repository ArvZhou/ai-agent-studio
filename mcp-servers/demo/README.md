# Demo MCP Server

这是一个最小的 MCP stdio 服务端，用来验证 Agent 的 MCP 客户端接入。

## 启动

```bash
cd mcp-servers/demo
npm install
npm start          # 手动运行（会阻塞在 stdio，等待 MCP 握手）
```

## 接入 Agent

方式一：使用内置的 `mcp-demo` profile：

```bash
# 回到项目根目录
./run.sh -Dspring-boot.run.profiles=mcp-demo
```

`application-mcp-demo.yml` 会以如下命令拉起本服务：

```yaml
spring:
  ai:
    mcp:
      client:
        enabled: true
        stdio:
          connections:
            demo:
              command: node
              args:
                - ./mcp-servers/demo/server.mjs
```

方式二：通过环境变量启动（适合自定义 server）：

```bash
MCP_ENABLED=true ./run.sh
```

然后在 `application.yml` 的 `spring.ai.mcp.client` 下添加连接，详见项目根目录 README。

## 工具

| 工具 | 说明 |
| --- | --- |
| `get_time` | 返回指定时区的当前时间 |
| `add_numbers` | 两个数字相加 |
| `echo` | 原样返回文本，用于连通性测试 |

## 自己写 MCP Server

本目录就是模板：复制一份，修改 `server.mjs` 中的 `server.tool(...)` 即可。也可以使用 SSE / streamable-http 传输，Spring AI 客户端同样支持。
