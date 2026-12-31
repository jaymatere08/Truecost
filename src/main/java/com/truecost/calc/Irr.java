package com.truecost.calc;

/**
 * Internal rate of return for evenly spaced cash flows (here: monthly).
 * Newton's method with a bisection fallback, so it never silently diverges.
 */
public final class Irr {

    private static final double TOLERANCE = 1e-12;
    private static final int MAX_ITERATIONS = 500;

    private Irr() {
    }

    /** Net present value of cash flows cf[0..n] at periodic rate r. */
    public static double npv(double[] cf, double r) {
        double total = 0;
        double discount = 1;
        for (double c : cf) {
            total += c / discount;
            discount *= (1 + r);
        }
        return total;
    }

    private static double dNpv(double[] cf, double r) {
        double total = 0;
        for (int t = 1; t < cf.length; t++) {
            total -= t * cf[t] / Math.pow(1 + r, t + 1);
        }
        return total;
    }

    /**
     * Periodic rate r with NPV(cf, r) = 0. Expects a conventional loan profile:
     * cf[0] positive (money received), later flows mostly negative.
     *
     * @throws IllegalArgumentException if no sign change exists (no IRR)
     */
    public static double solve(double[] cf) {
        // Newton from a sensible starting point
        double r = 0.01;
        for (int i = 0; i < 50; i++) {
            double f = npv(cf, r);
            double d = dNpv(cf, r);
            if (d == 0 || Double.isNaN(f)) {
                break;
            }
            double next = r - f / d;
            if (next <= -0.999 || Double.isNaN(next) || Double.isInfinite(next)) {
                break;
            }
            if (Math.abs(next - r) < TOLERANCE) {
                return next;
            }
            r = next;
        }
        return bisect(cf);
    }

    private static double bisect(double[] cf) {
        double lo = -0.99;
        double hi = 1.0;
        double fLo = npv(cf, lo);
        double fHi = npv(cf, hi);
        while (Math.signum(fLo) == Math.signum(fHi) && hi < 1e6) {
            hi *= 2;
            fHi = npv(cf, hi);
        }
        if (Math.signum(fLo) == Math.signum(fHi)) {
            throw new IllegalArgumentException("Cash flows have no internal rate of return");
        }
        for (int i = 0; i < MAX_ITERATIONS; i++) {
            double mid = (lo + hi) / 2;
            double fMid = npv(cf, mid);
            if (Math.abs(fMid) < 1e-9 || (hi - lo) / 2 < TOLERANCE) {
                return mid;
            }
            if (Math.signum(fMid) == Math.signum(fLo)) {
                lo = mid;
                fLo = fMid;
            } else {
                hi = mid;
            }
        }
        return (lo + hi) / 2;
    }
}
