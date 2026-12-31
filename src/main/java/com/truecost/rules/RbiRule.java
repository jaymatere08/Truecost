package com.truecost.rules;

/** One rule from the bundled RBI corpus. {@code source} names the circular, its reference number and date. */
public record RbiRule(String id, String title, String source, String appliesTo, String text) {

    public String asDocumentText() {
        return id + " | " + title + "\nSource: " + source + "\nApplies to: " + appliesTo + "\n" + text;
    }
}
