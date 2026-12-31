package com.truecost.llm;

import com.anthropic.client.AnthropicClient;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.StopReason;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.truecost.calc.CostBreakdown;
import com.truecost.calc.CostItem;
import com.truecost.guard.AdviceGuard;
import com.truecost.rules.Finding;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Plain-language explanation. The headline is built in Java from the computed numbers, so it cannot be wrong.
 * The longer explanation comes from the LLM, and is dropped if it contains a number that is not in the facts.
 */
@Service
public class Explainer {

    private static final Logger log = LoggerFactory.getLogger(Explainer.class);
    private static final Pattern NUMBER = Pattern.compile("(?<![A-Za-z])\\d[\\d,]*(?:\\.\\d+)?");

    static final String SYSTEM = """
            You explain the true cost of an Indian loan or credit card to a borrower in plain English.
            Write 3 to 5 short sentences. Use only the numbers given in the facts, written the way they appear there
            (rupees as ₹ with Indian or international grouping, percentages to two decimals). Do not calculate new numbers.
            Say what costs the most and why, and mention the most serious RBI issue if there is one.
            Do not tell the reader whether to take the loan; give facts only.
            """;

    private final AnthropicClient client;
    private final LlmProperties props;
    private final AdviceGuard adviceGuard;
    private final ObjectMapper mapper;

    public Explainer(@Lazy AnthropicClient client, LlmProperties props, AdviceGuard adviceGuard, ObjectMapper mapper) {
        this.client = client;
        this.props = props;
        this.adviceGuard = adviceGuard;
        this.mapper = mapper;
    }

    public static String headline(CostBreakdown b) {
        if (b.revolving()) {
            return String.format("Carrying a balance on this card costs %.2f%% a year (%.2f%% compounded)%s.",
                    b.trueAprPercent(), b.effectiveAnnualPercent(),
                    b.extraCost() > 0 ? String.format(", plus ₹%,.0f a year in regular fees", b.extraCost()) : "");
        }
        if (b.extraCost() < 1) {
            return String.format("The true APR is %.2f%%, the same as the advertised rate: no extra charges were found.",
                    b.trueAprPercent());
        }
        CostItem top = b.extraCostItems().stream().max(Comparator.comparingDouble(CostItem::amount)).orElseThrow();
        return String.format("You'll pay ₹%,.0f more than the advertised %.2f%% interest suggests (true APR %.2f%%), "
                        + "mainly due to %s (₹%,.0f).", b.extraCost(), b.advertisedAnnualRatePercent(), b.trueAprPercent(),
                top.name().toLowerCase(), top.amount());
    }

    public String explain(CostBreakdown b, List<Finding> findings) {
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("headline", headline(b));
        facts.put("breakdown", b);
        List<Map<String, String>> issues = new ArrayList<>();
        for (Finding f : findings) {
            issues.add(Map.of("severity", f.severity().name(), "title", f.title(), "detail", f.detail()));
        }
        facts.put("rbiFindings", issues);
        String json;
        try {
            json = mapper.writeValueAsString(facts);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
        try {
            Message msg = TermsExtractor.call(() -> client.messages().create(MessageCreateParams.builder()
                    .model(props.model())
                    .maxTokens(4000L)
                    .system(SYSTEM)
                    .addUserMessage("<facts>\n" + json + "\n</facts>")
                    .build()));
            if (!StopReason.END_TURN.equals(msg.stopReason().orElse(null))) {
                return null;
            }
            StringBuilder sb = new StringBuilder();
            msg.content().forEach(block -> block.text().ifPresent(t -> sb.append(t.text())));
            String text = sb.toString().strip();
            if (!numbersAreGrounded(text, json)) {
                log.warn("Dropping LLM explanation: it contains numbers that are not in the computed facts");
                return null;
            }
            if (adviceGuard.containsAdvice(text)) {
                text += "\n\n" + AdviceGuard.DISCLAIMER;
            }
            return text;
        } catch (LlmException e) {
            log.warn("Explanation unavailable: {}", e.getMessage());
            return null;
        }
    }

    /** Every number of 3+ significant digits in the text must appear (within rounding) in the facts. */
    static boolean numbersAreGrounded(String text, String factsJson) {
        List<Double> known = new ArrayList<>();
        Matcher fm = NUMBER.matcher(factsJson);
        while (fm.find()) {
            known.add(parse(fm.group()));
        }
        Matcher m = NUMBER.matcher(text);
        while (m.find()) {
            double v = parse(m.group());
            if (v < 100 && !m.group().contains(".")) {
                continue; // small integers: months, counts, list numbers
            }
            boolean ok = known.stream().anyMatch(k -> Math.abs(k - v) <= Math.max(1.0, Math.abs(k) * 0.001)
                    || Math.abs(Math.round(k) - v) < 0.5);
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    private static double parse(String s) {
        try {
            return Double.parseDouble(s.replace(",", ""));
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }
}
