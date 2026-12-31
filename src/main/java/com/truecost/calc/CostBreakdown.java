package com.truecost.calc;

import java.util.List;

/**
 * Result of the deterministic cost engine. All rupee amounts are rounded to paise, rates to 2 decimals.
 *
 * @param trueAprPercent        annualised rate of the borrower's real cash flows (monthly IRR x 12), the
 *                              figure RBI's KFS calls APR
 * @param effectiveAnnualPercent the same rate compounded: (1 + monthly IRR)^12 - 1
 * @param advertisedCostOfCredit interest the borrower would pay at the stated rate, reducing balance, with no fees
 * @param actualCostOfCredit     everything paid minus what was actually received
 * @param extraCost              actualCostOfCredit - advertisedCostOfCredit, explained item by item in extraCostItems
 * @param revolving              true for credit cards, where there is no fixed schedule and only rates are compared
 */
public record CostBreakdown(
        boolean revolving,
        double principal,
        double netDisbursed,
        double financedAmount,
        int tenureMonths,
        double emi,
        double computedEmi,
        double advertisedAnnualRatePercent,
        double trueAprPercent,
        double effectiveAnnualPercent,
        double totalPaid,
        double advertisedCostOfCredit,
        double actualCostOfCredit,
        double extraCost,
        List<CostItem> extraCostItems,
        List<String> notes
) {
}
