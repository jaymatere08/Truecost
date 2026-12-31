package com.truecost.calc;

import com.truecost.model.Charge;
import com.truecost.model.LoanTerms;

/**
 * Cost of closing a loan early, after a given number of EMIs have been paid.
 * Outstanding principal uses the contract's implied reducing-balance rate, so it is also right for flat-rate loans
 * that are settled on the actuarial method. Lenders using another method for flat loans may quote a different figure.
 */
public final class ForeclosureCalculator {

    private ForeclosureCalculator() {
    }

    public record ForeclosureResult(
            int closeAfterMonths,
            boolean allowedByContract,
            double outstandingPrincipal,
            double foreclosureCharge,
            double amountToClose,
            double paidBeforeClosing,
            double costOfCreditIfClosed,
            double costOfCreditFullTerm,
            double savingVersusFullTerm,
            double aprIfClosedPercent,
            String note
    ) {
    }

    public static ForeclosureResult calculate(LoanTerms t, int k) {
        CostBreakdown b = LoanCostEngine.analyse(t);
        if (b.revolving()) {
            throw new IllegalArgumentException("Foreclosure does not apply to revolving credit such as credit cards");
        }
        int n = b.tenureMonths();
        if (k <= 0 || k >= n) {
            throw new IllegalArgumentException("Closing month must be between 1 and " + (n - 1));
        }
        double r = LoanCostEngine.contractMonthlyRate(t, b);
        double outstanding = EmiCalculator.outstandingAfter(b.financedAmount(), r, b.emi(), k);
        double fee = outstanding * t.foreclosureChargePercent() / 100.0;
        if (t.foreclosureGstExtra()) {
            fee *= 1 + Money.GST_RATE;
        }
        boolean allowed = k >= t.foreclosureLockInMonths();

        double monthly = 0;
        double annual = 0;
        double paidUpfront = 0;
        double deducted = 0;
        for (Charge c : t.charges()) {
            double amt = LoanCostEngine.chargeAmount(c, t.principal());
            switch (c.timing()) {
                case MONTHLY -> monthly += amt;
                case ANNUAL -> annual += amt;
                case UPFRONT_PAID -> paidUpfront += amt;
                case UPFRONT_DEDUCTED -> deducted += amt;
                default -> {
                }
            }
        }
        double[] cf = new double[k + 1];
        cf[0] = t.principal() - deducted - paidUpfront;
        double paid = paidUpfront;
        for (int m = 1; m <= k; m++) {
            cf[m] = -(b.emi() + monthly + ((m - 1) % 12 == 0 ? annual : 0));
            paid -= cf[m];
        }
        cf[k] -= outstanding + fee;
        double apr = Irr.solve(cf) * 12 * 100;
        double costIfClosed = paid + outstanding + fee - b.netDisbursed();

        String note = allowed ? ""
                : String.format("The contract does not allow foreclosure before month %d.", t.foreclosureLockInMonths());
        return new ForeclosureResult(k, allowed, Money.round(outstanding), Money.round(fee),
                Money.round(outstanding + fee), Money.round(paid), Money.round(costIfClosed),
                b.actualCostOfCredit(), Money.round(b.actualCostOfCredit() - costIfClosed),
                Money.roundPercent(apr), note);
    }
}
