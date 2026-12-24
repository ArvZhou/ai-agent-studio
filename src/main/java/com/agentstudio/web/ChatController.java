package com.agentstudio.web;

import com.agentstudio.agent.ChatRequest;
import com.agentstudio.finxscope.gateway.FinXScopeGateway;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api")
public class ChatController {

    private final FinXScopeGateway gateway;

    public ChatController(FinXScopeGateway gateway) {
        this.gateway = gateway;
    }

    @PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@RequestBody ChatRequest request) {
        return gateway.stream(request, false);
    }
}
