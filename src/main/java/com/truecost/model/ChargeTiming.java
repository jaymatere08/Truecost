package com.truecost.model;

/**
 * How a charge hits the borrower's cash flow, which decides how it enters the APR.
 * UPFRONT_DEDUCTED: taken out of the disbursed amount.
 * UPFRONT_FINANCED: added to the loan and repaid with interest through the EMI (typical for bundled insurance).
 * UPFRONT_PAID: paid separately by the borrower at the start.
 * MONTHLY / ANNUAL: recurring.
 * CONTINGENT: only on an event (late payment, bounce, foreclosure); not part of the base APR.
 */
public enum ChargeTiming { UPFRONT_DEDUCTED, UPFRONT_FINANCED, UPFRONT_PAID, MONTHLY, ANNUAL, CONTINGENT }
