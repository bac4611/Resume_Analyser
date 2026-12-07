package com.resumeanalyser.backend.service;

import static org.junit.jupiter.api.Assertions.*;
import java.io.ByteArrayOutputStream;
import java.awt.image.BufferedImage;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.font.*;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.encryption.*;
import org.junit.jupiter.api.Test;

class PdfCvTextExtractorTests {
    static final String CV_TEXT = "Candidate Test - Backend Developer. Skills: Java, Spring Boot, C++, C#, .NET, SQL. Experience: built REST APIs and Docker services.";
    static byte[] pdf(String... pages) throws Exception {
        try (var document = new PDDocument(); var bytes = new ByteArrayOutputStream()) {
            for (String text : pages) {
                var page = new PDPage(); document.addPage(page);
                try (var stream = new PDPageContentStream(document, page)) {
                    if (text == null) {
                        var image = LosslessFactory.createFromImage(document, new BufferedImage(20, 20, BufferedImage.TYPE_INT_RGB));
                        stream.drawImage(image, 50, 500, 200, 200);
                    } else if (!text.isEmpty()) {
                        stream.beginText(); stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 10);
                        stream.newLineAtOffset(40, 700); stream.showText(text); stream.endText();
                    }
                }
            }
            document.save(bytes); return bytes.toByteArray();
        }
    }
    @Test void extractsEveryTextPageAndPreservesTechnicalSkillNames() throws Exception {
        String text = PdfCvTextExtractor.read(pdf(CV_TEXT, "Education: Bachelor of Software Engineering. Certificates: AWS Cloud Practitioner.")).orElseThrow();
        for (String skill : new String[]{"Java", "C++", "C#", ".NET", "AWS Cloud Practitioner"}) assertTrue(text.contains(skill));
    }
    @Test void scannedOrMixedPagesUsePdfFallbackRatherThanLosingContent() throws Exception {
        assertTrue(PdfCvTextExtractor.read(pdf((String) null)).isEmpty());
        assertTrue(PdfCvTextExtractor.read(pdf(CV_TEXT, null)).isEmpty());
        assertTrue(PdfCvTextExtractor.read(pdf("Title only")).isEmpty());
    }
    @Test void invalidOrEncryptedPdfFailsBeforeAnyProviderRequest() throws Exception {
        assertEquals("CV_FILE_INVALID", assertThrows(GeminiCvClient.Failure.class, () -> PdfCvTextExtractor.read("%PDF-broken".getBytes())).getMessage());
        try (var document = new PDDocument(); var bytes = new ByteArrayOutputStream()) {
            document.addPage(new PDPage());
            document.protect(new StandardProtectionPolicy("owner-password", "user-password", new AccessPermission()));
            document.save(bytes);
            assertEquals("CV_PDF_ENCRYPTED", assertThrows(GeminiCvClient.Failure.class, () -> PdfCvTextExtractor.read(bytes.toByteArray())).getMessage());
        }
    }
    @Test void excessivePageCountsFailWithoutSendingAnOversizedDocument() throws Exception {
        String[] pages = new String[51];
        assertEquals("CV_TOO_MANY_PAGES", assertThrows(GeminiCvClient.Failure.class, () -> PdfCvTextExtractor.read(pdf(pages))).getMessage());
    }
}
