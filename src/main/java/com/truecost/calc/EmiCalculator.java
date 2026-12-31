package com.truecost.calc;

import java.util.ArrayList;
import java.util.List;

public final class EmiCalculator {

    private EmiCalculator() {
    }

    /** Reducing-balance EMI. annualRatePercent is nominal, compounded monthly. */
    public static double reducingEmi(double principal, double annualRatePercent, int months) {
        requireMonths(months);
        double r = annualRatePercent / 1200.0;
        if (r == 0) {
            return principal / months;
        }
        double growth = Math.pow(1 + r, months);
        return principal * r * growth / (growth - 1);
    }

    /** Flat-rate EMI: interest charged on the original principal for the whole tenure. */
    public static double flatEmi(double principal, double annualRatePercent, int months) {
        requireMonths(months);
        double totalInterest = principal * annualRatePercent / 100.0 * months / 12.0;
        return (principal + totalInterest) / months;
    }

    /** Principal still owed after k instalments of emi at monthly rate r. */
    public static double outstandingAfter(double principal, double monthlyRate, double emi, int k) {
        if (monthlyRate == 0) {
            return Math.max(0, principal - emi * k);
        }
        double growth = Math.pow(1 + monthlyRate, k);
        return Math.max(0, principal * growth - emi * (growth - 1) / monthlyRate);
    }

    public static List<AmortizationRow> schedule(double principal, double monthlyRate, double emi, int months) {
        List<AmortizationRow> rows = new ArrayList<>(months);
        double balance = principal;
        for (int m = 1; m <= months; m++) {
            double interest = balance * monthlyRate;
            double principalPart = emi - interest;
            if (m == months) {
                principalPart = balance; // absorb rounding in the last row
            }
            double closing = balance - principalPart;
            rows.add(new AmortizationRow(m, Money.round(balance), Money.round(interest + principalPart),
                    Money.round(interest), Money.round(principalPart), Money.round(Math.max(0, closing))));
            balance = closing;
        }
        return rows;
    }

    private static void requireMonths(int months) {
        if (months <= 0) {
            throw new IllegalArgumentException("Tenure must be at least one month");
        }
    }
}
