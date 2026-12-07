package com.resumeanalyser.backend.service;

import java.io.IOException;
import java.io.Writer;
import java.util.Optional;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.text.PDFTextStripper;

/** Local extraction only: never writes CV text to disk or logs. */
final class PdfCvTextExtractor {
    private static final int MAX_PAGES = 50;
    private static final int MAX_TEXT_CHARS = 100_000;

    static Optional<String> read(byte[] pdf) {
        try (var document = Loader.loadPDF(pdf)) {
            if (!document.getCurrentAccessPermission().canExtractContent()) throw new GeminiCvClient.Failure("CV_PDF_RESTRICTED");
            if (document.getNumberOfPages() == 0) throw new GeminiCvClient.Failure("CV_FILE_INVALID");
            if (document.getNumberOfPages() > MAX_PAGES) throw new GeminiCvClient.Failure("CV_TOO_MANY_PAGES");
            var stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            StringBuilder result = new StringBuilder();
            for (int page = 1; page <= document.getNumberOfPages(); page++) {
                stripper.setStartPage(page); stripper.setEndPage(page);
                BoundedText output = new BoundedText(MAX_TEXT_CHARS - result.length());
                stripper.writeText(document, output);
                String text = output.value().replace('\u00a0', ' ')
                        .replaceAll("[\\p{Cc}&&[^\\r\\n\\t]]", "")
                        .replaceAll("[ \\t]+", " ").replaceAll("\\R{3,}", "\n\n").strip();
                // Require readable text on every page: mixed scanned/text PDFs must not lose a page.
                long readable = text.codePoints().filter(Character::isLetterOrDigit).count();
                if (readable < 40 || text.codePoints().filter(cp -> cp == 0xfffd).count() > text.length() / 20) return Optional.empty();
                if (result.length() + text.length() + 2 > MAX_TEXT_CHARS) throw new GeminiCvClient.Failure("CV_TEXT_TOO_LONG");
                if (!result.isEmpty()) result.append("\n\n");
                result.append(text);
            }
            return Optional.of(result.toString());
        } catch (InvalidPasswordException encrypted) { throw new GeminiCvClient.Failure("CV_PDF_ENCRYPTED"); }
        catch (IOException invalid) { throw new GeminiCvClient.Failure("CV_FILE_INVALID"); }
    }

    private static final class BoundedText extends Writer {
        private final StringBuilder value = new StringBuilder();
        private final int limit;
        private BoundedText(int limit) { this.limit = limit; }
        @Override public void write(char[] chars, int offset, int length) {
            if (length > limit - value.length()) throw new GeminiCvClient.Failure("CV_TEXT_TOO_LONG");
            value.append(chars, offset, length);
        }
        String value() { return value.toString(); }
        @Override public void flush() { }
        @Override public void close() { }
    }
}
