package com.truecost.rules;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * RAG over RBI rules. At startup it embeds the bundled rule summaries, plus any official RBI PDFs placed in
 * {@code truecost.rules.extra-dir}, into pgvector. Search returns passages with their source so answers can cite them.
 */
@Service
public class RuleSearchService implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(RuleSearchService.class);
    private static final int CHUNK_CHARS = 1500;
    private static final int CHUNK_OVERLAP = 200;

    private final VectorStore vectorStore;
    private final RbiRuleCorpus corpus;
    private final String extraDir;

    public RuleSearchService(VectorStore vectorStore, RbiRuleCorpus corpus,
                             @Value("${truecost.rules.extra-dir:}") String extraDir) {
        this.vectorStore = vectorStore;
        this.corpus = corpus;
        this.extraDir = extraDir;
    }

    @Override
    public void run(ApplicationArguments args) throws IOException {
        List<Document> docs = new ArrayList<>();
        for (RbiRule r : corpus.all()) {
            // stable ids: re-indexing on every start updates rows instead of duplicating them
            docs.add(new Document(uuid("rule:" + r.id()), r.asDocumentText(), Map.of(
                    "ruleId", r.id(), "title", r.title(), "source", r.source(), "kind", "summary")));
        }
        docs.addAll(officialPdfChunks());
        vectorStore.add(docs);
        log.info("Indexed {} RBI rule passages into the vector store", docs.size());
    }

    private List<Document> officialPdfChunks() throws IOException {
        if (extraDir == null || extraDir.isBlank() || !Files.isDirectory(Path.of(extraDir))) {
            return List.of();
        }
        List<Document> out = new ArrayList<>();
        try (Stream<Path> files = Files.list(Path.of(extraDir))) {
            for (Path pdf : files.filter(p -> p.toString().toLowerCase().endsWith(".pdf")).toList()) {
                try (PDDocument doc = Loader.loadPDF(pdf.toFile())) {
                    PDFTextStripper stripper = new PDFTextStripper();
                    for (int page = 1; page <= doc.getNumberOfPages(); page++) {
                        stripper.setStartPage(page);
                        stripper.setEndPage(page);
                        String text = stripper.getText(doc).strip();
                        int i = 0;
                        for (int start = 0; start < text.length(); start += CHUNK_CHARS - CHUNK_OVERLAP) {
                            String chunk = text.substring(start, Math.min(text.length(), start + CHUNK_CHARS));
                            String name = pdf.getFileName().toString();
                            out.add(new Document(uuid(name + ":" + page + ":" + i++), chunk, Map.of(
                                    "ruleId", "", "title", name + ", page " + page,
                                    "source", name + ", page " + page, "kind", "official")));
                            if (start + CHUNK_CHARS >= text.length()) {
                                break;
                            }
                        }
                    }
                }
            }
        }
        return out;
    }

    public List<RulePassage> search(String query, int topK) {
        List<Document> hits = vectorStore.similaritySearch(SearchRequest.builder().query(query).topK(topK).build());
        if (hits == null) {
            return List.of();
        }
        return hits.stream().map(d -> new RulePassage(
                String.valueOf(d.getMetadata().getOrDefault("ruleId", "")),
                String.valueOf(d.getMetadata().getOrDefault("title", "")),
                String.valueOf(d.getMetadata().getOrDefault("source", "")),
                d.getText(),
                d.getScore() == null ? 0 : d.getScore())).toList();
    }

    private static String uuid(String key) {
        return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)).toString();
    }
}
