package com.resumeanalyser.backend.dto.candidate;

import java.time.Instant;
import java.util.List;

public record NotificationDto(String id, String title, String message, String link, Instant createdAt, Instant readAt) {
    public record Inbox(List<NotificationDto> content, long unreadCount) {}
}
