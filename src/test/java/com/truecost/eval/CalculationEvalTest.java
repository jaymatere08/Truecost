package com.truecost.eval;

import com.truecost.calc.CostBreakdown;
import com.truecost.calc.LoanCostEngine;
import com.truecost.rules.ComplianceChecker;
import com.truecost.rules.Finding;
import com.truecost.rules.RbiRuleCorpus;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * Given the correct terms of each eval document, the Java engine must reproduce the APR and extra cost that an
 * independent implementation (eval/tools/independent-apr.mjs) computed, and raise exactly the expected RBI findings.
 * This isolates the maths and the rules from the LLM; ExtractionEvalIT measures the LLM.
 */
class CalculationEvalTest {

    @TestFactory
    Stream<DynamicTest> everyEvalDocument() throws IOException {
        ComplianceChecker checker = new ComplianceChecker(new RbiRuleCorpus());
        return EvalCase.all().stream().map(c -> DynamicTest.dynamicTest(c.id(), () -> {
            CostBreakdown b = LoanCostEngine.analyse(c.terms());
            assertThat(b.trueAprPercent()).as("APR").isCloseTo(c.expected().trueAprPercent(), within(0.011));
            assertThat(b.effectiveAnnualPercent()).as("effective rate")
                    .isCloseTo(c.expected().effectiveAnnualPercent(), within(0.011));
            assertThat(b.extraCost()).as("extra cost").isCloseTo(c.expected().extraCost(), within(1.0));
            if (c.expected().emi() != null) {
                assertThat(b.emi()).as("EMI").isCloseTo(c.expected().emi(), within(0.011));
            }
            assertThat(checker.check(c.terms(), b)).extracting(Finding::code)
                    .as("RBI findings").containsExactlyInAnyOrderElementsOf(c.expectedFindings());
        }));
    }
}
