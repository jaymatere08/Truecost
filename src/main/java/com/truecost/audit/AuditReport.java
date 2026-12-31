package com.truecost.audit;

import com.truecost.calc.CostBreakdown;
import com.truecost.model.LoanTerms;
import com.truecost.rules.Finding;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record AuditReport(
        UUID id,
        String fileName,
        Instant createdAt,
        LoanTerms terms,
        CostBreakdown breakdown,
        List<Finding> findings,
        String headline,
        String explanation,
        Map<String, Integer> maskedIdentifiers,
        List<String> warnings,
        String disclaimer
) {
}
