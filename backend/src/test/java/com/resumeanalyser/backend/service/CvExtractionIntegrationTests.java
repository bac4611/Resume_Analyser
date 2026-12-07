package com.resumeanalyser.backend.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import com.resumeanalyser.backend.exception.*;
import com.resumeanalyser.backend.model.User;

@EnabledIfEnvironmentVariable(named="RESUME_TEST_MONGO_URI", matches=".+")
@SpringBootTest(properties={"jwt.secret=cv-extraction-integration-test-key-at-least-32-bytes", "app.mail.enabled=false", "app.gemini.poll-ms=3600000", "logging.level.root=WARN"})
class CvExtractionIntegrationTests {
    static final Path ROOT;
    static { try { ROOT = Files.createTempDirectory("cv-extraction-test-"); } catch(Exception e) { throw new RuntimeException(e); } }
    @DynamicPropertySource static void properties(DynamicPropertyRegistry registry) {
        String uri = System.getenv("RESUME_TEST_MONGO_URI");
        if (!uri.matches("mongodb://127\\.0\\.0\\.1:[0-9]+/resume_analyser_test")) throw new IllegalArgumentException("Dedicated test URI required");
        String isolated = uri + "_cv_" + UUID.randomUUID().toString().replace("-", "");
        registry.add("spring.mongodb.uri", () -> isolated);
        registry.add("app.upload.dir", () -> ROOT.toString());
    }
    @Autowired MongoTemplate mongo;
    @Autowired CvExtractionService service;
    @Autowired CandidateService candidates;
    @MockitoBean GeminiCvClient gemini;
    User user; ObjectId profileId, cvId; Path file;
    @BeforeEach void setup() throws Exception {
        for (String collection : List.of("cvs", "candidate_profiles", CvExtractionService.JOBS)) mongo.getCollection(collection).deleteMany(new Document());
        when(gemini.configured()).thenReturn(true); when(gemini.version()).thenReturn("test-parser");
        user = new User(); user.setId(new ObjectId().toHexString()); user.setRole("candidate"); user.setStatus("active");
        profileId = new ObjectId(); cvId = new ObjectId();
        mongo.getCollection("candidate_profiles").insertOne(new Document("_id", profileId).append("userId", new ObjectId(user.getId())));
        file = ROOT.resolve(cvId + ".pdf"); Files.writeString(file, "%PDF-1.4 test");
        mongo.getCollection("cvs").insertOne(new Document("_id", cvId).append("candidateId", profileId)
                .append("source", new Document("type", "uploaded").append("fileName", "test.pdf").append("fileUrl", file.toString()).append("mimeType", "application/pdf"))
                .append("skills", List.of()).append("parseInfo", new Document("status", "pending")).append("createdAt", Date.from(Instant.now())));
    }
    @AfterEach void cleanup() throws Exception { if (file != null) Files.deleteIfExists(file); mongo.getDb().drop(); }
    @AfterAll static void removeRoot() throws Exception { Files.deleteIfExists(ROOT); }
    @Test void explicitAnalysisPersistsFactsAndCareerUsesThem() {
        when(gemini.extract(any())).thenReturn(GeminiCvClientTests.facts());
        service.request(user, cvId.toHexString()); service.dispatch();
        var career = candidates.getCareer(user, cvId.toHexString());
        assertEquals("completed", career.cv().parseInfo().status());
        assertEquals("Java", career.skills().getFirst().name());
        assertNull(career.cv().parseInfo().error());
        assertEquals(profileId, mongo.getCollection("cvs").find(new Document("_id", cvId)).first().getObjectId("candidateId"));
        verify(gemini, times(1)).extract(any());
        service.dispatch(); verify(gemini, times(1)).extract(any());
    }
    @Test void quotaFailureIsPersistedAndExistingSkillsArePreserved() {
        mongo.getCollection("cvs").updateOne(new Document("_id", cvId), new Document("$set", new Document("skills", List.of(new Document("name", "Existing skill")))));
        when(gemini.extract(any())).thenThrow(new GeminiCvClient.Failure("GEMINI_QUOTA_EXCEEDED"));
        service.request(user, cvId.toHexString()); service.dispatch();
        var career = candidates.getCareer(user, cvId.toHexString());
        assertEquals("failed", career.cv().parseInfo().status());
        assertEquals("GEMINI_QUOTA_EXCEEDED", career.cv().parseInfo().error());
        assertEquals("Existing skill", career.skills().getFirst().name());
    }
    @Test void missingKeyAndWrongOwnerNeverCallGemini() {
        when(gemini.configured()).thenReturn(false);
        assertThrows(BadRequestException.class, () -> service.request(user, cvId.toHexString()));
        User other = new User(); other.setId(new ObjectId().toHexString()); other.setRole("candidate"); other.setStatus("active");
        assertThrows(NotFoundException.class, () -> service.request(other, cvId.toHexString()));
        verify(gemini, never()).extract(any());
    }
    @Test void overloadRetriesWithDelayAndStopsAfterThreeAttempts() {
        when(gemini.extract(any())).thenThrow(new GeminiCvClient.Failure("GEMINI_BUSY"));
        service.request(user, cvId.toHexString());
        for (int attempt = 1; attempt <= 3; attempt++) {
            service.dispatch();
            var job = mongo.getCollection(CvExtractionService.JOBS).find(new Document("_id", cvId)).first();
            assertEquals(attempt, job.getInteger("attempts"));
            assertEquals(attempt < 3 ? "pending" : "failed", job.getString("status"));
            service.dispatch();
            verify(gemini, times(attempt)).extract(any());
            if (attempt < 3) mongo.getCollection(CvExtractionService.JOBS).updateOne(new Document("_id", cvId),
                    new Document("$set", new Document("nextAttemptAt", Date.from(Instant.now().minusSeconds(1)))));
        }
        assertEquals("failed", candidates.getCareer(user, cvId.toHexString()).cv().parseInfo().status());
    }
}
