package com.truecost.eval;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.truecost.model.LoanTerms;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

/** One eval document: its text, hand-written ground-truth terms, and independently computed expected values. */
public record EvalCase(String id, LoanTerms terms, Expected expected, List<String> expectedFindings) {

    public record Expected(double trueAprPercent, double effectiveAnnualPercent, double extraCost, Double emi,
                           Double netDisbursed, Double totalPaid) {
    }

    public static final Path DIR = Path.of("eval", "cases");
    static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    public String documentText() throws IOException {
        return Files.readString(DIR.resolve(id + ".txt"));
    }

    public static List<EvalCase> all() throws IOException {
        try (Stream<Path> files = Files.list(DIR)) {
            return files.filter(p -> p.toString().endsWith(".expected.json")).sorted().map(p -> {
                try {
                    return MAPPER.readValue(p.toFile(), EvalCase.class);
                } catch (IOException e) {
                    throw new IllegalStateException("Bad eval file " + p, e);
                }
            }).toList();
        }
    }
}
