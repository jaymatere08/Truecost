package com.truecost.web;

import com.truecost.audit.AuditReport;
import com.truecost.audit.AuditService;
import com.truecost.calc.ForeclosureCalculator;
import com.truecost.model.LoanTerms;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.UUID;

@RestController
@RequestMapping("/api/audits")
public class AuditController {

    private final AuditService audits;

    public AuditController(AuditService audits) {
        this.audits = audits;
    }

    /** Upload a loan agreement, KFS or MITC (PDF, image or text) and get the full audit. */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public AuditReport upload(@RequestPart("file") MultipartFile file) throws IOException {
        if (file.isEmpty()) {
            throw new IllegalArgumentException("The uploaded file is empty");
        }
        return audits.auditDocument(file.getBytes(), file.getOriginalFilename(), file.getContentType());
    }

    /** Audit terms given as JSON, without the LLM extraction step. */
    @PostMapping(path = "/terms", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AuditReport fromTerms(@RequestBody LoanTerms terms,
                                 @RequestParam(defaultValue = "manual entry") String name,
                                 @RequestParam(defaultValue = "false") boolean explain) {
        return audits.auditTerms(terms, name, explain);
    }

    @GetMapping("/{id}")
    public AuditReport get(@PathVariable UUID id) {
        return audits.get(id);
    }

    @GetMapping("/{id}/foreclosure")
    public ForeclosureCalculator.ForeclosureResult foreclosure(@PathVariable UUID id, @RequestParam int monthsPaid) {
        return ForeclosureCalculator.calculate(audits.get(id).terms(), monthsPaid);
    }
}
