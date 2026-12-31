package com.truecost.rules;

import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Loads the bundled RBI rule summaries from classpath:rbi/*.md.
 * Each rule is a "## ID | Title" section followed by "Source:" and "Applies to:" lines and the rule text.
 */
@Component
public class RbiRuleCorpus {

    private static final Pattern HEADING = Pattern.compile("^## ([A-Z]+-\\d+) \\| (.+)$");

    private final Map<String, RbiRule> rules = new LinkedHashMap<>();

    public RbiRuleCorpus() throws IOException {
        Resource[] resources = new PathMatchingResourcePatternResolver().getResources("classpath:rbi/*.md");
        for (Resource r : resources) {
            try (InputStream in = r.getInputStream()) {
                parse(new String(in.readAllBytes(), StandardCharsets.UTF_8)).forEach(rule -> rules.put(rule.id(), rule));
            }
        }
        if (rules.isEmpty()) {
            throw new IllegalStateException("No RBI rules found on the classpath under rbi/");
        }
    }

    static List<RbiRule> parse(String markdown) {
        List<RbiRule> out = new ArrayList<>();
        String id = null;
        String title = null;
        String source = "";
        String applies = "";
        StringBuilder body = new StringBuilder();
        boolean inComment = false;
        for (String line : markdown.split("\\R")) {
            if (line.strip().startsWith("<!--")) {
                inComment = true;
            }
            if (inComment) {
                inComment = !line.contains("-->");
                continue;
            }
            Matcher m = HEADING.matcher(line);
            if (m.matches()) {
                if (id != null) {
                    out.add(new RbiRule(id, title, source, applies, body.toString().strip()));
                }
                id = m.group(1);
                title = m.group(2).strip();
                source = "";
                applies = "";
                body.setLength(0);
            } else if (id != null && line.startsWith("Source:")) {
                source = line.substring("Source:".length()).strip();
            } else if (id != null && line.startsWith("Applies to:")) {
                applies = line.substring("Applies to:".length()).strip();
            } else if (id != null && !line.startsWith("# ")) {
                body.append(line).append('\n');
            }
        }
        if (id != null) {
            out.add(new RbiRule(id, title, source, applies, body.toString().strip()));
        }
        return out;
    }

    public RbiRule get(String id) {
        RbiRule rule = rules.get(id);
        if (rule == null) {
            throw new NoSuchElementException("Unknown rule " + id);
        }
        return rule;
    }

    public Collection<RbiRule> all() {
        return rules.values();
    }
}
