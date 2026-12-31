package com.truecost.calc;

import java.math.BigDecimal;
import java.math.RoundingMode;

public final class Money {
    public static final double GST_RATE = 0.18;

    private Money() {
    }

    public static double round(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    public static double roundPercent(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }
}
