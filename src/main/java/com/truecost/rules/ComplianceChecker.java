package com.truecost.rules;

import com.truecost.calc.CostBreakdown;
import com.truecost.calc.LoanCostEngine;
import com.truecost.model.Charge;
import com.truecost.model.ChargeCategory;
import com.truecost.model.ChargeTiming;
import com.truecost.model.LoanTerms;
import com.truecost.model.ProductType;
import com.truecost.model.RateType;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Deterministic checks of the extracted terms against the RBI rule corpus.
 * The LLM never decides whether a rule is broken: it only extracts facts, and this class applies the rules.
 * Every finding carries the rule it is based on, so the citation is exact.
 */
@Component
public class ComplianceChecker {

    /** Stated APR may differ from ours by rounding; beyond this many percentage points we flag it. */
    static final double APR_TOLERANCE_PP = 0.25;

    private static final Set<ProductType> INDIVIDUAL_NON_BUSINESS = EnumSet.of(ProductType.PERSONAL_LOAN,
            ProductType.HOME_LOAN, ProductType.VEHICLE_LOAN, ProductType.EDUCATION_LOAN,
            ProductType.CONSUMER_DURABLE_LOAN, ProductType.GOLD_LOAN);

    private final RbiRuleCorpus corpus;

    public ComplianceChecker(RbiRuleCorpus corpus) {
        this.corpus = corpus;
    }

    public List<Finding> check(LoanTerms t, CostBreakdown b) {
        List<Finding> f = new ArrayList<>();
        if (b.revolving()) {
            checkCard(t, b, f);
            return f;
        }

        if (!t.kfsPresent()) {
            f.add(finding("KFS_MISSING", Severity.VIOLATION, "No Key Facts Statement",
                    "The document has no Key Facts Statement. Lenders must give a KFS, with the APR and all charges, "
                            + "before the loan agreement is signed.", "KFS-1"));
        } else if (!t.statedAprPresent()) {
            f.add(finding("APR_NOT_STATED", Severity.VIOLATION, "KFS does not state the APR",
                    String.format("The KFS gives an interest rate of %.2f%% but no Annual Percentage Rate. "
                            + "TrueCost computes the APR as %.2f%%.", b.advertisedAnnualRatePercent(), b.trueAprPercent()),
                    "KFS-2"));
        }

        if (t.statedAprPresent() && b.trueAprPercent() - t.statedAprPercent() > APR_TOLERANCE_PP) {
            boolean thirdParty = t.charges().stream().anyMatch(c -> c.category() == ChargeCategory.INSURANCE
                    && c.timing() != ChargeTiming.CONTINGENT);
            f.add(finding("APR_UNDERSTATED", Severity.VIOLATION, "Stated APR is lower than the real cost",
                    String.format("The lender states an APR of %.2f%%, but the cash flows in this document give %.2f%%%s.",
                            t.statedAprPercent(), b.trueAprPercent(),
                            thirdParty ? ", probably because the insurance premium was left out of the APR" : ""),
                    thirdParty ? "KFS-3" : "KFS-2"));
        } else if (t.statedAprPresent() && t.statedAprPercent() - b.trueAprPercent() > APR_TOLERANCE_PP) {
            f.add(finding("APR_HIGHER_THAN_COMPUTED", Severity.INFO, "Stated APR is higher than TrueCost's figure",
                    String.format("The lender states %.2f%% and TrueCost computes %.2f%%. The lender may be counting a "
                            + "charge that was not found in the document; check the schedule of charges.",
                            t.statedAprPercent(), b.trueAprPercent()), "KFS-2"));
        }

        if (t.kfsPresent()) {
            List<String> hidden = t.charges().stream()
                    .filter(c -> !c.disclosedInKfs() && c.timing() != ChargeTiming.CONTINGENT)
                    .map(Charge::name).toList();
            if (!hidden.isEmpty()) {
                f.add(finding("CHARGE_OUTSIDE_KFS", Severity.VIOLATION, "Charges missing from the KFS",
                        "These charges appear in the document but not in its Key Facts Statement: "
                                + String.join(", ", hidden) + ". Charges not in the KFS cannot be levied without "
                                + "your explicit consent.", "KFS-4"));
            }
        }

        if (t.digitalLending()) {
            int minDays = 3; // every loan we analyse has a tenor of at least one month, so the 3-day minimum applies
            if (!t.coolingOffPresent()) {
                f.add(finding("COOLING_OFF_MISSING", Severity.VIOLATION, "No cooling-off period",
                        "This is a digital loan but the document gives no cooling-off / look-up period in which you can "
                                + "exit by repaying the principal and proportionate APR without penalty.", "DL-2"));
            } else if (t.coolingOffDays() < minDays) {
                f.add(finding("COOLING_OFF_TOO_SHORT", Severity.VIOLATION, "Cooling-off period too short",
                        String.format("The cooling-off period is %d day(s). For a loan of seven days or longer it must be "
                                + "at least %d days.", t.coolingOffDays(), minDays), "DL-2"));
            }
            t.charges().stream()
                    .filter(c -> c.category() == ChargeCategory.PLATFORM_OR_CONVENIENCE_FEE)
                    .findFirst()
                    .ifPresent(c -> f.add(finding("LSP_FEE_ON_BORROWER", Severity.WARNING,
                            "Platform or convenience fee charged to you",
                            "'" + c.name() + "' looks like a fee for the app or lending service provider. Such fees "
                                    + "should be paid by the lender, and any fee you pay must be in the KFS and the APR.",
                            "DL-3")));
        }

        if (t.foreclosureChargePercent() > 0 && t.rateType() == RateType.FLOATING
                && INDIVIDUAL_NON_BUSINESS.contains(t.productType())) {
            f.add(finding("FORECLOSURE_ON_FLOATING", Severity.VIOLATION, "Foreclosure charge on a floating-rate loan",
                    String.format("The document charges %.2f%% for foreclosure on a floating-rate %s. Lenders may not "
                                    + "levy foreclosure or prepayment charges on floating-rate term loans to individuals "
                                    + "for non-business purposes.", t.foreclosureChargePercent(),
                            t.productType().name().toLowerCase().replace('_', ' ')), "FC-1"));
        }

        if (t.penalInterestCapitalised()) {
            f.add(finding("PENAL_INTEREST", Severity.VIOLATION, "Penalty charged as interest or compounded",
                    "The penalty clause adds interest to the loan rate or compounds the penalty"
                            + (t.penaltyClause().isBlank() ? "" : " (\"" + abbreviate(t.penaltyClause()) + "\")")
                            + ". Penalties must be flat penal charges, not added to the rate and not capitalised.",
                    "PC-1"));
        }

        if (t.zeroCostEmiClaim() && b.trueAprPercent() > 0.1) {
            f.add(finding("ZERO_COST_NOT_ZERO", Severity.WARNING, "\"No-cost\" EMI that costs money",
                    String.format("The offer is marketed as zero-cost, but the fees give it an APR of %.2f%% "
                            + "(₹%,.0f in extra cost).", b.trueAprPercent(), b.extraCost()), "ZE-1"));
        }

        t.charges().stream()
                .filter(c -> c.category() == ChargeCategory.INSURANCE && c.timing() == ChargeTiming.UPFRONT_FINANCED)
                .findFirst()
                .ifPresent(c -> f.add(finding("INSURANCE_FINANCED", Severity.INFO, "Insurance is bundled into the loan",
                        String.format("'%s' (₹%,.0f) is added to the loan, so you pay interest on it too. It must be counted "
                                + "in the APR. Ask whether it is optional.", c.name(),
                                LoanCostEngine.chargeAmount(c, t.principal())), "KFS-3")));

        if (Math.abs(b.emi() - b.computedEmi()) > 0.5) {
            f.add(new Finding("EMI_MISMATCH", Severity.WARNING, "EMI does not match the stated rate",
                    String.format("The stated EMI is ₹%,.2f but the stated rate and charges give ₹%,.2f. The real rate "
                            + "is different from the one advertised.", b.emi(), b.computedEmi()), null));
        }
        return f;
    }

    private void checkCard(LoanTerms t, CostBreakdown b, List<Finding> f) {
        if (t.penalInterestCapitalised()) {
            f.add(finding("CARD_CHARGES_CAPITALISED", Severity.VIOLATION, "Charges are compounded",
                    "The terms compound unpaid charges or taxes into the balance that earns interest. "
                            + "Card issuers may not capitalise unpaid charges, levies or taxes.", "CC-2"));
        }
        if (t.zeroCostEmiClaim()) {
            boolean hasFee = t.charges().stream().anyMatch(c -> c.category() == ChargeCategory.PROCESSING_FEE);
            if (hasFee) {
                f.add(finding("ZERO_COST_NOT_ZERO", Severity.WARNING, "\"No-cost\" EMI with a processing fee",
                        "The card offers zero-cost EMI but charges a processing fee, so the conversion is not free.",
                        "ZE-1"));
            }
        }
        f.add(finding("CARD_REVOLVING_RATE", Severity.INFO, "Cost of carrying a balance",
                String.format("Interest of %.2f%% a month is %.2f%% a year, or %.2f%% compounded. Paying only the "
                        + "minimum amount due keeps this rate running on the rest.", b.advertisedAnnualRatePercent() / 12,
                        b.trueAprPercent(), b.effectiveAnnualPercent()), "CC-2"));
    }

    private Finding finding(String code, Severity s, String title, String detail, String ruleId) {
        return new Finding(code, s, title, detail, corpus.get(ruleId));
    }

    private static String abbreviate(String s) {
        String clean = s.strip().replaceAll("\\s+", " ");
        return clean.length() > 160 ? clean.substring(0, 157) + "..." : clean;
    }
}
