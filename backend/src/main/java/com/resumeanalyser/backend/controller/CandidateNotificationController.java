package com.resumeanalyser.backend.controller;

import com.resumeanalyser.backend.dto.candidate.NotificationDto;
import com.resumeanalyser.backend.exception.BadRequestException;
import com.resumeanalyser.backend.model.User;
import com.resumeanalyser.backend.service.CandidateNotificationService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/candidates/me/notifications")
public class CandidateNotificationController {
    private final CandidateNotificationService notifications;
    public CandidateNotificationController(CandidateNotificationService notifications) { this.notifications = notifications; }
    @GetMapping
    public ResponseEntity<NotificationDto.Inbox> inbox(@RequestParam(defaultValue = "20") int limit, Authentication authentication) {
        if (limit < 1 || limit > 50) throw new BadRequestException("Giới hạn phải từ 1 đến 50.");
        return ResponseEntity.ok().header("Cache-Control", "no-store").body(notifications.inbox((User) authentication.getPrincipal(), limit));
    }
    @PatchMapping("/{id}/read")
    public ResponseEntity<NotificationDto> markRead(@PathVariable String id, Authentication authentication) {
        return ResponseEntity.ok().header("Cache-Control", "no-store").body(notifications.markRead((User) authentication.getPrincipal(), id));
    }
}
