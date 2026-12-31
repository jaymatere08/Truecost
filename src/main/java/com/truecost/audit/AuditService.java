package com.truecost.audit;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.truecost.calc.CostBreakdown;
import com.truecost.calc.LoanCostEngine;
import com.truecost.guard.AdviceGuard;
import com.truecost.guard.PiiMasker;
import com.truecost.ingest.DocumentTextExtractor;
import com.truecost.ingest.DocumentTextExtractor.ExtractedDocument;
import com.truecost.llm.Explainer;
import com.truecost.llm.TermsExtractor;
import com.truecost.model.LoanTerms;
import com.truecost.rules.ComplianceChecker;
import com.truecost.rules.Finding;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

/**
 * The audit pipeline: read document -> mask PII -> LLM extraction (structured) -> deterministic cost engine
 * -> deterministic RBI checks -> explanation. Only masked text and the report are stored.
 */
@Service
public class AuditService {

    private final DocumentTextExtractor documents;
    private final PiiMasker masker;
    private final TermsExtractor extractor;
    private final ComplianceChecker checker;
    private final Explainer explainer;
    private final AuditRepository repository;
    private final ObjectMapper mapper;

    public AuditService(DocumentTextExtractor documents, PiiMasker masker, TermsExtractor extractor,
                        ComplianceChecker checker, Explainer explainer, AuditRepository repository, ObjectMapper mapper) {
        this.documents = documents;
        this.masker = masker;
        this.extractor = extractor;
        this.checker = checker;
        this.explainer = explainer;
        this.repository = repository;
        this.mapper = mapper;
    }

    public AuditReport auditDocument(byte[] bytes, String fileName, String contentType) throws IOException {
        ExtractedDocument doc = documents.extract(bytes, fileName, contentType);
        List<String> warnings = new ArrayList<>();
        String raw = doc.text();
        if (doc.needsVision()) {
            raw = extractor.transcribe(doc.images());
            warnings.add("This looked like a scanned document or photo, so the page images were sent to Claude for "
                    + "transcription. Claude was told to replace personal details while transcribing, and the local "
                    + "masker then ran on its output, but the images themselves did leave this machine.");
            if (doc.pages() > doc.images().size()) {
                warnings.add("Only the first " + doc.images().size() + " of " + doc.pages() + " pages were read.");
            }
        }
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("No text could be read from the document.");
        }
        PiiMasker.MaskResult masked = masker.mask(raw);
        LoanTerms terms = extractor.extract(masked.text());
        return analyseAndSave(terms, fileName, masked.text(), masked.counts(), warnings, true);
    }

    /** Audit terms supplied directly (no extraction). Useful for evals and for checking an offer by hand. */
    public AuditReport auditTerms(LoanTerms terms, String name, boolean explain) {
        return analyseAndSave(terms, name, null, Map.of(), new ArrayList<>(), explain);
    }

    private AuditReport analyseAndSave(LoanTerms terms, String fileName, String maskedText,
                                       Map<String, Integer> maskCounts, List<String> warnings, boolean explain) {
        CostBreakdown breakdown = LoanCostEngine.analyse(terms);
        List<Finding> findings = checker.check(terms, breakdown);
        String explanation = explain ? explainer.explain(breakdown, findings) : null;
        if (explain && explanation == null) {
            warnings.add("The plain-language explanation is unavailable; the numbers and findings above are computed "
                    + "without the LLM and are unaffected.");
        }
        AuditReport report = new AuditReport(UUID.randomUUID(), fileName, Instant.now(), terms, breakdown, findings,
                Explainer.headline(breakdown), explanation, maskCounts, List.copyOf(warnings), AdviceGuard.DISCLAIMER);
        try {
            repository.save(new AuditRecord(report.id(), report.createdAt(), fileName, maskedText,
                    mapper.writeValueAsString(report)));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
        return report;
    }

    public AuditReport get(UUID id) {
        AuditRecord rec = repository.findById(id).orElseThrow(() -> new NoSuchElementException("No audit " + id));
        try {
            return mapper.readValue(rec.getReportJson(), AuditReport.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Stored report is unreadable", e);
        }
    }
}
