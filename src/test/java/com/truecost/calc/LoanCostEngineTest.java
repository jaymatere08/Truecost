package com.truecost.calc;

import com.truecost.model.Charge;
import com.truecost.model.ChargeCategory;
import com.truecost.model.ChargeTiming;
import com.truecost.model.InterestMethod;
import com.truecost.model.LoanTerms;
import com.truecost.model.ProductType;
import com.truecost.model.RatePeriod;
import com.truecost.model.RateType;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class LoanCostEngineTest {

    static LoanTerms loan(double principal, double rate, int months, InterestMethod method, List<Charge> charges) {
        return new LoanTerms("Test Bank", ProductType.PERSONAL_LOAN, false, principal, rate, RatePeriod.ANNUAL, method,
                RateType.FIXED, months, 0, false, 0, true, false, 0, 0, false, 0, "", false, false, charges);
    }

    static Charge charge(String name, double amount, double pct, ChargeTiming timing, boolean gst) {
        return new Charge(name, ChargeCategory.OTHER, amount, pct, timing, gst, true, "");
    }

    @Test
    void emiMatchesTextbookValue() {
        // ₹1,00,000 at 12% for 12 months: the standard textbook EMI is ₹8,884.88
        assertThat(EmiCalculator.reducingEmi(100_000, 12, 12)).isCloseTo(8884.88, within(0.01));
    }

    @Test
    void noFeesMeansAprEqualsStatedRate() {
        CostBreakdown b = LoanCostEngine.analyse(loan(500_000, 10.5, 36, InterestMethod.REDUCING_BALANCE, List.of()));
        assertThat(b.trueAprPercent()).isCloseTo(10.5, within(0.001));
        assertThat(b.extraCost()).isCloseTo(0, within(0.01));
    }

    @Test
    void processingFeeDeductedRaisesApr() {
        // 2% fee + 18% GST = ₹2,360 deducted, borrower receives ₹97,640 and still repays ₹8,884.88 x 12
        CostBreakdown b = LoanCostEngine.analyse(loan(100_000, 12, 12, InterestMethod.REDUCING_BALANCE,
                List.of(charge("Processing fee", 0, 2, ChargeTiming.UPFRONT_DEDUCTED, true))));
        assertThat(b.netDisbursed()).isEqualTo(97_640.0);
        double[] cf = new double[13];
        cf[0] = 97_640;
        for (int i = 1; i <= 12; i++) {
            cf[i] = -b.emi();
        }
        // APR must be the rate at which the real cash flows have zero NPV
        assertThat(Irr.npv(cf, b.trueAprPercent() / 1200)).isCloseTo(0, within(2.0));
        assertThat(b.trueAprPercent()).isGreaterThan(16.0).isLessThan(17.0);
        assertThat(b.extraCost()).isCloseTo(2360, within(0.01));
    }

    @Test
    void flatRateIsMuchMoreExpensiveThanItLooks() {
        // A 10% flat rate for 12 months is about 17.97% on a reducing balance
        CostBreakdown b = LoanCostEngine.analyse(loan(100_000, 10, 12, InterestMethod.FLAT, List.of()));
        assertThat(b.emi()).isCloseTo(9166.67, within(0.01));
        assertThat(b.trueAprPercent()).isCloseTo(17.97, within(0.05));
    }

    @Test
    void financedInsuranceIsRepaidWithInterest() {
        CostBreakdown b = LoanCostEngine.analyse(loan(300_000, 14, 24, InterestMethod.REDUCING_BALANCE,
                List.of(charge("Credit shield insurance", 12_000, 0, ChargeTiming.UPFRONT_FINANCED, false))));
        assertThat(b.financedAmount()).isEqualTo(312_000.0);
        double expectedShare = EmiCalculator.reducingEmi(12_000, 14, 24) * 24;
        assertThat(b.extraCostItems()).singleElement()
                .satisfies(i -> assertThat(i.amount()).isCloseTo(expectedShare, within(0.01)));
        assertThat(b.extraCost()).isCloseTo(expectedShare, within(0.05));
    }

    @Test
    void extraCostItemsAlwaysSumToExtraCost() {
        LoanTerms t = loan(250_000, 16, 30, InterestMethod.FLAT, List.of(
                charge("Processing fee", 0, 2.5, ChargeTiming.UPFRONT_DEDUCTED, true),
                charge("Insurance", 9_000, 0, ChargeTiming.UPFRONT_FINANCED, true),
                charge("Platform fee", 99, 0, ChargeTiming.MONTHLY, false),
                charge("Annual maintenance", 500, 0, ChargeTiming.ANNUAL, true),
                charge("Stamp duty", 1_000, 0, ChargeTiming.UPFRONT_PAID, false),
                charge("Cheque bounce", 590, 0, ChargeTiming.CONTINGENT, false)));
        CostBreakdown b = LoanCostEngine.analyse(t);
        double sum = b.extraCostItems().stream().mapToDouble(CostItem::amount).sum();
        assertThat(sum).isCloseTo(b.extraCost(), within(0.1));
        assertThat(b.notes()).anyMatch(n -> n.contains("Cheque bounce"));
    }

    @Test
    void zeroCostEmiWithFeeHasPositiveApr() {
        LoanTerms t = loan(30_000, 0, 6, InterestMethod.REDUCING_BALANCE,
                List.of(charge("Processing fee", 1_499, 0, ChargeTiming.UPFRONT_PAID, true)));
        CostBreakdown b = LoanCostEngine.analyse(t);
        assertThat(b.emi()).isEqualTo(5_000.0);
        assertThat(b.trueAprPercent()).isGreaterThan(20);
    }

    @Test
    void creditCardIsTreatedAsRevolving() {
        LoanTerms card = new LoanTerms("Card Co", ProductType.CREDIT_CARD, false, 0, 3.6, RatePeriod.MONTHLY,
                InterestMethod.REDUCING_BALANCE, RateType.FIXED, 0, 0, false, 0, false, false, 0, 0, false, 0, "",
                false, false, List.of(charge("Annual fee", 999, 0, ChargeTiming.ANNUAL, true)));
        CostBreakdown b = LoanCostEngine.analyse(card);
        assertThat(b.revolving()).isTrue();
        assertThat(b.trueAprPercent()).isCloseTo(43.2, within(0.001));
        assertThat(b.effectiveAnnualPercent()).isCloseTo((Math.pow(1.036, 12) - 1) * 100, within(0.01));
        assertThat(b.extraCost()).isCloseTo(1178.82, within(0.01));
    }

    @Test
    void foreclosureAfterOneYear() {
        LoanTerms t = new LoanTerms("Test", ProductType.PERSONAL_LOAN, false, 500_000, 13, RatePeriod.ANNUAL,
                InterestMethod.REDUCING_BALANCE, RateType.FIXED, 36, 0, false, 0, true, false, 0, 4, true, 12, "",
                false, false, List.of());
        var r = ForeclosureCalculator.calculate(t, 12);
        // the borrower pays the EMI rounded to paise, so the balance is computed with that figure
        double emi = Money.round(EmiCalculator.reducingEmi(500_000, 13, 36));
        double expectedOutstanding = EmiCalculator.outstandingAfter(500_000, 13 / 1200.0, emi, 12);
        assertThat(r.allowedByContract()).isTrue();
        assertThat(r.outstandingPrincipal()).isCloseTo(expectedOutstanding, within(0.01));
        assertThat(r.foreclosureCharge()).isCloseTo(expectedOutstanding * 0.04 * 1.18, within(0.01));
        assertThat(r.savingVersusFullTerm()).isPositive();
        assertThat(r.aprIfClosedPercent()).isGreaterThan(13);

        assertThat(ForeclosureCalculator.calculate(t, 6).allowedByContract()).isFalse();
    }

    @Test
    void scheduleEndsAtZero() {
        var rows = EmiCalculator.schedule(100_000, 0.01, EmiCalculator.reducingEmi(100_000, 12, 12), 12);
        assertThat(rows).hasSize(12);
        assertThat(rows.get(11).closingBalance()).isCloseTo(0, within(0.01));
    }
}
