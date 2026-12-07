package com.resumeanalyser.backend.service;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ApplicationOutcomeTemplateTests {
    @ParameterizedTest @ValueSource(strings = { "shortlisted", "accepted", "rejected" })
    void rendersAccurateBlueResultEmailWithoutInventingTermsOrReasons(String status) throws Exception {
        var content = new ApplicationOutcomeTemplate().render(status, "Nguyễn An <script>alert(1)</script>", "Java & Spring", "KONEK Software",
                "https://example.com/candidate/profile?tab=applications", true);
        var email = content.email();
        assertTrue(email.html().contains("#2563EB"));
        assertTrue(email.html().contains("#0F1E36"));
        assertTrue(email.html().contains("&lt;script&gt;"));
        assertFalse(email.html().contains("<script>"));
        assertFalse(email.html().contains("{{"));
        assertTrue(email.text().contains("Java & Spring"));
        if ("shortlisted".equals(status)) {
            assertTrue(email.text().contains("đạt vòng sơ loại"));
            assertFalse(email.text().contains("đã trúng tuyển"));
        } else if ("accepted".equals(status)) {
            assertTrue(email.text().contains("đã trúng tuyển"));
        } else {
            assertTrue(email.text().contains("chưa được lựa chọn"));
            assertFalse(email.text().contains("đã trúng tuyển"));
            assertFalse(email.text().contains("không đủ kỹ năng"));
        }
    }
}
