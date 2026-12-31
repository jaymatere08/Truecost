package com.truecost.eval;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.truecost.calc.CostBreakdown;
import com.truecost.calc.LoanCostEngine;
import com.truecost.guard.PiiMasker;
import com.truecost.llm.LlmProperties;
import com.truecost.llm.TermsExtractor;
import com.truecost.model.Charge;
import com.truecost.model.ChargeTiming;
import com.truecost.model.LoanTerms;
import com.truecost.rules.ComplianceChecker;
import com.truecost.rules.Finding;
import com.truecost.rules.RbiRuleCorpus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;

/**
 * End-to-end eval with the real model: mask -> Claude structured extraction -> engine -> RBI checks, for every
 * document in eval/cases, scored against the hand-written ground truth. Writes eval/results/latest.md.
 *
 * <p>Calls the Claude API (one request per document), so it runs only when asked:
 * set TRUECOST_LLM_EVAL=true and run {@code mvn test -Dtest=ExtractionEvalIT}.
 */
@EnabledIfEnvironmentVariable(named = "TRUECOST_LLM_EVAL", matches = "true")
class ExtractionEvalIT {

    static final double APR_TOLERANCE_PP = 0.10;

    record FieldCheck(String name, Function<LoanTerms, Object> get) {
    }

    static final List<FieldCheck> FIELDS = List.of(
            new FieldCheck("productType", LoanTerms::productType),
            new FieldCheck("digitalLending", LoanTerms::digitalLending),
            new FieldCheck("principal", LoanTerms::principal),
            new FieldCheck("annualRate", t -> round(t.annualRatePercent())),
            new FieldCheck("interestMethod", LoanTerms::interestMethod),
            new FieldCheck("tenureMonths", LoanTerms::tenureMonths),
            new FieldCheck("statedEmi", LoanTerms::statedEmi),
            new FieldCheck("statedAprPresent", LoanTerms::statedAprPresent),
            new FieldCheck("statedAprPercent", t -> round(t.statedAprPercent())),
            new FieldCheck("kfsPresent", LoanTerms::kfsPresent),
            new FieldCheck("coolingOffDays", LoanTerms::coolingOffDays),
            new FieldCheck("foreclosureChargePercent", LoanTerms::foreclosureChargePercent),
            new FieldCheck("foreclosureLockInMonths", LoanTerms::foreclosureLockInMonths),
            new FieldCheck("penalInterestCapitalised", LoanTerms::penalInterestCapitalised),
            new FieldCheck("zeroCostEmiClaim", LoanTerms::zeroCostEmiClaim),
            new FieldCheck("baseCharges(₹)", ExtractionEvalIT::baseChargeTotal));

    @Test
    void extractionAccuracy() throws Exception {
        String model = System.getenv().getOrDefault("TRUECOST_MODEL", "claude-opus-5-6");
        AnthropicClient client = AnthropicOkHttpClient.fromEnv();
        TermsExtractor extractor = new TermsExtractor(client, new LlmProperties(model, null, 0));
        PiiMasker masker = new PiiMasker();
        ComplianceChecker checker = new ComplianceChecker(new RbiRuleCorpus());

        int fieldsRight = 0;
        int fieldsTotal = 0;
        int aprRight = 0;
        int findingsExact = 0;
        int tp = 0;
        int fp = 0;
        int fn = 0;
        List<String> rows = new ArrayList<>();
        List<String> misses = new ArrayList<>();
        List<EvalCase> cases = EvalCase.all();

        for (EvalCase c : cases) {
            LoanTerms got = extractor.extract(masker.mask(c.documentText()).text());
            LoanTerms want = c.terms();
            int right = 0;
            for (FieldCheck f : FIELDS) {
                Object g = f.get().apply(got);
                Object w = f.get().apply(want);
                if (matches(g, w)) {
                    right++;
                } else {
                    misses.add(String.format("%s: %s = %s, expected %s", c.id(), f.name(), g, w));
                }
            }
            fieldsRight += right;
            fieldsTotal += FIELDS.size();

            CostBreakdown b = LoanCostEngine.analyse(got);
            boolean aprOk = Math.abs(b.trueAprPercent() - c.expected().trueAprPercent()) <= APR_TOLERANCE_PP;
            aprRight += aprOk ? 1 : 0;

            Set<String> gotF = new TreeSet<>(checker.check(got, b).stream().map(Finding::code).toList());
            Set<String> wantF = new TreeSet<>(c.expectedFindings());
            boolean exact = gotF.equals(wantF);
            findingsExact += exact ? 1 : 0;
            for (String g : gotF) {
                if (wantF.contains(g)) {
                    tp++;
                } else {
                    fp++;
                }
            }
            for (String w : wantF) {
                if (!gotF.contains(w)) {
                    fn++;
                }
            }
            rows.add(String.format("| %s | %d/%d | %.2f%% | %.2f%% | %s | %s |", c.id(), right, FIELDS.size(),
                    b.trueAprPercent(), c.expected().trueAprPercent(), aprOk ? "yes" : "**no**",
                    exact ? "exact" : "got " + gotF + ", expected " + wantF));
        }

        double precision = tp + fp == 0 ? 1 : (double) tp / (tp + fp);
        double recall = tp + fn == 0 ? 1 : (double) tp / (tp + fn);
        StringBuilder md = new StringBuilder();
        md.append("# Extraction eval: ").append(model).append(", ").append(LocalDate.now()).append("\n\n");
        md.append(String.format("- Field accuracy: **%d/%d (%.1f%%)**%n", fieldsRight, fieldsTotal, 100.0 * fieldsRight / fieldsTotal));
        md.append(String.format("- APR within %.2f pp of the independent calculation: **%d/%d**%n", APR_TOLERANCE_PP, aprRight, cases.size()));
        md.append(String.format("- RBI findings exactly right: **%d/%d**; precision %.2f, recall %.2f%n%n", findingsExact,
                cases.size(), precision, recall));
        md.append("| Document | Fields | APR (extracted) | APR (expected) | APR ok | RBI findings |\n|---|---|---|---|---|---|\n");
        rows.forEach(r -> md.append(r).append('\n'));
        md.append("\n## Field misses\n\n");
        if (misses.isEmpty()) {
            md.append("None.\n");
        }
        misses.forEach(m -> md.append("- ").append(m).append('\n'));

        Path out = Path.of("eval", "results", "latest.md");
        Files.createDirectories(out.getParent());
        Files.writeString(out, md);
        System.out.println(md);
    }

    static double baseChargeTotal(LoanTerms t) {
        double sum = 0;
        for (Charge c : t.charges()) {
            if (c.timing() != ChargeTiming.CONTINGENT) {
                sum += LoanCostEngine.chargeAmount(c, t.principal());
            }
        }
        return round(sum);
    }

    static boolean matches(Object got, Object want) {
        if (got instanceof Number g && want instanceof Number w) {
            return Math.abs(g.doubleValue() - w.doubleValue()) <= 1.0;
        }
        return Objects.equals(got, want);
    }

    static double round(double v) {
        return Math.round(v * 100) / 100.0;
    }
}
