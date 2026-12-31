package com.truecost.calc;

public record AmortizationRow(int month, double openingBalance, double instalment, double interest,
                              double principal, double closingBalance) {
}
