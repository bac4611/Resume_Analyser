package com.resumeanalyser.backend.service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

@Component
public class ApplicationOutcomeTemplate {
    private final String template;
    public ApplicationOutcomeTemplate() throws IOException {
        try (var input = new ClassPathResource("mail/application-outcome.html").getInputStream()) {
            template = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    public record Content(String title, String message, InterviewInvitationTemplate.Email email) {}

    public Content render(String status, String candidate, String job, String company, String url, boolean canReply) {
        String title;
        String heading;
        String body;
        String next;
        switch (status) {
            case "shortlisted" -> {
                title = "Chúc mừng bạn đã vượt qua vòng sơ loại";
                heading = "Bạn đã vượt qua vòng sơ loại!";
                body = company + " vui mừng thông báo hồ sơ của bạn đã đạt vòng sơ loại cho vị trí " + job + ".";
                next = "Nhà tuyển dụng sẽ liên hệ để trao đổi về bước tiếp theo. Bạn có thể theo dõi thông tin trong đơn ứng tuyển.";
            }
            case "accepted" -> {
                title = "Chúc mừng bạn đã trúng tuyển";
                heading = "Chúc mừng bạn đã trúng tuyển!";
                body = company + " vui mừng thông báo bạn đã trúng tuyển vị trí " + job + ".";
                next = "Thông tin về thời gian nhận việc, điều kiện làm việc và các bước tiếp theo sẽ được nhà tuyển dụng trao đổi trực tiếp với bạn.";
            }
            case "rejected" -> {
                title = "Thông báo kết quả ứng tuyển";
                heading = "Cảm ơn bạn đã ứng tuyển";
                body = company + " cảm ơn bạn đã quan tâm và dành thời gian ứng tuyển vị trí " + job + ". Rất tiếc, bạn chưa được lựa chọn cho vị trí này.";
                next = "Chúng tôi trân trọng thời gian bạn đã dành cho quá trình tuyển dụng và chúc bạn sớm tìm được cơ hội phù hợp. Bạn có thể tiếp tục tìm những công việc khác trên KONEK.";
            }
            default -> throw new IllegalArgumentException("Unsupported application result");
        }
        String reply = canReply ? "Bạn có thể phản hồi email này để trao đổi với nhà tuyển dụng." : "Vui lòng đăng nhập để xem kết quả ứng tuyển.";
        var values = Map.of("candidate", candidate, "job", job, "company", company, "heading", heading,
                "body", body, "next", next, "reply", reply, "url", url);
        String html = java.util.regex.Pattern.compile("\\{\\{(candidate|job|company|heading|body|next|reply|url)}}").matcher(template)
                .replaceAll(match -> java.util.regex.Matcher.quoteReplacement(HtmlUtils.htmlEscape(values.get(match.group(1)), "UTF-8")));
        String subject = title + " · " + job.replaceAll("[\\r\\n]", " ") + " · KONEK";
        String text = "Xin chào " + candidate + ",\n\n" + body + "\n\n" + next + "\n\nXem kết quả: " + url + "\n\n" + reply + "\nKONEK";
        return new Content(title, body, new InterviewInvitationTemplate.Email(subject, text, html));
    }
}
