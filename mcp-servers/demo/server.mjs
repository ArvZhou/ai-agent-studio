#!/usr/bin/env node
/**
 * Minimal MCP server over stdio.
 *
 * IMPORTANT: stdout belongs to the MCP protocol. Log with console.error only.
 */
import { McpServer } from "@modelcontextprotocol/sdk/server/mcp.js";
import { StdioServerTransport } from "@modelcontextprotocol/sdk/server/stdio.js";
import { z } from "zod";

const server = new McpServer({
    name: "agent-studio-demo",
    version: "1.0.0",
});

server.tool(
    "get_time",
    "返回指定 IANA 时区的当前时间。默认 Asia/Shanghai。",
    {
        timezone: z.string().optional().describe("IANA timezone, e.g. Asia/Shanghai or Europe/Berlin"),
    },
    async ({ timezone }) => {
        const zone = timezone || "Asia/Shanghai";
        try {
            const text = new Date().toLocaleString("zh-CN", { timeZone: zone });
            return { content: [{ type: "text", text: `${zone}: ${text}` }] };
        } catch (error) {
            return {
                isError: true,
                content: [{ type: "text", text: `Invalid timezone '${zone}': ${error.message}` }],
            };
        }
    },
);

server.tool(
    "add_numbers",
    "把两个数字相加并返回结果。",
    {
        a: z.number().describe("first number"),
        b: z.number().describe("second number"),
    },
    async ({ a, b }) => ({
        content: [{ type: "text", text: String(a + b) }],
    }),
);

server.tool(
    "echo",
    "原样返回输入文本，用于测试 MCP 连接是否正常。",
    {
        text: z.string().describe("text to echo"),
    },
    async ({ text }) => ({
        content: [{ type: "text", text }],
    }),
);

const transport = new StdioServerTransport();
await server.connect(transport);
console.error("[demo-mcp-server] ready on stdio");
