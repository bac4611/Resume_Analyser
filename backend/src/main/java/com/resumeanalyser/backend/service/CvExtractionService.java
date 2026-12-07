package com.resumeanalyser.backend.service;

import java.nio.file.*;
import java.time.Instant;
import java.util.UUID;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.query.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import com.resumeanalyser.backend.exception.*;
import com.resumeanalyser.backend.model.*;
import com.resumeanalyser.backend.repository.CandidateProfileRepository;

@Service
public class CvExtractionService {
    static final String JOBS = "cv_extraction_jobs";
    private final MongoTemplate mongo;
    private final GeminiCvClient gemini;
    private final CandidateProfileRepository profiles;
    private final Path uploadRoot;
    public CvExtractionService(MongoTemplate mongo, GeminiCvClient gemini, CandidateProfileRepository profiles,
            @Value("${app.upload.dir:uploads/resumes}") String uploadDir) {
        this.mongo = mongo; this.gemini = gemini; this.profiles = profiles;
        this.uploadRoot = Path.of(uploadDir).toAbsolutePath().normalize();
    }
    public void request(User user, String id) {
        if (user == null || !"candidate".equals(user.getRole()) || !"active".equals(user.getStatus())) throw new ForbiddenException("Chỉ ứng viên được phân tích CV của mình.");
        if (!ObjectId.isValid(id)) throw new BadRequestException("CV không hợp lệ.");
        var profile = profiles.findByUserId(new ObjectId(user.getId())).orElseThrow(() -> new NotFoundException("Chưa có hồ sơ ứng viên."));
        Cv cv = mongo.findOne(Query.query(Criteria.where("_id").is(new ObjectId(id)).and("candidateId").is(profile.getId())), Cv.class);
        if (cv == null) throw new NotFoundException("Không tìm thấy CV của bạn.");
        if (!gemini.configured()) throw new BadRequestException("GEMINI_NOT_CONFIGURED", "Backend chưa được cấu hình Gemini API key. Hãy đặt GEMINI_API_KEY trong .env và khởi động lại backend.");
        queue(cv.getId());
    }
    public void uploaded(ObjectId id) {
        if (!gemini.configured()) return;
        // Upload remains usable even if the queue is temporarily unavailable; candidate can explicitly retry.
        try { queue(id); } catch (RuntimeException ignored) { }
    }
    private void queue(ObjectId id) {
        Instant now = Instant.now();
        Query available = Query.query(Criteria.where("_id").is(id).orOperator(
                Criteria.where("requestedAt").exists(false), Criteria.where("requestedAt").lt(now.minusSeconds(180))));
        try {
            Document job = mongo.findAndModify(available, new Update().set("status", "pending").set("requestedAt", now)
                    .set("attempts", 0).set("nextAttemptAt", now).unset("leaseUntil").unset("claim"),
                    FindAndModifyOptions.options().upsert(true).returnNew(true), Document.class, JOBS);
            if (job != null) mongo.updateFirst(Query.query(Criteria.where("_id").is(id)),
                    new Update().set("parseInfo.status", "pending").unset("parseInfo.error"), Cv.class);
        } catch (org.springframework.dao.DuplicateKeyException busy) {
            throw new ConflictException("CV_ANALYSIS_BUSY", "CV đang phân tích hoặc vừa được yêu cầu. Vui lòng chờ tối đa 3 phút trước khi thử lại.");
        }
    }

    @Scheduled(fixedDelayString = "${app.gemini.poll-ms:3000}", initialDelayString = "${app.gemini.poll-ms:3000}")
    public void dispatch() {
        if (!gemini.configured()) return;
        Instant now = Instant.now();
        Query available = Query.query(new Criteria().orOperator(new Criteria().andOperator(Criteria.where("status").is("pending"),
                    new Criteria().orOperator(Criteria.where("nextAttemptAt").exists(false), Criteria.where("nextAttemptAt").lte(now))),
                    new Criteria().andOperator(Criteria.where("status").is("processing"), Criteria.where("leaseUntil").lt(now))));
        String claim = UUID.randomUUID().toString();
        Document job = mongo.findAndModify(available, new Update().set("status", "processing").set("claim", claim)
                .set("leaseUntil", now.plusSeconds(180)).inc("attempts", 1),
                FindAndModifyOptions.options().returnNew(true), Document.class, JOBS);
        if (job == null) return;
        ObjectId id = job.getObjectId("_id");
        Query owned = Query.query(Criteria.where("_id").is(id).and("claim").is(claim));
        try {
            if (job.getInteger("attempts") > 3) throw new GeminiCvClient.Failure("CV_ANALYSIS_INTERRUPTED");
            Cv cv = mongo.findById(id, Cv.class);
            if (cv == null) { mongo.remove(owned, JOBS); return; }
            if (cv.getSource() == null || cv.getSource().getFileUrl() == null) throw new GeminiCvClient.Failure("CV_FILE_UNAVAILABLE");
            Path path = Path.of(cv.getSource().getFileUrl()).toAbsolutePath().normalize();
            if (!path.startsWith(uploadRoot) || !Files.isRegularFile(path) || Files.size(path) > 5 * 1024 * 1024) throw new GeminiCvClient.Failure("CV_FILE_UNAVAILABLE");
            byte[] pdf = Files.readAllBytes(path);
            if (pdf.length < 5 || !new String(pdf, 0, 5, java.nio.charset.StandardCharsets.US_ASCII).equals("%PDF-")) throw new GeminiCvClient.Failure("CV_FILE_INVALID");
            Document extracted = gemini.extract(pdf);
            Update update = new Update().set("parseInfo.status", "completed").set("parseInfo.parsedAt", Instant.now())
                    .set("parseInfo.parserVersion", gemini.version()).unset("parseInfo.error").set("updatedAt", Instant.now());
            extracted.forEach(update::set);
            mongo.updateFirst(Query.query(Criteria.where("_id").is(id)), update, Cv.class);
            mongo.updateFirst(owned, new Update().set("status", "completed").unset("leaseUntil"), JOBS);
        } catch (Exception failure) {
            String code = failure instanceof GeminiCvClient.Failure ? failure.getMessage() : "CV_ANALYSIS_FAILED";
            boolean retry = java.util.Set.of("GEMINI_BUSY", "GEMINI_UNAVAILABLE", "GEMINI_CONNECTION_FAILED", "GEMINI_TIMEOUT").contains(code) && job.getInteger("attempts") < 3;
            mongo.updateFirst(Query.query(Criteria.where("_id").is(id)), new Update().set("parseInfo.status", retry ? "pending" : "failed")
                    .set("parseInfo.error", code).set("updatedAt", Instant.now()), Cv.class);
            mongo.updateFirst(owned, new Update().set("status", retry ? "pending" : "failed").set("errorCode", code)
                    .set("nextAttemptAt", Instant.now().plusSeconds(30L * job.getInteger("attempts"))).unset("leaseUntil"), JOBS);
        }
    }
}
