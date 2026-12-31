package com.truecost.guard;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Removes personal identifiers before any text is sent to the LLM.
 * Runs locally with regular expressions; nothing is sent anywhere to decide what is personal.
 *
 * <p>Masks: PAN, Aadhaar, card numbers, bank/loan account numbers, IFSC, email, Indian mobile numbers,
 * and names/addresses/dates of birth that follow a label such as "Borrower Name:". A name found after a label
 * is also masked everywhere else it appears in the document.
 */
@Component
public class PiiMasker {

    public record MaskResult(String text, Map<String, Integer> counts) {
        public int total() {
            return counts.values().stream().mapToInt(Integer::intValue).sum();
        }
    }

    private static final String TITLE = "(?:(?:Mr|Mrs|Ms|Dr|Shri|Smt|Kumari)\\.?\\s+)?";
    private static final Pattern LABELLED_NAME = Pattern.compile(
            "(?im)\\b((?:borrower|co-borrower|applicant|co-applicant|customer|guarantor|card ?holder|account holder|nominee)"
                    + "(?:'s)?(?:\\s+full)?(?:\\s+name)?|name of (?:the )?(?:borrower|applicant|customer))\\s*[:\\-]\\s*"
                    + TITLE + "([A-Z][A-Za-z.'-]+(?: [A-Z][A-Za-z.'-]+){0,3})(?![A-Za-z]*\\s*:)");
    private static final Pattern LABELLED_ADDRESS = Pattern.compile(
            "(?im)\\b((?:residential |permanent |communication |current )?address)\\s*[:\\-][ \\t]*([^\\n]+)");
    private static final Pattern LABELLED_DOB = Pattern.compile(
            "(?im)\\b(date of birth|d\\.?o\\.?b\\.?)\\s*[:\\-][ \\t]*([0-9]{1,2}[\\-/. ][0-9A-Za-z]{1,9}[\\-/. ][0-9]{2,4})");
    private static final Pattern LABELLED_ACCOUNT = Pattern.compile(
            "(?i)\\b((?:loan |bank |savings |current )?(?:a/c|account|acct|application|agreement|customer id|card)"
                    + "(?:\\s*(?:no\\.?|number|#|id))?)\\s*[:\\-]?\\s*((?=[A-Z0-9\\-/]*[0-9]{4})[A-Z0-9][A-Z0-9\\-/]{5,30})");

    private static final Pattern PAN = Pattern.compile("\\b[A-Z]{5}[0-9]{4}[A-Z]\\b");
    private static final Pattern AADHAAR = Pattern.compile("\\b[2-9][0-9]{3}[ \\-]?[0-9]{4}[ \\-]?[0-9]{4}\\b");
    private static final Pattern CARD = Pattern.compile("\\b(?:[0-9]{4}[ \\-]?){3}[0-9]{1,7}\\b");
    private static final Pattern IFSC = Pattern.compile("\\b[A-Z]{4}0[A-Z0-9]{6}\\b");
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern PHONE = Pattern.compile("(?<![0-9])(?:\\+91[\\-\\s]?|0)?[6-9][0-9]{4}[\\-\\s]?[0-9]{5}(?![0-9])");
    private static final Pattern LONG_DIGITS = Pattern.compile("(?<![0-9,.])[0-9]{9,18}(?![0-9,.])");

    public MaskResult mask(String input) {
        if (input == null || input.isBlank()) {
            return new MaskResult(input == null ? "" : input, Map.of());
        }
        Map<String, Integer> counts = new LinkedHashMap<>();
        String text = input;

        // Labelled names first, then every other occurrence of the same name
        Set<String> names = new LinkedHashSet<>();
        Matcher nm = LABELLED_NAME.matcher(text);
        while (nm.find()) {
            String name = nm.group(2).trim();
            if (name.length() > 2) {
                names.add(name);
            }
        }
        for (String name : names) {
            Pattern p = Pattern.compile("\\b" + Pattern.quote(name) + "\\b");
            text = replace(text, p, m -> "[NAME]", "name", counts);
            for (String part : name.split("\\s+")) {
                // surname or first name used alone later in the document, e.g. "Mr. Sharma"
                if (part.length() > 3 && Character.isUpperCase(part.charAt(0))) {
                    text = replace(text, Pattern.compile(
                            "(?<=(?:Mr|Mrs|Ms|Dr|Shri|Smt)\\.?\\s)" + Pattern.quote(part) + "\\b"), m -> "[NAME]", "name", counts);
                }
            }
        }
        text = replace(text, LABELLED_ADDRESS, m -> m.group(1) + ": [ADDRESS]", "address", counts);
        text = replace(text, LABELLED_DOB, m -> m.group(1) + ": [DOB]", "date_of_birth", counts);
        text = replace(text, EMAIL, m -> "[EMAIL]", "email", counts);
        text = replace(text, PAN, m -> "[PAN]", "pan", counts);
        text = replace(text, CARD, m -> "[CARD]", "card_number", counts);
        text = replace(text, LABELLED_ACCOUNT, m -> m.group(1) + ": [ACCOUNT]", "account_number", counts);
        text = replace(text, AADHAAR, m -> "[AADHAAR]", "aadhaar", counts);
        text = replace(text, IFSC, m -> "[IFSC]", "ifsc", counts);
        text = replace(text, PHONE, m -> "[PHONE]", "phone", counts);
        text = replace(text, LONG_DIGITS, m -> "[NUMBER]", "long_number", counts);
        return new MaskResult(text, Map.copyOf(counts));
    }

    private interface Replacer {
        String apply(Matcher m);
    }

    private static String replace(String text, Pattern p, Replacer r, String key, Map<String, Integer> counts) {
        Matcher m = p.matcher(text);
        StringBuilder sb = new StringBuilder();
        int n = 0;
        while (m.find()) {
            m.appendReplacement(sb, Matcher.quoteReplacement(r.apply(m)));
            n++;
        }
        m.appendTail(sb);
        if (n > 0) {
            counts.merge(key, n, Integer::sum);
        }
        return sb.toString();
    }
}
