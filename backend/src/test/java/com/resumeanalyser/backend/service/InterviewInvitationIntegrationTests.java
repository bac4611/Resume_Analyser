package com.resumeanalyser.backend.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.CollectionOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.validation.Validator;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import com.resumeanalyser.backend.exception.ForbiddenException;
import com.resumeanalyser.backend.exception.NotFoundException;
import com.resumeanalyser.backend.model.*;
import com.resumeanalyser.backend.repository.*;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;

@EnabledIfEnvironmentVariable(named = "RESUME_TEST_MONGO_URI", matches = ".+")
@SpringBootTest(properties = { "jwt.secret=interview-invitation-test-secret-at-least-32-bytes", "app.mail.enabled=false", "logging.level.root=WARN" })
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class InterviewInvitationIntegrationTests {
    @DynamicPropertySource static void properties(DynamicPropertyRegistry registry) {
        String uri = System.getenv("RESUME_TEST_MONGO_URI");
        if (uri == null || !uri.matches("mongodb://127\\.0\\.0\\.1:[0-9]+/resume_analyser_test")) throw new IllegalArgumentException("Dedicated test URI required");
        String isolated = uri + "_invite_" + UUID.randomUUID().toString().replace("-", "");
        registry.add("spring.mongodb.uri", () -> isolated);
    }
    @Autowired MongoTemplate mongo;
    @Autowired ApplicationService applicationService;
    @Autowired CandidateNotificationService notifications;
    @Autowired CandidateService candidateService;
    @Autowired UserRepository users;
    @Autowired JobRepository jobs;
    @Autowired ApplicationRepository applications;
    User candidate, recruiter;
    ObjectId candidateProfileId, recruiterProfileId, jobId, applicationId;

    @BeforeAll void schema() throws Exception {
        try (var input = getClass().getResourceAsStream("/applications-schema.json")) {
            mongo.createCollection("applications", CollectionOptions.empty().validator(Validator.document(
                    new Document("$jsonSchema", Document.parse(new String(input.readAllBytes(), StandardCharsets.UTF_8))))));
        }
    }
    @BeforeEach void fixtures() {
        for (String collection : List.of("candidate_notifications", "applications", "jobs", "users", "candidate_profiles", "recruiter_profiles"))
            mongo.getCollection(collection).deleteMany(new Document());
        candidate = new User(); candidate.setId(new ObjectId().toHexString()); candidate.setRole("candidate"); candidate.setStatus("active"); candidate.setEmail("candidate@example.test"); users.save(candidate);
        recruiter = new User(); recruiter.setId(new ObjectId().toHexString()); recruiter.setRole("recruiter"); recruiter.setStatus("active"); recruiter.setEmail("hr@example.test"); users.save(recruiter);
        candidateProfileId = new ObjectId(); recruiterProfileId = new ObjectId(); jobId = new ObjectId(); applicationId = new ObjectId();
        mongo.getCollection("candidate_profiles").insertOne(new Document("_id", candidateProfileId).append("userId", new ObjectId(candidate.getId())).append("fullName", "Ứng viên kiểm thử"));
        mongo.getCollection("recruiter_profiles").insertOne(new Document("_id", recruiterProfileId).append("userId", new ObjectId(recruiter.getId())));
        Job job = new Job(); job.setId(jobId); job.setTitle("Java Developer"); job.setRecruiterId(recruiterProfileId); jobs.save(job);
        Application application = new Application(); application.setId(applicationId); application.setJobId(jobId); application.setCandidateId(candidateProfileId);
        application.setCvId(new ObjectId()); application.setStatus("applied"); application.setAppliedAt(Instant.now()); application.setUpdatedAt(Instant.now());
        application.setStatusHistory(List.of(new Application.StatusChange("applied", Instant.now(), new ObjectId(candidate.getId()), "Đã nộp"))); applications.insert(application);
    }
    @AfterAll void cleanup() {
        assertTrue(mongo.getDb().getName().matches("resume_analyser_test_invite_[a-f0-9]{32}"));
        mongo.getDb().drop();
    }
    private Document invitation() { return mongo.getCollection("candidate_notifications").find(new Document("_id", "interview:" + applicationId)).first(); }
    private void invite() { applicationService.updateStatus(applicationId.toHexString(), "interview", recruiter.getId()); }

    @Test void emailResultListFiltersAndCountsFollowTheDatabaseForTheRecipientOnly() {
        for (String status : List.of("screening", "shortlisted", "interview", "accepted", "rejected")) {
            applicationService.updateStatus(applicationId.toHexString(), status, recruiter.getId());
            assertEquals(status, candidateService.getApplication(candidate, applicationId.toHexString()).status());
            String filter = List.of("screening", "shortlisted").contains(status) ? "reviewing" : status;
            var list = candidateService.getApplications(candidate, filter, 0, 10);
            assertEquals(1, list.getTotalElements());
            assertEquals(status, list.getContent().getFirst().status());
            var counts = candidateService.getStats(candidate).applicationCounts();
            assertEquals(1, counts.all());
            assertEquals(0, counts.applied());
            assertEquals(filter.equals("reviewing") ? 1 : 0, counts.reviewing());
            assertEquals(filter.equals("interview") ? 1 : 0, counts.interview());
            assertEquals(filter.equals("accepted") ? 1 : 0, counts.accepted());
            assertEquals(filter.equals("rejected") ? 1 : 0, counts.rejected());
        }
        User stranger = new User(); stranger.setId(new ObjectId().toHexString()); stranger.setRole("candidate"); stranger.setStatus("active");
        assertThrows(NotFoundException.class, () -> candidateService.getApplication(stranger, applicationId.toHexString()));
    }

    @Test void repeatedStatusSavesCreateOnePersistentPrivateNotificationAndEmail() {
        invite();
        var inbox = notifications.inbox(candidate, 20);
        assertEquals(1, inbox.unreadCount()); assertEquals(1, inbox.content().size());
        assertTrue(inbox.content().getFirst().link().endsWith("&applicationId=" + applicationId.toHexString()));
        String id = inbox.content().getFirst().id();
        assertEquals("pending", invitation().getString("emailStatus"));
        assertTrue(invitation().getString("emailHtml").contains("#2563EB"));
        assertTrue(invitation().getString("emailText").contains("sẽ được nhà tuyển dụng xác nhận sau"));
        notifications.markRead(candidate, id);
        invite();
        applicationService.updateStatus(applicationId.toHexString(), "screening", recruiter.getId()); invite();
        assertEquals(1, mongo.getCollection("candidate_notifications").countDocuments());
        assertEquals(0, notifications.inbox(candidate, 20).unreadCount());
        User stranger = new User(); stranger.setId(new ObjectId().toHexString()); stranger.setRole("candidate"); stranger.setStatus("active");
        assertTrue(notifications.inbox(stranger, 20).content().isEmpty());
        assertThrows(NotFoundException.class, () -> notifications.markRead(stranger, id));
        assertThrows(ForbiddenException.class, () -> notifications.inbox(recruiter, 20));
    }

    @Test void mailFailureRetriesAndSuccessDoesNotSendAgain() throws Exception {
        invite();
        JavaMailSender sender = mock(JavaMailSender.class);
        when(sender.createMimeMessage()).thenAnswer(call -> new MimeMessage(Session.getInstance(new Properties())));
        doThrow(new MailSendException("SMTP unavailable")).doNothing().when(sender).send(any(MimeMessage.class));
        var dispatcher = new InvitationMailDispatcher(mongo, sender, "sender@example.test");
        dispatcher.dispatch();
        assertEquals("retry", invitation().getString("emailStatus"));
        assertEquals(1, invitation().getInteger("attempts"));
        assertEquals(1, notifications.inbox(candidate, 20).unreadCount());
        mongo.getCollection("candidate_notifications").updateOne(new Document("_id", "interview:" + applicationId),
                new Document("$set", new Document("nextAttemptAt", Date.from(Instant.now().minusSeconds(1)))));
        dispatcher.dispatch(); dispatcher.dispatch();
        assertEquals("sent", invitation().getString("emailStatus"));
        assertNotNull(invitation().getDate("sentAt"));
        assertEquals(2, invitation().getInteger("attempts"));
        verify(sender, times(2)).send(any(MimeMessage.class));
    }

    @Test void cancelledInvitationIsNotEmailedAndScreeningDoesNotNotify() {
        applicationService.updateStatus(applicationId.toHexString(), "screening", recruiter.getId());
        assertNull(invitation());
        invite();
        applicationService.updateStatus(applicationId.toHexString(), "screening", recruiter.getId());
        JavaMailSender sender = mock(JavaMailSender.class);
        new InvitationMailDispatcher(mongo, sender, "sender@example.test").dispatch();
        assertEquals("cancelled", invitation().getString("emailStatus"));
        verifyNoInteractions(sender);
    }

    @Test void eachApplicationOutcomeSendsOnceAndKeepsSeparateNotification() {
        JavaMailSender sender = mock(JavaMailSender.class);
        when(sender.createMimeMessage()).thenAnswer(call -> new MimeMessage(Session.getInstance(new Properties())));
        var dispatcher = new InvitationMailDispatcher(mongo, sender, "sender@example.test");
        int count = 0;
        for (String status : List.of("shortlisted", "accepted", "rejected")) {
            applicationService.updateStatus(applicationId.toHexString(), status, recruiter.getId());
            applicationService.updateStatus(applicationId.toHexString(), status, recruiter.getId());
            Document notice = mongo.getCollection("candidate_notifications").find(new Document("_id", status + ":" + applicationId)).first();
            assertNotNull(notice);
            assertEquals(status, notice.getString("applicationStatus"));
            assertEquals("pending", notice.getString("emailStatus"));
            dispatcher.dispatch();
            applicationService.updateStatus(applicationId.toHexString(), "screening", recruiter.getId());
            applicationService.updateStatus(applicationId.toHexString(), status, recruiter.getId());
            dispatcher.dispatch();
            assertEquals(++count, mongo.getCollection("candidate_notifications").countDocuments());
            assertEquals("sent", mongo.getCollection("candidate_notifications").find(new Document("_id", status + ":" + applicationId)).first().getString("emailStatus"));
            verify(sender, times(count)).send(any(MimeMessage.class));
        }
        assertEquals(3, notifications.inbox(candidate, 20).unreadCount());
    }

    @Test void finalFailedAttemptStopsAutomaticRetries() {
        invite();
        mongo.getCollection("candidate_notifications").updateOne(new Document("_id", "interview:" + applicationId), new Document("$set", new Document("attempts", 4)));
        JavaMailSender sender = mock(JavaMailSender.class);
        when(sender.createMimeMessage()).thenReturn(new MimeMessage(Session.getInstance(new Properties())));
        doThrow(new MailSendException("SMTP unavailable")).when(sender).send(any(MimeMessage.class));
        var dispatcher = new InvitationMailDispatcher(mongo, sender, "sender@example.test");
        dispatcher.dispatch(); dispatcher.dispatch();
        assertEquals("failed", invitation().getString("emailStatus"));
        assertEquals(5, invitation().getInteger("attempts"));
        verify(sender).send(any(MimeMessage.class));
    }
}
