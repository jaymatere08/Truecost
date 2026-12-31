package com.truecost.model;

import com.fasterxml.jackson.annotation.JsonClassDescription;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;

import java.util.List;

/**
 * Everything the calculators and compliance checks need, extracted from one document.
 * The LLM fills this through structured output; it never does the maths itself.
 * Numbers that the document does not state are 0 (and the matching *Present flag is false).
 */
@JsonClassDescription("Structured facts extracted from an Indian loan agreement, KFS or credit card MITC")
public record LoanTerms(
        @JsonPropertyDescription("Lender or card issuer name as written in the document")
        String lenderName,

        ProductType productType,

        @JsonPropertyDescription("True if the loan is sourced or serviced through a mobile app / digital lending platform or a lending service provider (LSP)")
        boolean digitalLending,

        @JsonPropertyDescription("Sanctioned loan amount in rupees, before any deduction. For a 0% EMI purchase use the product price financed. 0 for a credit card")
        double principal,

        @JsonPropertyDescription("Interest rate as advertised/stated in the document, in percent, for the period given in ratePeriod")
        double statedRatePercent,

        RatePeriod ratePeriod,

        InterestMethod interestMethod,

        RateType rateType,

        @JsonPropertyDescription("Loan tenure in months. 0 for a credit card")
        int tenureMonths,

        @JsonPropertyDescription("Monthly instalment stated in the document, in rupees; 0 if not stated")
        double statedEmi,

        @JsonPropertyDescription("True if the document states an APR / Annual Percentage Rate / all-inclusive cost figure")
        boolean statedAprPresent,

        @JsonPropertyDescription("The APR stated by the lender, percent per annum; 0 if absent")
        double statedAprPercent,

        @JsonPropertyDescription("True if the document contains (or is) a Key Facts Statement / KFS")
        boolean kfsPresent,

        @JsonPropertyDescription("True if the document grants a cooling-off / look-up period to exit the loan")
        boolean coolingOffPresent,

        @JsonPropertyDescription("Length of the cooling-off / look-up period in days; 0 if absent")
        int coolingOffDays,

        @JsonPropertyDescription("Foreclosure / prepayment charge as percent of the outstanding principal; 0 if none")
        double foreclosureChargePercent,

        @JsonPropertyDescription("True if the document says GST is added on top of the foreclosure charge")
        boolean foreclosureGstExtra,

        @JsonPropertyDescription("Months after disbursal during which foreclosure is not allowed; 0 if none")
        int foreclosureLockInMonths,

        @JsonPropertyDescription("Late payment / penalty clause, quoted or closely paraphrased; empty if none")
        String penaltyClause,

        @JsonPropertyDescription("True if the penalty is levied as extra interest added to the rate, or is capitalised / compounded into the loan, rather than a flat penal charge")
        boolean penalInterestCapitalised,

        @JsonPropertyDescription("True if the document markets the product as 0% interest, zero-cost or no-cost EMI")
        boolean zeroCostEmiClaim,

        @JsonPropertyDescription("Every fee, charge, premium or cost other than interest")
        List<Charge> charges
) {
    public LoanTerms {
        charges = charges == null ? List.of() : List.copyOf(charges);
        lenderName = lenderName == null ? "" : lenderName;
        penaltyClause = penaltyClause == null ? "" : penaltyClause;
    }

    /** Nominal annual rate in percent, whatever period the document used. */
    public double annualRatePercent() {
        return ratePeriod == RatePeriod.MONTHLY ? statedRatePercent * 12 : statedRatePercent;
    }

    public LoanTerms withCharges(List<Charge> newCharges) {
        return new LoanTerms(lenderName, productType, digitalLending, principal, statedRatePercent, ratePeriod,
                interestMethod, rateType, tenureMonths, statedEmi, statedAprPresent, statedAprPercent, kfsPresent,
                coolingOffPresent, coolingOffDays, foreclosureChargePercent, foreclosureGstExtra,
                foreclosureLockInMonths, penaltyClause, penalInterestCapitalised, zeroCostEmiClaim, newCharges);
    }

    public LoanTerms withRateAndTenure(double annualRatePercent, int months) {
        return new LoanTerms(lenderName, productType, digitalLending, principal, annualRatePercent, RatePeriod.ANNUAL,
                interestMethod, rateType, months, 0, statedAprPresent, statedAprPercent, kfsPresent,
                coolingOffPresent, coolingOffDays, foreclosureChargePercent, foreclosureGstExtra,
                foreclosureLockInMonths, penaltyClause, penalInterestCapitalised, zeroCostEmiClaim, charges);
    }
}
