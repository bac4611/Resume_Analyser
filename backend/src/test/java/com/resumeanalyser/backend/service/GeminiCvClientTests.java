package com.resumeanalyser.backend.service;

import static org.junit.jupiter.api.Assertions.*;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.bson.Document;
import org.junit.jupiter.api.Test;

class GeminiCvClientTests {
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {true, false})
    void sendsOnlyTextForReadablePdfAndKeepsPdfFallbackForScans(boolean readable) throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/interactions", exchange -> {
            assertEquals("test-key", exchange.getRequestHeaders().getFirst("x-goog-api-key"));
            assertNull(exchange.getRequestURI().getQuery());
            Document body = Document.parse(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            assertEquals(false, body.getBoolean("store"));
            var input = body.getList("input", Document.class).get(1);
            if (readable) {
                assertEquals("text", input.getString("type"));
                assertTrue(input.getString("text").contains("Spring Boot"));
                assertFalse(input.containsKey("data")); assertFalse(input.containsKey("mime_type"));
            } else assertEquals("application/pdf", input.getString("mime_type"));
            Document extracted = facts().append("candidateId", "malicious-owner");
            byte[] reply = new Document("status", "completed").append("steps", List.of(new Document("content",
                    List.of(new Document("type", "text").append("text", extracted.toJson()))))).toJson().getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, reply.length); exchange.getResponseBody().write(reply); exchange.close();
        });
        server.start();
        try {
            var client = new GeminiCvClient("test-key", "test-model", "http://127.0.0.1:" + server.getAddress().getPort() + "/interactions");
            Document result = client.extract(PdfCvTextExtractorTests.pdf(readable ? PdfCvTextExtractorTests.CV_TEXT : null));
            assertEquals("Java", result.getList("skills", Document.class).getFirst().getString("name"));
            assertFalse(result.containsKey("candidateId"));
        } finally { server.stop(0); }
    }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"429,GEMINI_QUOTA_EXCEEDED", "503,GEMINI_BUSY"})
    void providerErrorDoesNotExposeProviderBodyOrKey(int status, String code) throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            byte[] reply = "private-provider-details".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, reply.length); exchange.getResponseBody().write(reply); exchange.close();
        }); server.start();
        try {
            var client = new GeminiCvClient("test-secret-key", "test-model", "http://127.0.0.1:" + server.getAddress().getPort());
            byte[] pdf = PdfCvTextExtractorTests.pdf(PdfCvTextExtractorTests.CV_TEXT);
            assertEquals(code, assertThrows(GeminiCvClient.Failure.class, () -> client.extract(pdf)).getMessage());
        } finally { server.stop(0); }
    }
    @Test void malformedFactsNeverBecomeACompletedEmptyCv() {
        assertThrows(GeminiCvClient.Failure.class, () -> GeminiCvClient.validate(new Document()));
        assertThrows(GeminiCvClient.Failure.class, () -> GeminiCvClient.validate(facts().append("skills", List.of(new Document("name", "Java").append("yearsOfExperience", -1)))));
    }
    static Document facts() { return new Document("skills", List.of(new Document("name", "Java")))
            .append("experience", List.of()).append("education", List.of()).append("certificates", List.of()); }
}
