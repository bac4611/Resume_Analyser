package com.resumeanalyser.backend.service;

import java.net.URI;
import java.time.Instant;
import java.util.Date;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;
import com.resumeanalyser.backend.dto.candidate.NotificationDto;
import com.resumeanalyser.backend.exception.ForbiddenException;
import com.resumeanalyser.backend.exception.NotFoundException;
import com.resumeanalyser.backend.model.*;
import com.resumeanalyser.backend.repository.*;

@Service
public class CandidateNotificationService {
    public static final String COLLECTION = "candidate_notifications";
    private final MongoTemplate mongo;
    private final CandidateProfileRepository profiles;
    private final UserRepository users;
    private final CompanyRepository companies;
    private final InterviewInvitationTemplate template;
    private final ApplicationOutcomeTemplate outcomes;
    private final String publicUrl;

    public CandidateNotificationService(MongoTemplate mongo, CandidateProfileRepository profiles, UserRepository users,
            CompanyRepository companies, InterviewInvitationTemplate template, ApplicationOutcomeTemplate outcomes, @Value("${app.public-url:http://127.0.0.1:3000}") String publicUrl) {
        this.mongo = mongo; this.profiles = profiles; this.users = users; this.companies = companies; this.template = template;
        this.outcomes = outcomes;
        URI base = URI.create(publicUrl);
        if (!java.util.Set.of("http", "https").contains(base.getScheme()) || base.getHost() == null || base.getUserInfo() != null || base.getQuery() != null || base.getFragment() != null)
            throw new IllegalArgumentException("APP_PUBLIC_URL must be an absolute HTTP(S) URL");
        this.publicUrl = publicUrl.replaceAll("/+$", "");
    }

    public void interviewInvitation(Application application, Job job, String recruiterUserId) {
        enqueue(application, job, recruiterUserId, "interview");
    }

    public void applicationOutcome(Application application, Job job, String recruiterUserId, String status) {
        if (!java.util.Set.of("shortlisted", "accepted", "rejected").contains(status)) throw new IllegalArgumentException("Unsupported application result");
        enqueue(application, job, recruiterUserId, status);
    }

    private void enqueue(Application application, Job job, String recruiterUserId, String status) {
        if (application.getCandidateId() == null) return;
        CandidateProfile profile = profiles.findById(application.getCandidateId()).orElse(null);
        // Older imported applications may not have a linked candidate account.
        if (profile == null || profile.getUserId() == null) return;
        User recipient = users.findById(profile.getUserId().toHexString()).orElse(null);
        if (recipient == null) return;
        String companyName = job.getCompanyId() == null ? "Nhà tuyển dụng"
                : companies.findById(job.getCompanyId()).map(Company::getName).orElse("Nhà tuyển dụng");
        String name = profile.getFullName() == null || profile.getFullName().isBlank() ? "bạn" : profile.getFullName();
        String title = job.getTitle() == null || job.getTitle().isBlank() ? "vị trí đã ứng tuyển" : job.getTitle();
        String replyTo = users.findById(recruiterUserId).map(User::getEmail).orElse(null);
        Instant now = Instant.now();
        Interview interview = !"interview".equals(status) ? null : mongo.findOne(Query.query(Criteria.where("applicationId").is(application.getId())
                .and("status").is("scheduled").and("scheduledAt").gt(now))
                .with(Sort.by(Sort.Direction.ASC, "scheduledAt")).limit(1), Interview.class);
        String link = "/candidate/profile?tab=applications&applicationId=" + application.getId().toHexString();
        String notificationTitle = "Lời mời phỏng vấn";
        String notificationMessage = companyName + " mời bạn phỏng vấn vị trí " + title + ".";
        InterviewInvitationTemplate.Email email;
        if ("interview".equals(status)) email = template.render(name, title, companyName, interview, publicUrl + link, replyTo != null);
        else {
            var outcome = outcomes.render(status, name, title, companyName, publicUrl + link, replyTo != null);
            notificationTitle = outcome.title(); notificationMessage = outcome.message(); email = outcome.email();
        }
        Update insert = new Update()
                .setOnInsert("userId", profile.getUserId()).setOnInsert("applicationId", application.getId())
                .setOnInsert("title", notificationTitle).setOnInsert("message", notificationMessage)
                .setOnInsert("applicationStatus", status)
                .setOnInsert("link", link).setOnInsert("createdAt", now).setOnInsert("readAt", null)
                .setOnInsert("recipientEmail", recipient.getEmail()).setOnInsert("replyTo", replyTo)
                .setOnInsert("emailSubject", email.subject()).setOnInsert("emailText", email.text())
                .setOnInsert("emailHtml", email.html()).setOnInsert("emailStatus", "pending")
                .setOnInsert("attempts", 0).setOnInsert("nextAttemptAt", now);
        try {
            // One email per status per application, including after HR switches away and returns.
            mongo.findAndModify(Query.query(Criteria.where("_id").is(status + ":" + application.getId().toHexString())), insert,
                    FindAndModifyOptions.options().upsert(true).returnNew(true), Document.class, COLLECTION);
        } catch (DuplicateKeyException concurrentInsert) {
            // Another status update already created this same notification.
        }
    }

    public NotificationDto.Inbox inbox(User user, int limit) {
        ObjectId userId = candidateUserId(user);
        Query rows = Query.query(Criteria.where("userId").is(userId))
                .with(Sort.by(Sort.Direction.DESC, "createdAt", "_id")).limit(limit);
        var content = mongo.find(rows, Document.class, COLLECTION).stream().map(this::dto).toList();
        long unread = mongo.count(Query.query(Criteria.where("userId").is(userId).and("readAt").is(null)), COLLECTION);
        return new NotificationDto.Inbox(content, unread);
    }

    public NotificationDto markRead(User user, String id) {
        Query own = Query.query(Criteria.where("_id").is(id).and("userId").is(candidateUserId(user)));
        Document existing = mongo.findOne(own, Document.class, COLLECTION);
        if (existing == null) throw new NotFoundException("NOTIFICATION_NOT_FOUND", "Không tìm thấy thông báo.");
        if (existing.getDate("readAt") == null) {
            mongo.updateFirst(Query.query(Criteria.where("_id").is(id).and("userId").is(candidateUserId(user)).and("readAt").is(null)),
                    new Update().set("readAt", Instant.now()), COLLECTION);
            existing = mongo.findOne(own, Document.class, COLLECTION);
        }
        if (existing == null) throw new NotFoundException("NOTIFICATION_NOT_FOUND", "Không tìm thấy thông báo.");
        return dto(existing);
    }

    private ObjectId candidateUserId(User user) {
        if (user == null || !"candidate".equalsIgnoreCase(user.getRole()) || !"active".equalsIgnoreCase(user.getStatus()))
            throw new ForbiddenException("Chỉ ứng viên đang hoạt động được xem thông báo.");
        return new ObjectId(user.getId());
    }
    private NotificationDto dto(Document item) {
        return new NotificationDto(item.getString("_id"), item.getString("title"), item.getString("message"), item.getString("link"),
                instant(item.getDate("createdAt")), instant(item.getDate("readAt")));
    }
    private static Instant instant(Date value) { return value == null ? null : value.toInstant(); }
}
