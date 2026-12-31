package com.truecost.model;

import com.fasterxml.jackson.annotation.JsonClassDescription;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;

@JsonClassDescription("One fee or charge other than interest")
public record Charge(
        @JsonPropertyDescription("Name as written, e.g. 'Processing fee', 'Credit shield insurance'")
        String name,

        ChargeCategory category,

        @JsonPropertyDescription("Amount in rupees if the document gives a rupee figure; 0 if it only gives a percentage")
        double amount,

        @JsonPropertyDescription("Percent of the loan principal if the document expresses the charge that way; 0 otherwise")
        double percentOfPrincipal,

        ChargeTiming timing,

        @JsonPropertyDescription("True if GST (18%) is charged on top of the stated amount. False if the amount already includes GST or GST is not mentioned")
        boolean gstExtra,

        @JsonPropertyDescription("True if this charge appears in the Key Facts Statement. False if it only appears elsewhere (fine print, schedule, T&C) or there is no KFS")
        boolean disclosedInKfs,

        @JsonPropertyDescription("Short verbatim quote from the document that states this charge")
        String sourceQuote
) {
    public Charge {
        name = name == null ? "" : name;
        sourceQuote = sourceQuote == null ? "" : sourceQuote;
    }
}
