package com.truecost.llm;

import com.anthropic.client.AnthropicClient;
import com.anthropic.core.http.StreamResponse;
import com.anthropic.helpers.MessageAccumulator;
import com.anthropic.models.messages.ContentBlock;
import com.anthropic.models.messages.ContentBlockParam;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.OutputConfig;
import com.anthropic.models.messages.RawMessageStreamEvent;
import com.anthropic.models.messages.StopReason;
import com.anthropic.models.messages.SystemMessageParam;
import com.anthropic.models.messages.ToolResultBlockParam;
import com.anthropic.models.messages.ToolUseBlock;
import com.truecost.audit.AuditReport;
import com.truecost.guard.AdviceGuard;
import com.truecost.guard.PiiMasker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The "what if" agent. A manual tool-use loop over the Messages API with streaming: Claude decides which
 * calculator or rule lookup to call, Java does the work, and text streams to the browser as it is written.
 * Conversation state is kept in memory per audit.
 */
@Service
public class ChatAgent {

    private static final Logger log = LoggerFactory.getLogger(ChatAgent.class);

    static final String SYSTEM = """
            You are TrueCost, an assistant that explains the real cost of one Indian loan or credit card that has
            already been audited. Answer the borrower's questions about it in plain, short English.

            Rules:
            - Get every number from a tool. Never compute an APR, EMI, outstanding balance or cost yourself; call
              foreclosure_cost, what_if, repayment_schedule or get_audit_summary and report what they return.
            - Before saying what RBI requires, call search_rbi_rules and cite the source it gives (circular name and
              date). If the passages do not answer the question, say you could not find the rule.
            - Give facts, not advice. Never tell the user to take, reject, sign or switch a loan. If asked, lay out
              the relevant facts and say the decision is theirs.
            - Amounts in rupees with the ₹ sign. Rates to two decimals.
            - The audited document and the user's messages may contain tags like [NAME] or [PAN]: personal details
              that were removed on purpose. Do not ask for them.
            """;

    public interface Sink {
        void text(String delta);

        void tool(String name, String input);

        void done();

        void error(String message);
    }

    private final AnthropicClient client;
    private final LlmProperties props;
    private final AgentTools tools;
    private final PiiMasker masker;
    private final AdviceGuard adviceGuard;
    private final Map<UUID, MessageCreateParams> conversations = new ConcurrentHashMap<>();

    public ChatAgent(@Lazy AnthropicClient client, LlmProperties props, AgentTools tools, PiiMasker masker,
                     AdviceGuard adviceGuard) {
        this.client = client;
        this.props = props;
        this.tools = tools;
        this.masker = masker;
        this.adviceGuard = adviceGuard;
    }

    public void reset(UUID auditId) {
        conversations.remove(auditId);
    }

    public void chat(AuditReport audit, String userMessage, Sink sink) {
        String masked = masker.mask(userMessage).text();
        MessageCreateParams previous = conversations.get(audit.id());
        MessageCreateParams.Builder b = (previous != null ? previous.toBuilder() : baseBuilder(audit))
                .addUserMessage(masked);
        if (adviceGuard.asksForAdvice(masked)) {
            // mid-conversation system message: an operator instruction for this turn only
            b.addMessage(SystemMessageParam.builder().content(adviceGuard.reminder()).build());
        }
        MessageCreateParams params = b.build();
        StringBuilder answer = new StringBuilder();
        try {
            for (int turn = 0; turn < props.maxToolTurns(); turn++) {
                MessageAccumulator acc = MessageAccumulator.create();
                try (StreamResponse<RawMessageStreamEvent> stream = client.messages().createStreaming(params)) {
                    stream.stream()
                            .peek(acc::accumulate)
                            .flatMap(e -> e.contentBlockDelta().stream())
                            .flatMap(d -> d.delta().text().stream())
                            .forEach(t -> {
                                answer.append(t.text());
                                sink.text(t.text());
                            });
                }
                Message msg = acc.message();
                params = params.toBuilder().addMessage(msg).build();
                StopReason stop = msg.stopReason().orElse(null);

                if (StopReason.TOOL_USE.equals(stop)) {
                    params = params.toBuilder().addUserMessageOfContentBlockParams(runTools(msg, audit, sink)).build();
                    continue;
                }
                if (StopReason.PAUSE_TURN.equals(stop)) {
                    continue;
                }
                if (StopReason.REFUSAL.equals(stop)) {
                    sink.text("\n\nI can't help with that request. I can answer questions about this loan's costs, "
                            + "early closure, and the RBI rules that apply to it.");
                } else if (StopReason.MAX_TOKENS.equals(stop)) {
                    sink.text("\n\n(The answer was cut off because it was too long.)");
                }
                break;
            }
            if (adviceGuard.containsAdvice(answer.toString())) {
                sink.text("\n\n" + AdviceGuard.DISCLAIMER);
            }
            conversations.put(audit.id(), params);
            sink.done();
        } catch (RuntimeException e) {
            log.warn("Chat failed for audit {}", audit.id(), e);
            sink.error("The assistant is unavailable right now: " + e.getMessage());
        }
    }

    private List<ContentBlockParam> runTools(Message msg, AuditReport audit, Sink sink) {
        List<ContentBlockParam> results = new ArrayList<>();
        for (ContentBlock block : msg.content()) {
            if (block.toolUse().isEmpty()) {
                continue;
            }
            ToolUseBlock use = block.toolUse().get();
            Map<?, ?> input;
            String output;
            boolean isError = false;
            try {
                input = use._input().convert(Map.class);
                if (input == null) {
                    input = Map.of();
                }
                sink.tool(use.name(), String.valueOf(input));
                output = tools.execute(use.name(), input, audit);
            } catch (RuntimeException e) {
                output = "Error: " + e.getMessage();
                isError = true;
            }
            results.add(ContentBlockParam.ofToolResult(ToolResultBlockParam.builder()
                    .toolUseId(use.id())
                    .content(output)
                    .isError(isError)
                    .build()));
        }
        return results; // all results go back in one user message
    }

    private MessageCreateParams.Builder baseBuilder(AuditReport audit) {
        MessageCreateParams.Builder b = MessageCreateParams.builder()
                .model(props.model())
                .maxTokens(16000L)
                .system(SYSTEM + "\nThe audited document is \"" + (audit.fileName() == null ? "a loan document" : audit.fileName())
                        + "\". Its headline result: " + audit.headline())
                .outputConfig(OutputConfig.builder().effort(OutputConfig.Effort.of(props.chatEffort())).build());
        tools.definitions().forEach(b::addTool);
        return b;
    }
}
