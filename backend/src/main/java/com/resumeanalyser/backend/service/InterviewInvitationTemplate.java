package com.resumeanalyser.backend.service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;
import com.resumeanalyser.backend.model.Interview;

@Component
public class InterviewInvitationTemplate {
    private final String template;
    public InterviewInvitationTemplate() throws IOException {
        try (var input = new ClassPathResource("mail/interview-invitation.html").getInputStream()) {
            template = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    public record Email(String subject, String text, String html) {}

    public Email render(String candidate, String job, String company, Interview interview, String url, boolean canReply) {
        String details = "Lịch phỏng vấn cụ thể sẽ được nhà tuyển dụng xác nhận sau. Vui lòng theo dõi đơn ứng tuyển.";
        if (interview != null && interview.getScheduledAt() != null) {
            String date = DateTimeFormatter.ofPattern("HH:mm 'ngày' dd/MM/yyyy '(giờ Việt Nam, GMT+7)'")
                    .withZone(ZoneId.of("Asia/Ho_Chi_Minh")).format(interview.getScheduledAt());
            String venue = "online".equals(interview.getMode()) ? "Trực tuyến: " + value(interview.getMeetingLink(), "Sẽ cập nhật")
                    : "Trực tiếp: " + value(interview.getLocation(), "Sẽ cập nhật");
            details = date + "\nThời lượng: " + interview.getDurationMinutes() + " phút\n" + venue;
        }
        String reply = canReply ? "Bạn có thể phản hồi email này để trao đổi với nhà tuyển dụng."
                : "Vui lòng đăng nhập để theo dõi thông tin từ nhà tuyển dụng.";
        String text = "Xin chào " + candidate + ",\n\n" + company + " trân trọng mời bạn tham gia phỏng vấn cho vị trí "
                + job + ".\n\n" + details + "\n\nXem đơn ứng tuyển: " + url + "\n\n" + reply + "\nKONEK";
        var values = Map.of("candidate", candidate, "job", job, "company", company, "details", details, "url", url, "reply", reply);
        String html = java.util.regex.Pattern.compile("\\{\\{(candidate|job|company|details|url|reply)}}").matcher(template)
                .replaceAll(match -> java.util.regex.Matcher.quoteReplacement(HtmlUtils.htmlEscape(values.get(match.group(1)), "UTF-8").replace("\n", "<br>")));
        return new Email("Thư mời phỏng vấn · " + job.replaceAll("[\\r\\n]", " ") + " · KONEK", text, html);
    }

    private static String value(String value, String fallback) { return value == null || value.isBlank() ? fallback : value; }
}
