package com.example.lms.service;

import com.example.lms.dto.AssignmentDto.*;
import com.example.lms.entity.AssignmentEntity;
import com.example.lms.entity.AssignmentFileEntity;
import com.example.lms.entity.AssignmentSubmissionEntity;
import com.example.lms.exception.ApiException;
import com.example.lms.util.AfterCommit;
import com.example.lms.repository.*;
import java.io.IOException;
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
    /** Deliberately outside /uploads/**, which is public. */
    private static final Path DIR = Paths.get("assignment-files");

    private final AssignmentRepository assignments;
    private final AssignmentSubmissionRepository submissions;
    private final CourseAccessService access;
    private final UserRepository users;
    private final AssignmentFileRepository uploads;

    public List<Summary> list(Long courseId) {
        access.requireReadableCourse(courseId);
        return assignments.findByCourseIdOrderByDueAt(courseId).stream()
                .map(a -> new Summary(a.getId(), a.getTitle(), a.getDueAt(), a.getSectionId())).toList();
    }

    // ---------- Admin / Instructor: build the assignment ----------

    public Detail create(Long userId, Long courseId, SaveRequest r) {
        requireManager(userId);
        access.requireCourseInOrganization(courseId);
        validate(r);
        AssignmentEntity a = r.requestKey() == null ? null
                : assignments.findFirstByCourseIdAndRequestKey(courseId, r.requestKey()).orElse(null);
        if (a != null) return save(a, r); // retry of a create whose response was lost
        a = new AssignmentEntity();
        a.setCourseId(courseId);
        a.setTitle(nextTitle(courseId));
        a.setRequestKey(r.requestKey());
        a.setRevision(0);
        assignments.save(a);
        return save(a, r);
    }

    public Detail detail(Long userId, Long id) {
        requireManager(userId);
        return toDetail(require(id));
    }

    public Detail update(Long userId, Long id, SaveRequest r) {
        requireManager(userId);
        AssignmentEntity a = lock(id);
        if (r.revision() == null || r.revision() != revision(a))
            throw conflict("This assignment was changed by someone else. Refresh the page before saving again.");
        validate(r);
        if (!submissions.findByAssignmentId(id).isEmpty() && changesQuestions(a, r))
            throw conflict("Learners have already started this assignment, so its questions, reply method "
                    + "and points can no longer change.");
        return save(a, r);
    }

    public void delete(Long userId, Long id) {
        requireManager(userId);
        AssignmentEntity a = lock(id);
        var attempts = submissions.findByAssignmentId(id);
        attempts.forEach(s -> s.getAnswers().values().forEach(x -> deleteAfterCommit(x.getStoredName())));
        submissions.deleteAll(attempts);
        uploads.findByAssignmentId(id).forEach(this::discard);
        assignments.delete(a);
    }

    public FileRef uploadFile(Long userId, Long courseId, MultipartFile file) {
        requireManager(userId);
        access.requireCourseInOrganization(courseId);
        var checked = AssignmentFileValidator.check(file);
        AssignmentFileEntity f = newUpload(courseId, checked.name(), checked.bytes().length);
        try {
            Files.createDirectories(DIR);
            Files.write(DIR.resolve(f.getId()), checked.bytes());
        } catch (IOException e) {
            throw uploadFailed();
        }
        uploads.save(f);
        return ref(f.getId());
    }

    public Download builderFile(Long userId, Long courseId, String fileId) {
        requireManager(userId);
        access.requireCourseInOrganization(courseId);
        AssignmentFileEntity f = uploads.findById(fileId).filter(x -> x.getCourseId().equals(courseId))
                .orElseThrow(() -> notFound("The uploaded file is unavailable."));
        return stored(f.getId(), f.getFileName(), "The uploaded file is unavailable.");
    }

    // ---------- learner ----------

    public Download questionFile(Long id, int question) {
        AssignmentEntity a = require(id);
        requireQuestion(a, question);
        String fileId = a.getQuestions().get(question).getQuestionFileId();
        String missing = "The uploaded question file is unavailable.";
        AssignmentFileEntity f = Optional.ofNullable(fileId).flatMap(uploads::findById)
                .orElseThrow(() -> notFound(missing));
        return stored(f.getId(), f.getFileName(), missing);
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
        if (!fileReply(a)) throw bad("This assignment does not accept file answers.");
        var checked = AssignmentFileValidator.check(file);
        try {
            Files.createDirectories(DIR);
            String stored = UUID.randomUUID().toString();
            Files.write(DIR.resolve(stored), checked.bytes());
            var answer = s.getAnswers().computeIfAbsent(question, k -> new AssignmentSubmissionEntity.Answer());
            delete(answer.getStoredName());
            answer.setFileName(checked.name());
            answer.setStoredName(stored);
        } catch (IOException e) {
            throw uploadFailed();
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
                throw bad("Answer cannot exceed 5000 characters.");
            if (!textReply(a) && text != null && !text.isBlank())
                throw bad("This assignment does not accept text answers.");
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
        int max = maxScore(require(s.getAssignmentId()));
        if (r.score() > max) throw bad("Score must be between 0 and " + max + ".");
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

    /** "Assignment Management N", never reusing a number that is still in the course. */
    private String nextTitle(Long courseId) {
        String prefix = "Assignment Management ";
        int last = assignments.findByCourseIdOrderByDueAt(courseId).stream().map(AssignmentEntity::getTitle)
                .filter(t -> t.startsWith(prefix) && t.substring(prefix.length()).matches("\\d{1,6}"))
                .mapToInt(t -> Integer.parseInt(t.substring(prefix.length()))).max().orElse(0);
        return prefix + (last + 1);
    }

    private static void validate(SaveRequest r) {
        if (!r.textReply() && !r.fileReply())
            throw bad("Select at least one reply method (Text Assignment or Upload Assignment).");
        for (int i = 0; i < r.questions().size(); i++) {
            QuestionRequest q = r.questions().get(i);
            if (clean(q.text()).isEmpty() && q.questionFileId() == null)
                throw bad("Question " + (i + 1) + ": Enter the question text or upload a question file.");
        }
    }

    private boolean changesQuestions(AssignmentEntity a, SaveRequest r) {
        if (r.textReply() != textReply(a) || r.fileReply() != fileReply(a)) return true;
        Integer points = r.points() == null ? null : r.points().intValueExact();
        if (!Objects.equals(points, a.getPoints()) || r.questions().size() != a.getQuestions().size()) return true;
        for (int i = 0; i < r.questions().size(); i++) {
            var now = a.getQuestions().get(i);
            var next = r.questions().get(i);
            if (!clean(now.getText()).equals(clean(next.text()))
                    || !Objects.equals(now.getQuestionFileId(), next.questionFileId())) return true;
        }
        return false;
    }

    private Detail save(AssignmentEntity a, SaveRequest r) {
        // an unchanged old due date may be kept while editing
        if (r.dueAt() != null && !r.dueAt().equals(a.getDueAt()) && !r.dueAt().isAfter(Instant.now()))
            throw bad("Due date cannot be in the past.");
        a.setDueAt(r.dueAt());
        if (a.getSectionId() == null) a.setSectionId(r.sectionId()); // stays where it was first added
        a.setPoints(r.points() == null ? null : r.points().intValueExact());
        a.setTextReply(r.textReply());
        a.setFileReply(r.fileReply());

        Set<String> used = new HashSet<>();
        List<AssignmentEntity.Question> questions = new ArrayList<>();
        for (QuestionRequest q : r.questions()) {
            String model = r.textReply() && q.modelAnswer() != null && !q.modelAnswer().isBlank()
                    ? q.modelAnswer() : null;
            questions.add(new AssignmentEntity.Question(clean(q.text()), attach(a, q.questionFileId(), used),
                    model, r.fileReply() ? attach(a, q.answerFileId(), used) : null));
        }
        a.getQuestions().clear();
        a.getQuestions().addAll(questions);
        a.setRevision(revision(a) + 1);
        uploads.findByAssignmentId(a.getId()).stream().filter(f -> !used.contains(f.getId())).toList()
                .forEach(this::discard);
        return toDetail(a);
    }

    /** Every question gets its own copy of a file, so deleting one question never affects another. */
    private String attach(AssignmentEntity a, String fileId, Set<String> used) {
        if (fileId == null) return null;
        AssignmentFileEntity f = uploads.findById(fileId)
                .filter(x -> x.getCourseId().equals(a.getCourseId())
                        && (x.getAssignmentId() == null || x.getAssignmentId().equals(a.getId())))
                .orElseThrow(() -> bad("An uploaded file is unavailable. Upload it again."));
        if (used.contains(fileId)) {
            AssignmentFileEntity copy = newUpload(f.getCourseId(), f.getFileName(), f.getSize());
            try {
                Files.copy(DIR.resolve(f.getId()), DIR.resolve(copy.getId()));
            } catch (IOException e) {
                throw bad("An uploaded file is unavailable. Upload it again.");
            }
            f = uploads.save(copy);
        }
        f.setAssignmentId(a.getId());
        used.add(f.getId());
        return f.getId();
    }

    private static AssignmentFileEntity newUpload(Long courseId, String name, long size) {
        AssignmentFileEntity f = new AssignmentFileEntity();
        f.setId(UUID.randomUUID().toString());
        f.setCourseId(courseId);
        f.setFileName(name);
        f.setSize(size);
        return f;
    }

    private void discard(AssignmentFileEntity f) {
        deleteAfterCommit(f.getId());
        uploads.delete(f);
    }

    /** Files go only once the database change is committed. */
    private void deleteAfterCommit(String stored) {
        if (stored != null) AfterCommit.runAsync(() -> delete(stored));
    }

    private static Download stored(String stored, String name, String missing) {
        Path path = DIR.resolve(stored);
        if (!Files.isReadable(path)) throw notFound(missing);
        return new Download(new FileSystemResource(path), name);
    }

    private FileRef ref(String fileId) {
        if (fileId == null) return null;
        return uploads.findById(fileId)
                .map(f -> new FileRef(f.getId(), f.getFileName(), f.getSize(), Files.isReadable(DIR.resolve(f.getId()))))
                .orElse(new FileRef(fileId, "Unavailable file", 0, false));
    }

    private Detail toDetail(AssignmentEntity a) {
        return new Detail(a.getId(), a.getTitle(), revision(a), textReply(a), fileReply(a), a.getPoints(), a.getDueAt(),
                submissions.findByAssignmentId(a.getId()).size(),
                a.getQuestions().stream().map(q -> new QuestionDetail(q.getText(), ref(q.getQuestionFileId()),
                        q.getModelAnswer(), ref(q.getAnswerFileId()))).toList());
    }

    private AssignmentEntity lock(Long id) {
        AssignmentEntity a = assignments.lockById(id)
                .orElseThrow(() -> notFound("This assignment is no longer available."));
        access.requireReadableCourse(a.getCourseId()); // same organization only
        return a;
    }

    private static String clean(String text) { return text == null ? "" : text.replace("\r\n", "\n").trim(); }
    private static int revision(AssignmentEntity a) { return a.getRevision() == null ? 0 : a.getRevision(); }
    private static boolean textReply(AssignmentEntity a) { return !Boolean.FALSE.equals(a.getTextReply()); }
    private static boolean fileReply(AssignmentEntity a) { return !Boolean.FALSE.equals(a.getFileReply()); }
    private static boolean isOpen(AssignmentEntity a) { return a.getDueAt() == null || Instant.now().isBefore(a.getDueAt()); }
    private static int maxScore(AssignmentEntity a) {
        return a.getPoints() == null ? 100 : a.getPoints() * a.getQuestions().size();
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
        if (!isOpen(a)) throw conflict("Assignment is closed because the due date has passed.");
    }

    private void requireQuestion(AssignmentEntity a, Integer q) {
        if (q == null || q < 0 || q >= a.getQuestions().size()) throw bad("Unknown question.");
    }

    private void delete(String stored) {
        if (stored == null) return;
        try { Files.deleteIfExists(DIR.resolve(stored)); } catch (IOException ignored) { /* orphan file only */ }
    }

    private View toView(AssignmentEntity a, AssignmentSubmissionEntity s) {
        Map<Integer, String> questionFiles = new HashMap<>();
        for (int i = 0; i < a.getQuestions().size(); i++) {
            String fileId = a.getQuestions().get(i).getQuestionFileId();
            if (fileId != null) questionFiles.put(i, ref(fileId).name());
        }
        return new View(a.getId(), a.getTitle(), a.getDueAt(), isOpen(a), MAX_ATTEMPTS, textReply(a), fileReply(a),
                maxScore(a), a.getQuestions().stream().map(AssignmentEntity.Question::getText).toList(),
                questionFiles, s == null ? null : toDto(s));
    }

    private Submission toDto(AssignmentSubmissionEntity s) {
        Map<Integer, String> texts = new HashMap<>(), files = new HashMap<>();
        s.getAnswers().forEach((q, x) -> {
            if (x.getAnswerText() != null) texts.put(q, x.getAnswerText());
            if (x.getFileName() != null) files.put(q, x.getFileName());
        });
        Instant end = s.getSubmittedAt() != null ? s.getSubmittedAt() : Instant.now();
        String learner = users.findById(s.getUserId())
                .map(u -> (Objects.toString(u.getFirstName(), "") + " " + Objects.toString(u.getLastName(), "")).trim())
                .filter(n -> !n.isEmpty()).orElse("Learner " + s.getUserId());
        return new Submission(s.getId(), s.getUserId(), learner, s.getAttemptNo(), s.getStatus(),
                Duration.between(s.getStartedAt(), end).toSeconds(), s.getSubmittedAt(),
                s.getScore(), s.getPassed(), s.getFeedback(), texts, files);
    }

    private static ApiException uploadFailed() {
        return new ApiException("The file could not be uploaded. Try again.", HttpStatus.INTERNAL_SERVER_ERROR);
    }

    private static ApiException bad(String m) { return new ApiException(m, HttpStatus.BAD_REQUEST); }
    private static ApiException conflict(String m) { return new ApiException(m, HttpStatus.CONFLICT); }
    private static ApiException notFound(String m) { return new ApiException(m, HttpStatus.NOT_FOUND); }
}
