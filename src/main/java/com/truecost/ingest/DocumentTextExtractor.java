package com.truecost.ingest;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Reads an uploaded document. Digital PDFs and text files give text directly.
 * Scanned PDFs (little or no text layer) and photos are returned as page images for multimodal transcription.
 */
@Component
public class DocumentTextExtractor {

    /** Below this many characters per page, a PDF is treated as scanned. */
    static final int MIN_CHARS_PER_PAGE = 80;
    static final int MAX_VISION_PAGES = 15;
    static final float RENDER_DPI = 150f;

    public record PageImage(byte[] bytes, String mediaType) {
    }

    public record ExtractedDocument(String text, List<PageImage> images, int pages, boolean needsVision) {
    }

    public ExtractedDocument extract(byte[] bytes, String fileName, String contentType) throws IOException {
        String name = fileName == null ? "" : fileName.toLowerCase(Locale.ROOT);
        String type = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);

        if (name.endsWith(".pdf") || type.equals("application/pdf")) {
            return fromPdf(bytes);
        }
        if (type.startsWith("image/") || name.matches(".*\\.(png|jpe?g|webp|gif)$")) {
            String media = type.startsWith("image/") ? type : guessImageType(name);
            if (media.equals("image/jpg")) {
                media = "image/jpeg";
            }
            return new ExtractedDocument("", List.of(new PageImage(bytes, media)), 1, true);
        }
        if (type.startsWith("text/") || name.endsWith(".txt") || name.endsWith(".md")) {
            return new ExtractedDocument(new String(bytes, StandardCharsets.UTF_8), List.of(), 1, false);
        }
        throw new IllegalArgumentException("Unsupported file type. Upload a PDF, an image (PNG/JPEG/WebP) or a .txt file.");
    }

    private ExtractedDocument fromPdf(byte[] bytes) throws IOException {
        try (PDDocument doc = Loader.loadPDF(bytes)) {
            int pages = doc.getNumberOfPages();
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            String text = stripper.getText(doc);
            if (text.strip().length() >= (long) MIN_CHARS_PER_PAGE * Math.max(1, pages) / 2) {
                return new ExtractedDocument(text, List.of(), pages, false);
            }
            PDFRenderer renderer = new PDFRenderer(doc);
            List<PageImage> images = new ArrayList<>();
            for (int i = 0; i < Math.min(pages, MAX_VISION_PAGES); i++) {
                BufferedImage img = renderer.renderImageWithDPI(i, RENDER_DPI, ImageType.GRAY);
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                ImageIO.write(img, "png", out);
                images.add(new PageImage(out.toByteArray(), "image/png"));
            }
            return new ExtractedDocument(text, images, pages, true);
        }
    }

    private static String guessImageType(String name) {
        if (name.endsWith(".png")) {
            return "image/png";
        }
        if (name.endsWith(".webp")) {
            return "image/webp";
        }
        if (name.endsWith(".gif")) {
            return "image/gif";
        }
        return "image/jpeg";
    }
}
