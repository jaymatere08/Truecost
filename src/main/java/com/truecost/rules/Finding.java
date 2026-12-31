package com.truecost.rules;

public record Finding(String code, Severity severity, String title, String detail, RbiRule citation) {
}
