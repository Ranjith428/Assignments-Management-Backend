package com.example.lms.service;

import com.example.lms.dto.AssignmentDto.*;
import com.example.lms.entity.AssignmentEntity;
import com.example.lms.entity.AssignmentSubmissionEntity;
import com.example.lms.exception.ApiException;
import com.example.lms.repository.*;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.*;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
@RequiredArgsConstructor
@Transactional
public class AssignmentService {
    private static final int MAX_ATTEMPTS = 3;
    private static final long MAX_FILE = 10L * 1024 * 1024;
    /** Deliberately outside /uploads/**, which is public. */
    private static final Path DIR = Paths.get("assignment-files");

    private final AssignmentRepository assignments;
    private final AssignmentSubmissionRepository submissions;
    private final CourseAccessService access;
    private final UserRepository users;

    public List<Summary> list(Long courseId) {
        access.requireReadableCourse(courseId);
        return assignments.findByCourseIdOrderByDueAt(courseId).stream()
                .map(a -> new Summary(a.getId(), a.getTitle(), a.getDueAt())).toList();
    }

    public Summary create(Long userId, Long courseId, CreateRequest r) {
        requireManager(userId);
        access.requireCourseInOrganization(courseId);
        AssignmentEntity a = new AssignmentEntity();
        a.setCourseId(courseId);
        a.setTitle(r.title().trim());
        a.setDueAt(r.dueAt());
        a.setQuestions(new ArrayList<>(r.questions()));
        assignments.save(a);
        return new Summary(a.getId(), a.getTitle(), a.getDueAt());
    }

    public View view(Long userId, Long id) {
        AssignmentEntity a = require(id);
        return toView(a, latest(userId, id));
    }

    public View start(Long userId, Long id) {
        AssignmentEntity a = require(id);
        requireOpen(a);
        AssignmentSubmissionEntity last = latest(userId, id);
        if (last != null && "IN_PROGRESS".equals(last.getStatus())) return toView(a, last);
        if (last != null && last.getAttemptNo() >= MAX_ATTEMPTS) throw conflict("No attempts left.");
        AssignmentSubmissionEntity s = new AssignmentSubmissionEntity();
        s.setAssignmentId(id);
        s.setUserId(userId);
        s.setAttemptNo(last == null ? 1 : last.getAttemptNo() + 1);
        s.setStatus("IN_PROGRESS");
        s.setStartedAt(Instant.now());
        return toView(a, submissions.save(s));
    }

    public View upload(Long userId, Long id, int question, MultipartFile file) {
        AssignmentEntity a = require(id);
        requireOpen(a);
        AssignmentSubmissionEntity s = active(userId, id);
        requireQuestion(a, question);
        String name = Optional.ofNullable(file.getOriginalFilename()).orElse("");
        name = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1);
        if (name.length() > 200) name = name.substring(name.length() - 200);
        if (file.getSize() > MAX_FILE) throw bad("The selected file exceeds the 10 MB limit. Please upload a smaller file.");
        try {
            byte[] head;
            try (InputStream in = file.getInputStream()) { head = in.readNBytes(4); }
            String hex = HexFormat.of().formatHex(head);
            String lower = name.toLowerCase(Locale.ROOT);
            boolean valid = lower.endsWith(".pdf") && hex.equals("25504446")
                    || lower.endsWith(".docx") && hex.equals("504b0304")
                    || lower.endsWith(".doc") && hex.equals("d0cf11e0");
            if (!valid) throw bad("This file type is not supported. Upload a PDF, DOC or DOCX file.");
            Files.createDirectories(DIR);
            String stored = UUID.randomUUID().toString();
            try (InputStream in = file.getInputStream()) { Files.copy(in, DIR.resolve(stored)); }
            var answer = s.getAnswers().computeIfAbsent(question, k -> new AssignmentSubmissionEntity.Answer());
            delete(answer.getStoredName());
            answer.setFileName(name);
            answer.setStoredName(stored);
        } catch (IOException e) {
            throw new ApiException("Upload failed. Please try again.", HttpStatus.INTERNAL_SERVER_ERROR);
        }
        return toView(a, s);
    }

    public View removeFile(Long userId, Long id, int question) {
        AssignmentEntity a = require(id);
        AssignmentSubmissionEntity s = active(userId, id);
        var answer = s.getAnswers().get(question);
        if (answer != null) {
            delete(answer.getStoredName());
            answer.setFileName(null);
            answer.setStoredName(null);
        }
        return toView(a, s);
    }

    public View submit(Long userId, Long id, SubmitRequest r) {
        AssignmentEntity a = require(id);
        requireOpen(a);
        AssignmentSubmissionEntity s = active(userId, id);
        r.answers().forEach((q, text) -> {
            requireQuestion(a, q);
            if (text != null && text.length() > 5000)
                throw bad("Your answer exceeds the allowed character limit. Please shorten your response.");
            s.getAnswers().computeIfAbsent(q, k -> new AssignmentSubmissionEntity.Answer()).setAnswerText(text);
        });
        boolean empty = s.getAnswers().values().stream().allMatch(x ->
                x.getStoredName() == null && (x.getAnswerText() == null || x.getAnswerText().isBlank()));
        if (empty) throw bad("Type an answer or choose a file before submitting.");
        s.setStatus("SUBMITTED");
        s.setSubmittedAt(Instant.now());
        return toView(a, s);
    }

    public View cancel(Long userId, Long id) {
        AssignmentEntity a = require(id);
        AssignmentSubmissionEntity s = active(userId, id);
        s.getAnswers().values().forEach(x -> delete(x.getStoredName()));
        submissions.delete(s);
        submissions.flush();
        return toView(a, latest(userId, id));
    }

    public List<Submission> submissions(Long userId, Long id) {
        requireManager(userId);
        require(id);
        return submissions.findByAssignmentId(id).stream()
                .filter(s -> !"IN_PROGRESS".equals(s.getStatus())).map(this::toDto).toList();
    }

    public Submission review(Long userId, Long submissionId, ReviewRequest r) {
        AssignmentSubmissionEntity s = forReviewer(userId, submissionId);
        s.setScore(r.score());
        s.setPassed(r.passed());
        s.setFeedback(r.feedback());
        s.setStatus("REVIEWED");
        return toDto(s);
    }

    public record Download(Resource resource, String name) {}

    public Download download(Long userId, Long submissionId, int question) {
        var answer = forReviewer(userId, submissionId).getAnswers().get(question);
        if (answer == null || answer.getStoredName() == null) throw notFound("File not found.");
        return new Download(new FileSystemResource(DIR.resolve(answer.getStoredName())), answer.getFileName());
    }

    private AssignmentSubmissionEntity forReviewer(Long userId, Long submissionId) {
        requireManager(userId);
        AssignmentSubmissionEntity s = submissions.lockById(submissionId)
                .orElseThrow(() -> notFound("Submission not found."));
        require(s.getAssignmentId()); // same organization only
        if ("IN_PROGRESS".equals(s.getStatus())) throw conflict("This attempt is not submitted yet.");
        return s;
    }

    /** Also enforces enrollment, so revoked access is rejected on every call. */
    private AssignmentEntity require(Long id) {
        AssignmentEntity a = assignments.findById(id)
                .orElseThrow(() -> notFound("This assignment is no longer available."));
        access.requireReadableCourse(a.getCourseId());
        return a;
    }

    private void requireManager(Long userId) {
        if (!users.findById(userId).map(access::isManager).orElse(false))
            throw new ApiException("You do not have permission to manage assignments.", HttpStatus.FORBIDDEN);
    }

    private AssignmentSubmissionEntity latest(Long userId, Long id) {
        return submissions.findFirstByAssignmentIdAndUserIdOrderByAttemptNoDesc(id, userId).orElse(null);
    }

    private AssignmentSubmissionEntity active(Long userId, Long id) {
        AssignmentSubmissionEntity s = latest(userId, id);
        if (s != null) s = submissions.lockById(s.getId()).orElse(null);
        if (s == null || !"IN_PROGRESS".equals(s.getStatus())) throw conflict("This assignment is already submitted or cancelled.");
        return s;
    }

    private void requireOpen(AssignmentEntity a) {
        if (!Instant.now().isBefore(a.getDueAt())) throw conflict("Assignment is closed because the due date has passed.");
    }

    private void requireQuestion(AssignmentEntity a, Integer q) {
        if (q == null || q < 0 || q >= a.getQuestions().size()) throw bad("Unknown question.");
    }

    private void delete(String stored) {
        if (stored == null) return;
        try { Files.deleteIfExists(DIR.resolve(stored)); } catch (IOException ignored) { /* orphan file only */ }
    }

    private View toView(AssignmentEntity a, AssignmentSubmissionEntity s) {
        return new View(a.getId(), a.getTitle(), a.getDueAt(), Instant.now().isBefore(a.getDueAt()),
                MAX_ATTEMPTS, List.copyOf(a.getQuestions()), s == null ? null : toDto(s));
    }

    private Submission toDto(AssignmentSubmissionEntity s) {
        Map<Integer, String> texts = new HashMap<>(), files = new HashMap<>();
        s.getAnswers().forEach((q, x) -> {
            if (x.getAnswerText() != null) texts.put(q, x.getAnswerText());
            if (x.getFileName() != null) files.put(q, x.getFileName());
        });
        Instant end = s.getSubmittedAt() != null ? s.getSubmittedAt() : Instant.now();
        return new Submission(s.getId(), s.getUserId(), s.getAttemptNo(), s.getStatus(),
                Duration.between(s.getStartedAt(), end).toSeconds(), s.getSubmittedAt(),
                s.getScore(), s.getPassed(), s.getFeedback(), texts, files);
    }

    private static ApiException bad(String m) { return new ApiException(m, HttpStatus.BAD_REQUEST); }
    private static ApiException conflict(String m) { return new ApiException(m, HttpStatus.CONFLICT); }
    private static ApiException notFound(String m) { return new ApiException(m, HttpStatus.NOT_FOUND); }
}
