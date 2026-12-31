package com.truecost.rules;

import com.truecost.calc.LoanCostEngine;
import com.truecost.model.Charge;
import com.truecost.model.ChargeCategory;
import com.truecost.model.ChargeTiming;
import com.truecost.model.InterestMethod;
import com.truecost.model.LoanTerms;
import com.truecost.model.ProductType;
import com.truecost.model.RatePeriod;
import com.truecost.model.RateType;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ComplianceCheckerTest {

    private final RbiRuleCorpus corpus;
    private final ComplianceChecker checker;

    ComplianceCheckerTest() throws IOException {
        corpus = new RbiRuleCorpus();
        checker = new ComplianceChecker(corpus);
    }

    private List<String> codes(LoanTerms t) {
        return checker.check(t, LoanCostEngine.analyse(t)).stream().map(Finding::code).toList();
    }

    @Test
    void corpusLoadsEveryRuleWithASource() {
        assertThat(corpus.all()).hasSizeGreaterThanOrEqualTo(20);
        assertThat(corpus.all()).allSatisfy(r -> {
            assertThat(r.source()).isNotBlank();
            assertThat(r.text()).isNotBlank().doesNotContain("<!--");
        });
    }

    @Test
    void cleanBankLoanHasNoProblems() {
        LoanTerms t = new LoanTerms("Bank", ProductType.PERSONAL_LOAN, false, 500_000, 11, RatePeriod.ANNUAL,
                InterestMethod.REDUCING_BALANCE, RateType.FIXED, 36, 0, true, 11.0, true, false, 0, 0, false, 0,
                "", false, false, List.of());
        assertThat(checker.check(t, LoanCostEngine.analyse(t))).isEmpty();
    }

    @Test
    void digitalLoanWithHiddenInsuranceIsFlagged() {
        LoanTerms t = new LoanTerms("QuickCash", ProductType.PERSONAL_LOAN, true, 200_000, 14, RatePeriod.ANNUAL,
                InterestMethod.REDUCING_BALANCE, RateType.FIXED, 24, 0, true, 15.0, true, false, 0, 0, false, 0,
                "", false, false, List.of(
                new Charge("Processing fee", ChargeCategory.PROCESSING_FEE, 0, 2, ChargeTiming.UPFRONT_DEDUCTED, true, true, ""),
                new Charge("Loan protect insurance", ChargeCategory.INSURANCE, 8_000, 0, ChargeTiming.UPFRONT_FINANCED, false, false, "")));
        List<Finding> findings = checker.check(t, LoanCostEngine.analyse(t));
        assertThat(findings).extracting(Finding::code)
                .contains("APR_UNDERSTATED", "CHARGE_OUTSIDE_KFS", "COOLING_OFF_MISSING", "INSURANCE_FINANCED");
        assertThat(findings).filteredOn(f -> f.code().equals("APR_UNDERSTATED"))
                .singleElement().satisfies(f -> assertThat(f.citation().id()).isEqualTo("KFS-3"));
    }

    @Test
    void floatingRateHomeLoanForeclosureChargeIsAViolation() {
        LoanTerms t = new LoanTerms("HFC", ProductType.HOME_LOAN, false, 4_000_000, 8.75, RatePeriod.ANNUAL,
                InterestMethod.REDUCING_BALANCE, RateType.FLOATING, 240, 0, true, 8.9, true, false, 0, 2, true, 0,
                "", false, false, List.of());
        assertThat(codes(t)).contains("FORECLOSURE_ON_FLOATING");
    }

    @Test
    void noCostEmiWithFeeIsFlagged() {
        LoanTerms t = new LoanTerms("Store", ProductType.CONSUMER_DURABLE_LOAN, false, 60_000, 0, RatePeriod.ANNUAL,
                InterestMethod.REDUCING_BALANCE, RateType.FIXED, 9, 0, false, 0, false, false, 0, 0, false, 0,
                "", false, true, List.of(
                new Charge("Processing fee", ChargeCategory.PROCESSING_FEE, 1_999, 0, ChargeTiming.UPFRONT_PAID, true, false, "")));
        assertThat(codes(t)).contains("ZERO_COST_NOT_ZERO", "KFS_MISSING");
    }
}
