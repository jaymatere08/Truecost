package com.truecost.llm;

import com.anthropic.core.JsonValue;
import com.anthropic.models.messages.Tool;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.truecost.audit.AuditReport;
import com.truecost.calc.CostBreakdown;
import com.truecost.calc.EmiCalculator;
import com.truecost.calc.ForeclosureCalculator;
import com.truecost.calc.LoanCostEngine;
import com.truecost.model.Charge;
import com.truecost.model.LoanTerms;
import com.truecost.rules.RuleSearchService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Java functions the chat agent calls. LLMs are unreliable at IRR and amortisation arithmetic, so every number
 * in a chat answer comes from here, and every RBI statement from {@link RuleSearchService}.
 */
@Component
public class AgentTools {

    private final RuleSearchService rules;
    private final ObjectMapper mapper;

    public AgentTools(RuleSearchService rules, ObjectMapper mapper) {
        this.rules = rules;
        this.mapper = mapper;
    }

    public List<Tool> definitions() {
        return List.of(
                tool("get_audit_summary",
                        "Get the audited loan's extracted terms, the computed true APR and total cost, the itemised "
                                + "extra cost, and the RBI compliance findings. Call this first if you need any fact "
                                + "about the loan.",
                        Map.of(), List.of()),
                tool("foreclosure_cost",
                        "Compute the cost of closing the loan early after a number of EMIs have been paid: outstanding "
                                + "principal, foreclosure charge (with GST if applicable), total to pay, whether the "
                                + "contract allows it, the money saved versus running to term, and the effective APR.",
                        Map.of("months_paid", Map.of("type", "integer",
                                "description", "Number of EMIs paid before closing, e.g. 12 for closing after one year")),
                        List.of("months_paid")),
                tool("what_if",
                        "Recompute the true APR, EMI and total cost under a changed scenario and compare it with the "
                                + "actual loan. Use for questions like 'what if I refuse the insurance', 'what if the "
                                + "rate were 11%', or 'what if I take 36 months instead'. Omit fields you don't change.",
                        Map.of(
                                "remove_charges", Map.of("type", "array", "items", Map.of("type", "string"),
                                        "description", "Names (or parts of names) of charges to remove, e.g. [\"insurance\"]"),
                                "annual_rate_percent", Map.of("type", "number",
                                        "description", "New annual interest rate in percent"),
                                "tenure_months", Map.of("type", "integer", "description", "New tenure in months")),
                        List.of()),
                tool("repayment_schedule",
                        "Month-by-month repayment schedule: opening balance, instalment, interest, principal and "
                                + "closing balance, for a range of months.",
                        Map.of("from_month", Map.of("type", "integer"), "to_month", Map.of("type", "integer")),
                        List.of("from_month", "to_month")),
                tool("search_rbi_rules",
                        "Search RBI regulations (KFS circular, Digital Lending Directions, penal charges, foreclosure, "
                                + "credit card Master Direction). Returns passages with their source circular. Use it "
                                + "before stating what RBI requires, and cite the source given.",
                        Map.of("query", Map.of("type", "string", "description", "What to look up, in plain words")),
                        List.of("query")));
    }

    private static Tool tool(String name, String description, Map<String, Object> properties, List<String> required) {
        return Tool.builder()
                .name(name)
                .description(description)
                .inputSchema(Tool.InputSchema.builder()
                        .properties(JsonValue.from(properties))
                        .required(required)
                        .build())
                .build();
    }

    /** Runs a tool and returns its JSON result. Throws IllegalArgumentException for bad input. */
    public String execute(String name, Map<?, ?> input, AuditReport audit) {
        LoanTerms terms = audit.terms();
        Object result = switch (name) {
            case "get_audit_summary" -> audit;
            case "foreclosure_cost" -> ForeclosureCalculator.calculate(terms, intArg(input, "months_paid"));
            case "what_if" -> whatIf(terms, input);
            case "repayment_schedule" -> schedule(terms, intArg(input, "from_month"), intArg(input, "to_month"));
            case "search_rbi_rules" -> rules.search(String.valueOf(input.get("query")), 4);
            default -> throw new IllegalArgumentException("Unknown tool " + name);
        };
        try {
            return mapper.writeValueAsString(result);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private Map<String, Object> whatIf(LoanTerms terms, Map<?, ?> input) {
        LoanTerms scenario = terms;
        List<String> removed = new ArrayList<>();
        if (input.get("remove_charges") instanceof List<?> names && !names.isEmpty()) {
            List<Charge> kept = new ArrayList<>();
            for (Charge c : terms.charges()) {
                boolean drop = names.stream().anyMatch(n ->
                        c.name().toLowerCase(Locale.ROOT).contains(String.valueOf(n).toLowerCase(Locale.ROOT))
                                || c.category().name().toLowerCase(Locale.ROOT)
                                .contains(String.valueOf(n).toLowerCase(Locale.ROOT)));
                if (drop) {
                    removed.add(c.name());
                } else {
                    kept.add(c);
                }
            }
            scenario = scenario.withCharges(kept);
        }
        if (input.get("annual_rate_percent") instanceof Number || input.get("tenure_months") instanceof Number) {
            double rate = input.get("annual_rate_percent") instanceof Number r ? r.doubleValue() : terms.annualRatePercent();
            int months = input.get("tenure_months") instanceof Number m ? m.intValue() : terms.tenureMonths();
            scenario = scenario.withRateAndTenure(rate, months);
        }
        CostBreakdown before = LoanCostEngine.analyse(terms);
        CostBreakdown after = LoanCostEngine.analyse(scenario);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("chargesRemoved", removed);
        out.put("actual", summary(before));
        out.put("scenario", summary(after));
        out.put("totalPaidDifference", round(after.totalPaid() - before.totalPaid()));
        out.put("costOfCreditDifference", round(after.actualCostOfCredit() - before.actualCostOfCredit()));
        out.put("aprDifferencePercentagePoints", round(after.trueAprPercent() - before.trueAprPercent()));
        return out;
    }

    private static Map<String, Object> summary(CostBreakdown b) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("trueAprPercent", b.trueAprPercent());
        m.put("emi", b.emi());
        m.put("tenureMonths", b.tenureMonths());
        m.put("netDisbursed", b.netDisbursed());
        m.put("totalPaid", b.totalPaid());
        m.put("costOfCredit", b.actualCostOfCredit());
        return m;
    }

    private static Object schedule(LoanTerms terms, int from, int to) {
        CostBreakdown b = LoanCostEngine.analyse(terms);
        if (b.revolving()) {
            throw new IllegalArgumentException("A credit card has no fixed repayment schedule");
        }
        double r = LoanCostEngine.contractMonthlyRate(terms, b);
        var rows = EmiCalculator.schedule(b.financedAmount(), r, b.emi(), b.tenureMonths());
        int start = Math.max(1, from);
        int end = Math.min(b.tenureMonths(), Math.max(start, to));
        return rows.subList(start - 1, end);
    }

    private static int intArg(Map<?, ?> input, String key) {
        if (input.get(key) instanceof Number n) {
            return n.intValue();
        }
        throw new IllegalArgumentException(key + " is required and must be a whole number");
    }

    private static double round(double v) {
        return Math.round(v * 100) / 100.0;
    }
}
