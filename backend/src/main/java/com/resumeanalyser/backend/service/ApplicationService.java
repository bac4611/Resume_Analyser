package com.resumeanalyser.backend.service;

import com.resumeanalyser.backend.exception.ForbiddenException;
import com.resumeanalyser.backend.exception.NotFoundException;
import com.resumeanalyser.backend.model.Application;
import com.resumeanalyser.backend.model.Job;
import com.resumeanalyser.backend.repository.ApplicationRepository;
import com.resumeanalyser.backend.repository.JobRepository;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.bson.types.ObjectId;
import org.springframework.stereotype.Service;

@Service
public class ApplicationService {
    private static final Set<String> ALLOWED_STATUSES = Set.of(
            "applied", "screening", "shortlisted", "interview", "accepted", "rejected");
    private final ApplicationRepository applicationRepository;
    private final JobRepository jobRepository;
    private final RecruiterIdentityService recruiterIdentity;
    private final CandidateNotificationService notifications;

    public ApplicationService(
            ApplicationRepository applicationRepository,
            JobRepository jobRepository,
            RecruiterIdentityService recruiterIdentity,
            CandidateNotificationService notifications) {
        this.applicationRepository = applicationRepository;
        this.jobRepository = jobRepository;
        this.recruiterIdentity = recruiterIdentity;
        this.notifications = notifications;
    }

    public List<Application> getApplicationsByJob(String jobId, String recruiterUserId) {
        ObjectId id = resourceId(jobId, "Job");
        ObjectId recruiterProfileId = recruiterIdentity.requireProfileId(recruiterUserId);
        requireOwnedJob(id, recruiterProfileId);
        return applicationRepository.findByJobId(id);
    }

    public Application updateStatus(String applicationId, String newStatus, String recruiterUserId) {
        ObjectId id = resourceId(applicationId, "Application");
        // Accept older clients, but persist only the status values allowed by MongoDB.
        String storedStatus = switch (newStatus == null ? "" : newStatus) {
            case "pending" -> "applied";
            case "reviewing" -> "screening";
            default -> newStatus;
        };
        if (storedStatus == null || !ALLOWED_STATUSES.contains(storedStatus)) {
            throw new IllegalArgumentException("Invalid application status");
        }
        ObjectId recruiterProfileId = recruiterIdentity.requireProfileId(recruiterUserId);
        ObjectId changedByUserId = recruiterIdentity.requireUserId(recruiterUserId);
        Application application = applicationRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Application not found"));
        if (application.getJobId() == null) {
            throw new NotFoundException("Application job not found");
        }
        Job job = requireOwnedJob(application.getJobId(), recruiterProfileId);
        // Atomic field update preserves unknown document fields and appends history without lost updates.
        Application updated = applicationRepository.updateStatus(
                        id,
                        application.getJobId(),
                        storedStatus,
                        Instant.now(),
                        changedByUserId)
                .orElseThrow(() -> new NotFoundException("Application not found"));
        if ("interview".equals(storedStatus)) notifications.interviewInvitation(updated, job, recruiterUserId);
        else if (Set.of("shortlisted", "accepted", "rejected").contains(storedStatus)) notifications.applicationOutcome(updated, job, recruiterUserId, storedStatus);
        return updated;
    }

    private Job requireOwnedJob(ObjectId id, ObjectId recruiter) {
        Job job = jobRepository.findById(id).orElseThrow(() -> new NotFoundException("Job not found"));
        if (!recruiter.equals(job.getRecruiterId())) {
            throw new ForbiddenException("You cannot manage applications for this job");
        }
        return job;
    }

    private static ObjectId resourceId(String value, String resource) {
        if (value == null || !ObjectId.isValid(value)) {
            throw new IllegalArgumentException(resource + " ID is invalid");
        }
        return new ObjectId(value);
    }
}
