package com.truecost.web;

import com.truecost.audit.AuditReport;
import com.truecost.audit.AuditService;
import com.truecost.llm.ChatAgent;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@RestController
@RequestMapping("/api/audits/{id}/chat")
public class ChatController {

    public record ChatRequest(@NotBlank @Size(max = 2000) String message) {
    }

    private final AuditService audits;
    private final ChatAgent agent;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public ChatController(AuditService audits, ChatAgent agent) {
        this.audits = audits;
        this.agent = agent;
    }

    /** Streams the answer as server-sent events: "delta" (text), "tool" (a calculation being run), "done", "error". */
    @PostMapping(produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter chat(@PathVariable UUID id, @Valid @RequestBody ChatRequest request) {
        AuditReport audit = audits.get(id);
        SseEmitter emitter = new SseEmitter(180_000L);
        executor.execute(() -> agent.chat(audit, request.message(), new ChatAgent.Sink() {
            @Override
            public void text(String delta) {
                send(emitter, "delta", Map.of("text", delta));
            }

            @Override
            public void tool(String name, String input) {
                send(emitter, "tool", Map.of("name", name, "input", input));
            }

            @Override
            public void done() {
                send(emitter, "done", Map.of());
                emitter.complete();
            }

            @Override
            public void error(String message) {
                send(emitter, "error", Map.of("message", message));
                emitter.complete();
            }
        }));
        return emitter;
    }

    @DeleteMapping
    public void reset(@PathVariable UUID id) {
        agent.reset(id);
    }

    private static void send(SseEmitter emitter, String event, Object data) {
        try {
            emitter.send(SseEmitter.event().name(event).data(data, MediaType.APPLICATION_JSON));
        } catch (IOException | IllegalStateException e) {
            // client went away; nothing to do
        }
    }
}
