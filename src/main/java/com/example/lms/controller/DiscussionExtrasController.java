package com.example.lms.controller;

import com.example.lms.config.AuthPrincipal;
import com.example.lms.dto.ApiResponse;
import com.example.lms.exception.ApiException;
import com.example.lms.repository.UserRepository;
import com.example.lms.service.DiscussionService;
import jakarta.persistence.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Locale;

/** Attachments and per-user notification preferences for discussions. */
@RestController @RequestMapping("/api/discussions") @RequiredArgsConstructor @Transactional
public class DiscussionExtrasController {
    private static final long MAX_BYTES = 5 * 1024 * 1024;

    private final DiscussionService discussions;
    private final UserRepository users;
    @PersistenceContext private EntityManager db;

    @Entity(name = "DiscussionAttachment") @Table(name = "discussion_attachments")
    public static class Attachment {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
        Long discussionId;
        String authorName;
        String fileName;
        String contentType;
        Instant createdAt = Instant.now();
        @Lob @Column(length = 5 * 1024 * 1024) byte[] data;
    }

    @Entity(name = "DiscussionUnmute") @Table(name = "discussion_unmutes")
    public static class Unmute {
        @Id String id;
        Long userId;
        Long discussionId;
    }

    public record AttachmentItem(Long id, String authorName, String fileName, Instant createdAt) {}
    public record Preference(boolean muted) {}

    @GetMapping("/{id}/attachments")
    public ApiResponse<List<AttachmentItem>> list(@AuthenticationPrincipal AuthPrincipal p, @PathVariable Long id) {
        discussions.messages(p.getId(), id); // throws if the user cannot see the discussion
        List<AttachmentItem> items = db.createQuery(
                        "select a.id, a.authorName, a.fileName, a.createdAt from DiscussionAttachment a "
                                + "where a.discussionId = :id order by a.id", Object[].class)
                .setParameter("id", id).getResultStream()
                .map(r -> new AttachmentItem((Long) r[0], (String) r[1], (String) r[2], (Instant) r[3]))
                .toList();
        return ApiResponse.success("Attachments fetched.", items);
    }

    @PostMapping(value = "/{id}/attachments", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<AttachmentItem> upload(@AuthenticationPrincipal AuthPrincipal p, @PathVariable Long id,
                                              @RequestParam("file") MultipartFile file) throws IOException {
        discussions.messages(p.getId(), id);
        requireManager(p);
        if (file.getSize() > MAX_BYTES) {
            throw new ApiException("File exceeds the 5 MB limit", HttpStatus.BAD_REQUEST);
        }
        byte[] bytes = file.getBytes();
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
        String lower = name.toLowerCase(Locale.ROOT);
        boolean png = lower.endsWith(".png") && starts(bytes, 0x89, 'P', 'N', 'G');
        boolean jpg = (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) && starts(bytes, 0xFF, 0xD8, 0xFF);
        if (!png && !jpg) throw new ApiException("This file type is not supported", HttpStatus.BAD_REQUEST);

        var user = users.findById(p.getId()).orElseThrow();
        Attachment a = new Attachment();
        a.discussionId = id;
        a.authorName = user.getFirstName() + " " + user.getLastName();
        a.fileName = name.length() > 200 ? name.substring(name.length() - 200) : name;
        a.contentType = png ? MediaType.IMAGE_PNG_VALUE : MediaType.IMAGE_JPEG_VALUE;
        a.data = bytes;
        db.persist(a);
        return ApiResponse.success("File uploaded.", new AttachmentItem(a.id, a.authorName, a.fileName, a.createdAt));
    }

    @GetMapping("/{id}/attachments/{attachmentId}")
    public ResponseEntity<byte[]> download(@AuthenticationPrincipal AuthPrincipal p, @PathVariable Long id,
                                           @PathVariable Long attachmentId) {
        discussions.messages(p.getId(), id);
        Attachment a = db.find(Attachment.class, attachmentId);
        if (a == null || !a.discussionId.equals(id)) {
            throw new ApiException("File not found.", HttpStatus.NOT_FOUND);
        }
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(a.contentType)).body(a.data);
    }

    @GetMapping("/notifications/unmuted")
    public ApiResponse<List<Long>> unmuted(@AuthenticationPrincipal AuthPrincipal p) {
        return ApiResponse.success("Preferences fetched.", db.createQuery(
                        "select u.discussionId from DiscussionUnmute u where u.userId = :user", Long.class)
                .setParameter("user", p.getId()).getResultList());
    }

    @PutMapping("/{id}/notifications")
    public ApiResponse<Preference> mute(@AuthenticationPrincipal AuthPrincipal p, @PathVariable Long id,
                                        @RequestBody Preference body) {
        discussions.messages(p.getId(), id);
        requireManager(p);
        String key = p.getId() + ":" + id;
        Unmute row = db.find(Unmute.class, key);
        if (body.muted() && row != null) db.remove(row);
        if (!body.muted() && row == null) {
            row = new Unmute();
            row.id = key;
            row.userId = p.getId();
            row.discussionId = id;
            db.persist(row);
        }
        return ApiResponse.success("Notifications updated.", body);
    }

    private void requireManager(AuthPrincipal p) {
        if (!discussions.list(p.getId()).canManage()) {
            throw new ApiException("You do not have permission.", HttpStatus.FORBIDDEN);
        }
    }

    private static boolean starts(byte[] data, int... magic) {
        if (data.length < magic.length) return false;
        for (int i = 0; i < magic.length; i++) {
            if ((data[i] & 0xFF) != magic[i]) return false;
        }
        return true;
    }
}
