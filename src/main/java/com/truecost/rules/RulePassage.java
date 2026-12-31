package com.truecost.rules;

/** A retrieved passage with its citation. {@code ruleId} is empty for passages from official PDFs. */
public record RulePassage(String ruleId, String title, String source, String text, double score) {
}
