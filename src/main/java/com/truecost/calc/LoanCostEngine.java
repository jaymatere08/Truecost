package com.truecost.calc;

import com.truecost.model.Charge;
import com.truecost.model.ChargeTiming;
import com.truecost.model.InterestMethod;
import com.truecost.model.LoanTerms;
import com.truecost.model.ProductType;
import com.truecost.model.RatePeriod;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns extracted {@link LoanTerms} into exact numbers: true APR, total repayment, and an itemised
 * explanation of every rupee paid beyond what the advertised rate implies. Pure Java, no LLM.
 *
 * <p>Cash-flow model (month 0 = disbursal):
 * <ul>
 *   <li>month 0: + (principal - charges deducted from disbursal) - charges paid separately</li>
 *   <li>month 1..n: - (EMI + monthly charges), annual charges in months 1, 13, 25, ...</li>
 * </ul>
 * Charges financed into the loan (e.g. bundled insurance) raise the EMI instead.
 * Contingent charges (late fees, bounce, foreclosure) are not part of the base APR, as in the RBI KFS.
 */
public final class LoanCostEngine {

    private static final double EMI_MISMATCH_TOLERANCE = 0.5; // rupees

    private LoanCostEngine() {
    }

    public static double chargeAmount(Charge c, double principal) {
        double base = c.amount() > 0 ? c.amount() : c.percentOfPrincipal() / 100.0 * principal;
        return c.gstExtra() ? base * (1 + Money.GST_RATE) : base;
    }

    public static boolean isRevolving(LoanTerms t) {
        return t.productType() == ProductType.CREDIT_CARD || t.tenureMonths() <= 0 || t.principal() <= 0;
    }

    public static CostBreakdown analyse(LoanTerms t) {
        if (isRevolving(t)) {
            return analyseRevolving(t);
        }
        int n = t.tenureMonths();
        double p = t.principal();
        double annualRate = t.annualRatePercent();
        boolean flat = t.interestMethod() == InterestMethod.FLAT;
        List<String> notes = new ArrayList<>();
        List<CostItem> items = new ArrayList<>();

        double deducted = 0;
        double paidUpfront = 0;
        double financed = 0;
        double monthly = 0;
        double annual = 0;

        for (Charge c : t.charges()) {
            double amt = chargeAmount(c, p);
            if (amt <= 0) {
                continue;
            }
            String gst = c.gstExtra() ? " incl. 18% GST" : "";
            switch (c.timing()) {
                case UPFRONT_DEDUCTED -> {
                    deducted += amt;
                    items.add(new CostItem(c.name(), Money.round(amt), "Deducted from the amount you receive" + gst));
                }
                case UPFRONT_PAID -> {
                    paidUpfront += amt;
                    items.add(new CostItem(c.name(), Money.round(amt), "Paid by you at the start" + gst));
                }
                case UPFRONT_FINANCED -> {
                    financed += amt;
                    double share = (flat ? EmiCalculator.flatEmi(amt, annualRate, n)
                            : EmiCalculator.reducingEmi(amt, annualRate, n)) * n;
                    items.add(new CostItem(c.name(), Money.round(share), String.format(
                            "₹%,.0f%s added to the loan, so you repay it with interest over %d months",
                            amt, gst, n)));
                }
                case MONTHLY -> {
                    monthly += amt;
                    items.add(new CostItem(c.name(), Money.round(amt * n),
                            String.format("₹%,.2f every month for %d months%s", amt, n, gst)));
                }
                case ANNUAL -> {
                    annual += amt;
                    int years = (n + 11) / 12;
                    items.add(new CostItem(c.name(), Money.round(amt * years),
                            String.format("₹%,.2f a year for %d year(s)%s", amt, years, gst)));
                }
                case CONTINGENT -> notes.add("Not in the APR because it applies only on an event: " + c.name());
            }
        }

        double financedAmount = p + financed;
        double computedEmi = flat ? EmiCalculator.flatEmi(financedAmount, annualRate, n)
                : EmiCalculator.reducingEmi(financedAmount, annualRate, n);
        double emi = t.statedEmi() > 0 ? t.statedEmi() : computedEmi;

        if (flat) {
            double flatExtra = (EmiCalculator.flatEmi(p, annualRate, n) - EmiCalculator.reducingEmi(p, annualRate, n)) * n;
            items.add(new CostItem("Flat-rate interest method", Money.round(flatExtra), String.format(
                    "Interest is charged on the full ₹%,.0f for all %d months even as you repay it, "
                            + "so a %.2f%% flat rate costs much more than %.2f%% on a reducing balance",
                    p, n, annualRate, annualRate)));
        }
        if (t.statedEmi() > 0 && Math.abs(t.statedEmi() - computedEmi) > EMI_MISMATCH_TOLERANCE) {
            double diff = (t.statedEmi() - computedEmi) * n;
            items.add(new CostItem("EMI differs from stated rate", Money.round(diff), String.format(
                    "The document's EMI is ₹%,.2f but the stated rate and charges give ₹%,.2f",
                    t.statedEmi(), computedEmi)));
            notes.add("Stated EMI does not match the stated rate; the APR uses the stated EMI because that is what you pay.");
        }

        double[] cf = new double[n + 1];
        cf[0] = p - deducted - paidUpfront;
        for (int m = 1; m <= n; m++) {
            cf[m] = -(emi + monthly + ((m - 1) % 12 == 0 ? annual : 0));
        }
        double totalPaid = paidUpfront;
        for (int m = 1; m <= n; m++) {
            totalPaid -= cf[m];
        }

        double monthlyIrr = Irr.solve(cf);
        double apr = monthlyIrr * 12 * 100;
        double effective = (Math.pow(1 + monthlyIrr, 12) - 1) * 100;

        double netDisbursed = p - deducted;
        double advertisedCost = EmiCalculator.reducingEmi(p, annualRate, n) * n - p;
        double actualCost = totalPaid - netDisbursed;

        if (t.ratePeriod() == RatePeriod.MONTHLY) {
            notes.add(String.format("Rate was quoted per month (%.2f%%); annualised to %.2f%%.",
                    t.statedRatePercent(), annualRate));
        }

        return new CostBreakdown(false, Money.round(p), Money.round(netDisbursed), Money.round(financedAmount), n,
                Money.round(emi), Money.round(computedEmi), Money.roundPercent(annualRate),
                Money.roundPercent(apr), Money.roundPercent(effective), Money.round(totalPaid),
                Money.round(advertisedCost), Money.round(actualCost), Money.round(actualCost - advertisedCost),
                List.copyOf(items), List.copyOf(notes));
    }

    private static CostBreakdown analyseRevolving(LoanTerms t) {
        double annualRate = t.annualRatePercent();
        double monthly = annualRate / 1200.0;
        double effective = (Math.pow(1 + monthly, 12) - 1) * 100;
        List<CostItem> items = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        double yearly = 0;
        for (Charge c : t.charges()) {
            double amt = chargeAmount(c, 0);
            if (amt <= 0) {
                continue;
            }
            if (c.timing() == ChargeTiming.ANNUAL) {
                yearly += amt;
                items.add(new CostItem(c.name(), Money.round(amt), "Every year" + (c.gstExtra() ? " incl. 18% GST" : "")));
            } else if (c.timing() == ChargeTiming.MONTHLY) {
                yearly += amt * 12;
                items.add(new CostItem(c.name(), Money.round(amt * 12), "Monthly, shown per year"));
            } else if (c.timing() == ChargeTiming.CONTINGENT) {
                items.add(new CostItem(c.name(), Money.round(amt), "Charged only when triggered (e.g. late payment)"));
            } else {
                items.add(new CostItem(c.name(), Money.round(amt), "One-time, not included in the yearly total"));
            }
        }
        notes.add(String.format(
                "Revolving credit: if you carry a balance, %.2f%% a month compounds to %.2f%% a year.",
                annualRate / 12, effective));
        return new CostBreakdown(true, 0, 0, 0, 0, 0, 0, Money.roundPercent(annualRate),
                Money.roundPercent(annualRate), Money.roundPercent(effective), 0, 0, Money.round(yearly),
                Money.round(yearly), List.copyOf(items), List.copyOf(notes));
    }

    /** Monthly rate implied by the contract's own EMI on the financed amount (equals stated rate / 12 for reducing loans). */
    public static double contractMonthlyRate(LoanTerms t, CostBreakdown b) {
        int n = b.tenureMonths();
        double[] cf = new double[n + 1];
        cf[0] = b.financedAmount();
        for (int m = 1; m <= n; m++) {
            cf[m] = -b.emi();
        }
        if (t.interestMethod() != InterestMethod.FLAT && t.statedEmi() <= 0) {
            return t.annualRatePercent() / 1200.0;
        }
        return Irr.solve(cf);
    }
}
