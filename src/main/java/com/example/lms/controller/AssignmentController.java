package com.example.lms.controller;

import com.example.lms.config.AuthPrincipal;
import com.example.lms.dto.ApiResponse;
import com.example.lms.dto.AssignmentDto.*;
import com.example.lms.service.AssignmentService;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class AssignmentController {
    private final AssignmentService service;

    @GetMapping("/courses/{courseId}/assignments")
    public ApiResponse<List<Summary>> list(@PathVariable("courseId") Long courseId) {
        return ok(service.list(courseId));
    }

    @PostMapping("/courses/{courseId}/assignments")
    public ApiResponse<Detail> create(@AuthenticationPrincipal AuthPrincipal p,
            @PathVariable("courseId") Long courseId, @Valid @RequestBody SaveRequest body) {
        return ApiResponse.success("Assignment saved successfully.", service.create(p.getId(), courseId, body));
    }

    @GetMapping("/assignments/{id}/manage")
    public ApiResponse<Detail> detail(@AuthenticationPrincipal AuthPrincipal p, @PathVariable("id") Long id) {
        return ok(service.detail(p.getId(), id));
    }

    @PutMapping("/assignments/{id}")
    public ApiResponse<Detail> update(@AuthenticationPrincipal AuthPrincipal p, @PathVariable("id") Long id,
            @Valid @RequestBody SaveRequest body) {
        return ApiResponse.success("Assignment saved successfully.", service.update(p.getId(), id, body));
    }

    @DeleteMapping("/assignments/{id}")
    public ApiResponse<Void> delete(@AuthenticationPrincipal AuthPrincipal p, @PathVariable("id") Long id) {
        service.delete(p.getId(), id);
        return ApiResponse.success("Assignment deleted.");
    }

    @PostMapping(value = "/courses/{courseId}/assignment-files", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<FileRef> uploadFile(@AuthenticationPrincipal AuthPrincipal p,
            @PathVariable("courseId") Long courseId, @RequestPart("file") MultipartFile file) {
        return ok(service.uploadFile(p.getId(), courseId, file));
    }

    @GetMapping("/courses/{courseId}/assignment-files/{fileId}")
    public ResponseEntity<Resource> builderFile(@AuthenticationPrincipal AuthPrincipal p,
            @PathVariable("courseId") Long courseId, @PathVariable("fileId") String fileId) {
        return attachment(service.builderFile(p.getId(), courseId, fileId));
    }

    @GetMapping("/assignments/{id}/questions/{q}/file")
    public ResponseEntity<Resource> questionFile(@PathVariable("id") Long id, @PathVariable("q") int q) {
        return attachment(service.questionFile(id, q));
    }

    @GetMapping("/assignments/{id}")
    public ApiResponse<View> view(@AuthenticationPrincipal AuthPrincipal p, @PathVariable("id") Long id) {
        return ok(service.view(p.getId(), id));
    }

    @PostMapping("/assignments/{id}/start")
    public ApiResponse<View> start(@AuthenticationPrincipal AuthPrincipal p, @PathVariable("id") Long id) {
        return ok(service.start(p.getId(), id));
    }

    @PostMapping(value = "/assignments/{id}/files/{q}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<View> upload(@AuthenticationPrincipal AuthPrincipal p, @PathVariable("id") Long id,
            @PathVariable("q") int q, @RequestPart("file") MultipartFile file) {
        return ok(service.upload(p.getId(), id, q, file));
    }

    @DeleteMapping("/assignments/{id}/files/{q}")
    public ApiResponse<View> removeFile(@AuthenticationPrincipal AuthPrincipal p, @PathVariable("id") Long id,
            @PathVariable("q") int q) {
        return ok(service.removeFile(p.getId(), id, q));
    }

    @PostMapping("/assignments/{id}/submit")
    public ApiResponse<View> submit(@AuthenticationPrincipal AuthPrincipal p, @PathVariable("id") Long id,
            @Valid @RequestBody SubmitRequest body) {
        return ok(service.submit(p.getId(), id, body));
    }

    @PostMapping("/assignments/{id}/cancel")
    public ApiResponse<View> cancel(@AuthenticationPrincipal AuthPrincipal p, @PathVariable("id") Long id) {
        return ok(service.cancel(p.getId(), id));
    }

    @GetMapping("/assignments/{id}/submissions")
    public ApiResponse<List<Submission>> submissions(@AuthenticationPrincipal AuthPrincipal p, @PathVariable("id") Long id) {
        return ok(service.submissions(p.getId(), id));
    }

    @PutMapping("/assignments/submissions/{sid}/review")
    public ApiResponse<Submission> review(@AuthenticationPrincipal AuthPrincipal p, @PathVariable("sid") Long sid,
            @Valid @RequestBody ReviewRequest body) {
        return ok(service.review(p.getId(), sid, body));
    }

    @GetMapping("/assignments/submissions/{sid}/files/{q}")
    public ResponseEntity<Resource> download(@AuthenticationPrincipal AuthPrincipal p, @PathVariable("sid") Long sid,
            @PathVariable("q") int q) {
        return attachment(service.download(p.getId(), sid, q));
    }

    private static ResponseEntity<Resource> attachment(AssignmentService.Download file) {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(file.name(), java.nio.charset.StandardCharsets.UTF_8).build().toString())
                .body(file.resource());
    }

    private static <T> ApiResponse<T> ok(T data) { return ApiResponse.success("OK", data); }
}
