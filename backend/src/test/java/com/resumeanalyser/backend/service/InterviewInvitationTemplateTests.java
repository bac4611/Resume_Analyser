package com.resumeanalyser.backend.service;

import static org.junit.jupiter.api.Assertions.*;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import com.resumeanalyser.backend.model.Interview;

class InterviewInvitationTemplateTests {
    @Test void rendersBlueInvitationWithRealScheduleAndEscapesUserContent() throws Exception {
        Interview interview = new Interview();
        interview.setScheduledAt(Instant.parse("2026-12-10T02:00:00Z"));
        interview.setDurationMinutes(45); interview.setMode("online");
        interview.setMeetingLink("https://meet.google.com/interview-example");
        interview.setNotes("INTERNAL_DO_NOT_SEND");
        var email = new InterviewInvitationTemplate().render("Nguyễn An <script>alert(1)</script>", "Java & Spring Boot", "KONEK Software", interview,
                "https://example.com/candidate/profile?tab=applications", true);
        assertTrue(email.html().contains("#2563EB"));
        assertTrue(email.html().contains("#0F1E36"));
        assertTrue(email.html().contains("&lt;script&gt;"));
        assertFalse(email.html().contains("<script>"));
        assertTrue(email.text().contains("09:00 ngày 10/12/2026"));
        assertTrue(email.text().contains("45 phút"));
        assertFalse(email.html().contains("INTERNAL_DO_NOT_SEND"));
        assertFalse(email.html().contains("{{"));
    }
    @Test void neverInventsInterviewTimeWhenNoScheduleExists() throws Exception {
        var email = new InterviewInvitationTemplate().render("An", "Backend Developer", "Acme", null, "https://example.com", false);
        assertTrue(email.text().contains("sẽ được nhà tuyển dụng xác nhận sau"));
        assertFalse(email.text().contains("phản hồi email này"));
        assertFalse(email.html().contains("{{"));
    }
}
