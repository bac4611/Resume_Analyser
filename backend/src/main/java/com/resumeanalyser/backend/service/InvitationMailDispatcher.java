package com.resumeanalyser.backend.service;

import java.time.Instant;
import org.bson.Document;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import com.resumeanalyser.backend.model.Application;
import jakarta.mail.MessagingException;

@Component
@ConditionalOnProperty(name = "app.mail.enabled", havingValue = "true")
public class InvitationMailDispatcher {
    private final MongoTemplate mongo;
    private final JavaMailSender sender;
    private final String from;
    public InvitationMailDispatcher(MongoTemplate mongo, JavaMailSender sender, @Value("${app.mail.from}") String from) {
        String address = from;
        if ((address == null || address.isBlank()) && sender instanceof JavaMailSenderImpl configured) address = configured.getUsername();
        if (address == null || address.isBlank()) throw new IllegalArgumentException("Configure MAIL_FROM or MAIL_USERNAME before enabling mail");
        this.mongo = mongo; this.sender = sender; this.from = address;
    }

    @Scheduled(fixedDelayString = "${app.mail.dispatch-delay-ms:10000}", initialDelayString = "${app.mail.dispatch-delay-ms:10000}")
    public void dispatch() {
        for (int i = 0; i < 10; i++) {
            Instant now = Instant.now();
            Query available = Query.query(new Criteria().andOperator(
                    Criteria.where("emailStatus").in("pending", "retry", "sending"),
                    Criteria.where("nextAttemptAt").lte(now),
                    new Criteria().orOperator(Criteria.where("lockedUntil").is(null), Criteria.where("lockedUntil").lte(now))));
            Document item = mongo.findAndModify(available, new Update().set("emailStatus", "sending")
                    .set("lockedUntil", now.plusSeconds(120)).inc("attempts", 1),
                    FindAndModifyOptions.options().returnNew(true), Document.class, CandidateNotificationService.COLLECTION);
            if (item == null) return;
            Query claimed = Query.query(Criteria.where("_id").is(item.get("_id"))
                    .and("emailStatus").is("sending").and("attempts").is(item.getInteger("attempts")));
            Application application = mongo.findById(item.getObjectId("applicationId"), Application.class);
            String targetStatus = item.getString("applicationStatus") == null ? "interview" : item.getString("applicationStatus");
            if (application == null || !targetStatus.equals(application.getStatus())) {
                mongo.updateFirst(claimed, new Update().set("emailStatus", "cancelled").unset("lockedUntil"), CandidateNotificationService.COLLECTION);
                continue;
            }
            try {
                var message = sender.createMimeMessage();
                var helper = new MimeMessageHelper(message, true, "UTF-8");
                helper.setFrom(from, "KONEK Tuyển dụng");
                helper.setTo(item.getString("recipientEmail"));
                if (item.getString("replyTo") != null) helper.setReplyTo(item.getString("replyTo"));
                helper.setSubject(item.getString("emailSubject"));
                helper.setText(item.getString("emailText"), item.getString("emailHtml"));
                sender.send(message);
                mongo.updateFirst(claimed, new Update().set("emailStatus", "sent").set("sentAt", Instant.now())
                        .unset("lockedUntil").unset("lastErrorCode"), CandidateNotificationService.COLLECTION);
            } catch (MessagingException | MailException | java.io.UnsupportedEncodingException | IllegalArgumentException failure) {
                int attempts = item.getInteger("attempts");
                mongo.updateFirst(claimed, new Update().set("emailStatus", attempts >= 5 ? "failed" : "retry")
                        .set("nextAttemptAt", Instant.now().plusSeconds(30L << Math.min(attempts - 1, 6)))
                        .set("lastErrorCode", "SMTP_DELIVERY_FAILED").unset("lockedUntil"), CandidateNotificationService.COLLECTION);
            }
        }
    }
}
