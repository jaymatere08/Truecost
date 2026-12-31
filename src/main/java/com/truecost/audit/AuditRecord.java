package com.truecost.audit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** Stores only masked text and the computed report; the original upload is never persisted. */
@Entity
@Table(name = "audit")
public class AuditRecord {

    @Id
    private UUID id;

    @Column(nullable = false)
    private Instant createdAt;

    private String fileName;

    @Column(columnDefinition = "text")
    private String maskedText;

    @Column(columnDefinition = "text", nullable = false)
    private String reportJson;

    protected AuditRecord() {
    }

    public AuditRecord(UUID id, Instant createdAt, String fileName, String maskedText, String reportJson) {
        this.id = id;
        this.createdAt = createdAt;
        this.fileName = fileName;
        this.maskedText = maskedText;
        this.reportJson = reportJson;
    }

    public UUID getId() {
        return id;
    }

    public String getMaskedText() {
        return maskedText;
    }

    public String getReportJson() {
        return reportJson;
    }
}
