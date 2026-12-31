package com.truecost.calc;

/** One reason the true cost is higher than the advertised interest suggests. */
public record CostItem(String name, double amount, String explanation) {
}
