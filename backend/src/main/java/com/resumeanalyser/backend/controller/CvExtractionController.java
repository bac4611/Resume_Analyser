package com.resumeanalyser.backend.controller;

import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import com.resumeanalyser.backend.model.User;
import com.resumeanalyser.backend.service.CvExtractionService;

@RestController
@RequestMapping("/api/candidates/me/cvs")
public class CvExtractionController {
    private final CvExtractionService extraction;
    public CvExtractionController(CvExtractionService extraction) { this.extraction = extraction; }
    @PostMapping("/{id}/analyze")
    public ResponseEntity<Map<String, String>> analyze(@PathVariable String id, Authentication authentication) {
        extraction.request((User) authentication.getPrincipal(), id);
        return ResponseEntity.accepted().header("Cache-Control", "no-store").body(Map.of("status", "pending"));
    }
}
