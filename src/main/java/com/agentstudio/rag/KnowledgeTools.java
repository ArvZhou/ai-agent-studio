package com.agentstudio.rag;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

/**
 * Tools exposed to the LLM that bridge the agent and the local knowledge base.
 */
@Component
public class KnowledgeTools {

    private final RagService ragService;

    public KnowledgeTools(RagService ragService) {
        this.ragService = ragService;
    }

    @Tool(name = "retrieve_knowledge",
            description = "从本地知识库检索与问题相关的文本片段。当用户问题需要依据已上传文档、"
                    + "内部资料或需要上下文支撑时调用。返回匹配的片段及其来源。")
    public String retrieveKnowledge(
            @ToolParam(description = "用于检索的问题或关键词") String query) {
        if (!ragService.isEnabled()) {
            return "知识库检索未启用。";
        }
        String context = ragService.retrieveContext(query);
        return context.isBlank() ? "未在知识库中找到相关内容。" : context;
    }
}
