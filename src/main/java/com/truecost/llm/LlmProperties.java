package com.truecost.llm;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param model        Claude model id used for extraction, explanation and chat
 * @param chatEffort   effort for the what-if chat agent (low, medium, high, xhigh, max)
 * @param maxToolTurns upper bound on tool-call rounds per chat message
 */
@ConfigurationProperties(prefix = "truecost.llm")
public record LlmProperties(String model, String chatEffort, int maxToolTurns) {
    public LlmProperties {
        model = model == null || model.isBlank() ? "claude-opus-5-6" : model;
        chatEffort = chatEffort == null || chatEffort.isBlank() ? "medium" : chatEffort;
        maxToolTurns = maxToolTurns <= 0 ? 8 : maxToolTurns;
    }
}
