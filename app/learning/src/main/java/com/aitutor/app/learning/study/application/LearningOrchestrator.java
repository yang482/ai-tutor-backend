package com.aitutor.app.learning.study.application;

import com.aitutor.context.catalog.LearningSubject;
import com.aitutor.context.catalog.SubjectAvailability;
import com.aitutor.context.learning.LearningException;
import com.aitutor.context.learning.conversation.ConversationMessage;
import com.aitutor.context.learning.problem.Problem;
import com.aitutor.context.learning.problem.ProblemAttempt;
import com.aitutor.context.learning.problem.ProblemHint;
import com.aitutor.context.learning.problem.ProblemImageStoragePort;
import com.aitutor.context.learning.problem.ProblemPhotoNormalizerPort;
import com.aitutor.context.learning.session.LearningEvent;
import com.aitutor.context.learning.session.LearningRepository;
import com.aitutor.context.learning.session.LearningSession;
import com.aitutor.context.learning.session.LearningSessionResult;
import com.aitutor.context.learning.session.LearningStateMachine;
import com.aitutor.context.learning.session.StudentSchooling;
import com.aitutor.context.learning.tutor.AnswerEvaluatorPort;
import com.aitutor.context.learning.tutor.ChatTutorPort.Intent;
import com.aitutor.context.learning.tutor.ChatTutorPort;
import com.aitutor.context.learning.tutor.HintGeneratorPort;
import com.aitutor.context.learning.tutor.ProblemAnalysisResult;
import com.aitutor.context.learning.tutor.ProblemAnalyzerPort;
import com.aitutor.context.learning.tutor.TutorContext;
import com.aitutor.context.learning.tutor.TutorGuidancePort;
import com.aitutor.context.learning.tutor.TutorTurnResult;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigInteger;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

import static com.aitutor.context.learning.LearningException.Kind.AI_RESPONSE_FAILED;
import static com.aitutor.context.learning.LearningException.Kind.INVALID_TRANSITION;
import static com.aitutor.context.learning.LearningException.Kind.PROBLEM_NOT_FOUND;
import static com.aitutor.context.learning.LearningException.Kind.SESSION_NOT_FOUND;
import static com.aitutor.context.learning.LearningException.Kind.SUBJECT_DISABLED;
import static com.aitutor.context.learning.LearningException.Kind.SUBJECT_NOT_PERMITTED;
import static com.aitutor.context.learning.LearningException.Kind.UNREADABLE_PROBLEM_PHOTO;
import static com.aitutor.context.learning.session.LearningEvent.ATTEMPT;
import static com.aitutor.context.learning.session.LearningEvent.FINISH;
import static com.aitutor.context.learning.session.LearningEvent.HINT;
import static com.aitutor.context.learning.session.LearningEvent.PHOTO_READ;
import static com.aitutor.context.learning.session.LearningEvent.PROBLEM_CONFIRMED;
import static com.aitutor.context.learning.session.LearningEvent.TEXT_SUBMITTED;

@Service
public class LearningOrchestrator {
    private static final int TUTOR_HISTORY_LIMIT = 12;
    private static final Pattern ARITHMETIC_REFERENCE = Pattern.compile("(?<![0-9])[0-9]+[+*/−-][0-9]+(?![0-9])");

    private static final Pattern SIMPLE_PRODUCT = Pattern.compile("([0-9]+)\\*([0-9]+) ?(?:은|는|=)?");
    private static final Pattern INTEGER_ANSWER = Pattern.compile("[+-]?[0-9]+");
    private static final Pattern STANDALONE_ARITHMETIC = Pattern.compile(
        "[0-9]+\\s*(?:[+*/−-]|더하기|빼기|곱하기|나누기)\\s*[0-9]+"
            + "(?:\\s*(?:은|는|(?:을|를)?\\s*(?:풀고 싶어(?:요)?|풀어 줘(?:요)?)))?");
    private static final int PROBLEM_EXCERPT_LENGTH = 60;
    private static final Pattern THINKING_PAUSE = Pattern.compile("(?:음+|으음+|흠+|어+|으어+)[.…~]*");
    // 모델이 판정에 문장부호나 강조 표시를 붙이기도 한다.
    private static final Pattern CORRECT_VERDICT = Pattern.compile("(?i)[\\s\"'`*]*correct[\\s\"'`*.!。]*");
    private static final Pattern END_REQUEST = Pattern.compile(
        "(?:아뇨|아니요)?괜찮아요|(?:답|정답)이이미나온(?:것|거)같아요|그만할래요|여기까지할게요");

    private final ProblemImageLifecycle problemImages;
    private final ProblemPhotoNormalizerPort photoNormalizer;
    private final LearningRepository repository;
    private final ProblemAnalyzerPort problemAnalyzerPort;
    private final HintGeneratorPort hintGeneratorPort;
    private final AnswerEvaluatorPort answerEvaluatorPort;
    private final ChatTutorPort chatTutorPort;
    private final LearningStateMachine states = new LearningStateMachine();
    private final TutorGuidancePort tutorGuidance;
    private final LearningContextBuilder contexts = new LearningContextBuilder();
    private final LearningSessionChanges changes;

    LearningOrchestrator(LearningRepository repository, ProblemAnalyzerPort problemAnalyzerPort,
                         HintGeneratorPort hintGeneratorPort, AnswerEvaluatorPort answerEvaluatorPort,
                         ChatTutorPort chatTutorPort, ProblemImageLifecycle problemImages,
                         ProblemPhotoNormalizerPort photoNormalizer, TutorGuidancePort tutorGuidance,
                         LearningSessionChanges changes) {
        this.changes = changes;
        this.problemImages = problemImages;
        this.photoNormalizer = photoNormalizer;
        this.repository = repository;
        this.problemAnalyzerPort = problemAnalyzerPort;
        this.hintGeneratorPort = hintGeneratorPort;
        this.answerEvaluatorPort = answerEvaluatorPort;
        this.chatTutorPort = chatTutorPort;
        this.tutorGuidance = tutorGuidance;
    }

    public List<LearningSubject> subjects(UUID ownerId) {
        return repository.findListedSubjects(ownerId);
    }

    @Transactional
    public LearningSessionResult create(String subjectCode, UUID ownerId) {
        var availability = repository.findSubjectAvailability(ownerId, subjectCode, true)
            .filter(SubjectAvailability::permitted)
            .orElseThrow(() -> new LearningException(INVALID_TRANSITION, "학습할 수 없는 과목입니다."));
        requireEnabled(availability.enabled());
        var learningSession = repository.insertSession(new LearningSession(UUID.randomUUID(),
            LearningSession.State.AWAITING_QUESTION, 0, subjectCode, LearningSession.DEFAULT_TITLE, true, true, null,
            null, 0),
            ownerId);
        return new LearningSessionResult(learningSession, null);
    }

    @Transactional(readOnly = true)
    public List<LearningSession> sessions(UUID ownerId, int offset, int limit) {
        return repository.findSessions(ownerId, offset, limit);
    }

    @Transactional(readOnly = true)
    public LearningSessionResult get(UUID ownerId, UUID sessionId) {
        return view(requireSession(ownerId, sessionId, false));
    }

    @Transactional
    public LearningSessionResult rename(UUID ownerId, UUID sessionId, String title) {
        requireSession(ownerId, sessionId, true);
        return changes.changed(view(repository.renameSession(sessionId, title)));
    }

    @Transactional
    public LearningSessionResult upload(UUID ownerId, UUID sessionId, byte[] photo) {
        // 형식 확인과 HEIC 변환은 세션 확인보다 먼저 한다(분리 전 컨트롤러의 순서).
        var image = photoNormalizer.normalize(photo);
        var learningSession = requireLearningSession(ownerId, sessionId);
        var studentSchooling = repository.findStudentSchooling(ownerId).orElse(null);
        var analysis = requestAi(() -> problemAnalyzerPort.readProblem(image.mediaType(), image.bytes(),
            studentSchooling));
        lockSubjectAccess(ownerId, learningSession);
        if (analysis == null || analysis == ProblemAnalysisResult.Failure.EMPTY_RESPONSE) {
            throw emptyAiResponse();
        }
        if (!(analysis instanceof ProblemAnalysisResult.Read(var statement))
            || statement.length() > Problem.MAX_STATEMENT_LENGTH) {
            throw new LearningException(UNREADABLE_PROBLEM_PHOTO, "문제가 선명하게 보이는 사진을 올려 주세요.");
        }
        var uploaded = registerProblem(learningSession, statement, PHOTO_READ);
        long problemId = uploaded.problem().problemId();
        String key = problemImages.replace(image, repository.findImageKey(problemId));
        repository.setImageKey(problemId, key);
        return changes.changed(publishProblem(uploaded));
    }

    @Transactional(readOnly = true)
    public ProblemImageStoragePort.Image image(UUID ownerId, UUID sessionId, long problemId) {
        requireSession(ownerId, sessionId, false);
        requireProblem(sessionId, problemId);
        return repository.findImageKey(problemId).flatMap(problemImages::read)
            .orElseThrow(() -> new LearningException(PROBLEM_NOT_FOUND, "저장된 문제 사진이 없어요."));
    }

    private LearningSessionResult publishProblem(LearningSessionResult result) {
        return new LearningSessionResult(result.session(), result.problem(),
            repository.saveProblemMessage(result.problem()));
    }

    private LearningSessionResult registerProblem(LearningSession learningSession, String statement,
        LearningEvent learningEvent) {
        Long problemId = learningSession.state() == LearningSession.State.REVIEWING_PROBLEM
            ? repository.findActiveProblem(learningSession.sessionId()).map(Problem::problemId).orElse(null) : null;
        var nextLearningSession = transition(learningSession, learningEvent, 0);
        return saveProblem(nextLearningSession, problemId, statement);
    }

    private TutorTurnResult confirmWithHint(
        LearningSession learningSession, ConversationMessage student, StudentSchooling studentSchooling) {
        var nextLearningSession = transition(learningSession, PROBLEM_CONFIRMED, learningSession.hintCount());
        var problem = requireProblem(learningSession.sessionId());
        var confirmed = saveProblem(nextLearningSession, problem.problemId(), problem.statement());
        var input = student.problemId() == null ? student : repository.saveProblemMessage(confirmed.problem());
        return reply(nextLearningSession, input, true, studentSchooling);
    }

    private LearningSessionResult saveProblem(LearningSession learningSession, Long problemId, String statement) {
        var problem = repository.saveProblem(new Problem(problemId, learningSession.sessionId(), statement,
            learningSession.state(), learningSession.hintCount()));
        return new LearningSessionResult(repository.updateSession(learningSession, problem.problemId()), problem);
    }

    private LearningSession selectProblem(LearningSession currentLearningSession, Problem problem) {
        var learningSession = new LearningSession(problem.sessionId(), problem.state(), problem.hintCount(),
            currentLearningSession.subjectCode(), currentLearningSession.title(),
            currentLearningSession.subjectEnabled(), currentLearningSession.subjectPermitted(),
            currentLearningSession.subjectName(), currentLearningSession.lastActivityAt(),
            currentLearningSession.unreadParentMessages());
        return repository.updateSession(learningSession, problem.problemId());
    }

    public LearningSession verifySessionAccess(UUID ownerId, UUID sessionId) {
        return requireSession(ownerId, sessionId, false);
    }

    @Transactional(readOnly = true)
    public Optional<StudentSchooling> studentSchoolingForSession(UUID ownerId, UUID sessionId) {
        requireSubjectAccess(ownerId, verifySessionAccess(ownerId, sessionId), false);
        return repository.findStudentSchooling(ownerId);
    }

    @Transactional
    public ConversationMessage storeMessage(UUID ownerId, UUID sessionId, String input) {
        var learningSession = requireLearningSession(ownerId, sessionId);
        lockSubjectAccess(ownerId, learningSession);
        if (isProblemConfirmation(learningSession, input)) {
            return changes.messageSaved(sessionId, repository.saveProblemMessage(requireProblem(sessionId)));
        }
        var saved = repository.appendConversationMessage(sessionId,
            new ConversationMessage(ConversationMessage.Role.STUDENT, input));
        repository.recordSessionActivity(sessionId);
        return changes.messageSaved(sessionId, saved);
    }

    @Transactional
    public TutorTurnResult replyToMessage(UUID ownerId, UUID sessionId, long messageId) {
        var learningSession = requireLearningSession(ownerId, sessionId);
        // 부모 메시지는 답변 대상이 아니므로 그 사이 부모 메시지가 들어와도 최신 학생 질문에 답한다.
        var latest = repository.findLatestLearningMessage(sessionId);
        if (latest.isPresent() && latest.get().messageId() == messageId
            && latest.get().role() == ConversationMessage.Role.STUDENT
            && latest.get().problemId() == null) {
            var result = message(learningSession, latest.get(), repository.findStudentSchooling(ownerId).orElse(null));
            lockSubjectAccess(ownerId, learningSession);
            return changes.changed(result);
        }
        if (learningSession.state() == LearningSession.State.REVIEWING_PROBLEM) {
            var problemItem = repository.saveProblemMessage(requireProblem(sessionId));
            if (problemItem.messageId() == messageId) {
                var result = confirmWithHint(learningSession, problemItem,
                    repository.findStudentSchooling(ownerId).orElse(null));
                lockSubjectAccess(ownerId, learningSession);
                return changes.changed(result);
            }
        }
        throw new LearningException(INVALID_TRANSITION, "현재 답변할 수 있는 메시지가 아니에요.");
    }

    private boolean isProblemConfirmation(LearningSession learningSession, String input) {
        return learningSession.state() == LearningSession.State.REVIEWING_PROBLEM && "맞아요".equals(input.strip());
    }

    private TutorTurnResult message(
        LearningSession learningSession, ConversationMessage student, StudentSchooling studentSchooling) {
        var sessionId = learningSession.sessionId();
        String input = student.content();
        var problem = repository.findActiveProblem(sessionId).orElse(null);
        if (problem != null && learningSession.state() == LearningSession.State.SOLVING
            && THINKING_PAUSE.matcher(input.strip()).matches()) {
            return recordTurn(learningSession, student, null);
        }
        var allowedIntents = switch (learningSession.state()) {
            case AWAITING_QUESTION -> List.of(Intent.PROBLEM, Intent.UNCLEAR);
            case REVIEWING_PROBLEM -> List.of(Intent.PROBLEM, Intent.CONFIRM, Intent.UNCLEAR);
            case SOLVING -> List.of(Intent.PROBLEM, Intent.ATTEMPT, Intent.FOLLOW_UP, Intent.HINT, Intent.END_PROBLEM,
                Intent.UNCLEAR);
            case COMPLETED -> List.of(Intent.PROBLEM, Intent.UNCLEAR);
        };
        var history = historyBeforeStudent(sessionId, student);
        String normalizedInput = normalizeProblemReference(input);
        if (problem != null && learningSession.state() == LearningSession.State.SOLVING) {
            if (END_REQUEST.matcher(normalizedInput.replace(" ", "")).matches()) {
                return endProblem(learningSession, student);
            }
            var product = SIMPLE_PRODUCT.matcher(normalizeProblemReference(problem.statement()));
            if (INTEGER_ANSWER.matcher(normalizedInput).matches() && product.matches()
                && new BigInteger(product.group(1)).multiply(new BigInteger(product.group(2)))
                    .equals(new BigInteger(normalizedInput))) {
                return completeCorrectAttempt(learningSession, problem, student);
            }
        }
        var learningSubject = repository.findSubject(learningSession.subjectCode()).orElseThrow();
        String scope = tutorGuidance.subjectScope(learningSubject.name());
        var classificationContext = new TutorContext(problem == null ? "" : problem.statement(), history, input, scope,
            learningSession.hintCount(), null, studentSchooling);
        var classified = Intent.valueOf(aiText(() -> chatTutorPort.classify(learningSession.state(),
            classificationContext).name()));
        if ((classified == Intent.SELECT_PROBLEM || classified == Intent.UNCLEAR)
            && STANDALONE_ARITHMETIC.matcher(normalizedInput).matches()) {
            classified = Intent.PROBLEM;
        }
        boolean allowed = classified == Intent.SELECT_PROBLEM || classified == Intent.OFF_TOPIC
            || allowedIntents.contains(classified);
        var intent = allowed ? classified : Intent.UNCLEAR;
        if (learningSession.state() == LearningSession.State.SOLVING && problem == null
            && intent != Intent.PROBLEM && intent != Intent.SELECT_PROBLEM && intent != Intent.OFF_TOPIC) {
            throw missingProblem();
        }

        return switch (intent) {
            case SELECT_PROBLEM -> selectProblemFromMessage(learningSession, student);
            case PROBLEM -> {
                var registered = registerProblem(learningSession, input, TEXT_SUBMITTED);
                var question = new TutorContext(input, List.of(), input,
                    tutorGuidance.firstHint(),
                    registered.session().hintCount(), problemImage(registered.problem()), studentSchooling);
                String text = aiText(() -> hintGeneratorPort.generateHint(question));
                yield recordTurn(registered.session(),
                    repository.saveProblemMessage(registered.problem(), student.messageId()), text);
            }
            case CONFIRM -> confirmWithHint(learningSession, student, studentSchooling);
            case ATTEMPT, HINT -> reply(learningSession, student, intent == Intent.HINT, studentSchooling);
            case FOLLOW_UP -> {
                var question = contexts.build(problem, history, input, "", learningSession.hintCount(),
                    problemImage(problem), studentSchooling);
                yield recordTurn(learningSession, student, aiText(() -> chatTutorPort.answerQuestion(question)));
            }
            case END_PROBLEM -> endProblem(learningSession, student);
            case OFF_TOPIC -> recordTurn(learningSession, student,
                "여기서는 " + learningSubject.name() + " 문제와 풀이를 함께 살펴볼 수 있어. 뭐가 궁금한지 알려 줘.");
            case UNCLEAR -> recordTurn(learningSession, student, clarification(learningSession));
        };
    }

    private TutorTurnResult selectProblemFromMessage(LearningSession learningSession, ConversationMessage student) {
        String reference = normalizeProblemReference(student.content());
        var expressions = ARITHMETIC_REFERENCE.matcher(reference).results()
            .map(MatchResult::group)
            .toList();
        var matchingProblems = repository.findProblems(learningSession.sessionId()).stream()
            .filter(problem -> matchesProblemReference(normalizeProblemReference(problem.statement()), reference,
                expressions))
            .toList();
        if (matchingProblems.isEmpty()) {
            return recordTurn(learningSession, student, "어떤 문제로 돌아갈까? 이전 문제의 식이나 본문을 적어 줘.");
        }
        // 여러 개가 맞으면 지금 문제를 뺀 가장 최근 문제로 돌아간다.
        var activeProblemId = repository.findActiveProblem(learningSession.sessionId()).map(Problem::problemId);
        var problem = matchingProblems.reversed().stream()
            .filter(candidate -> !activeProblemId.equals(Optional.of(candidate.problemId())))
            .findFirst()
            .orElseGet(matchingProblems::getLast);
        var nextLearningSession = selectProblem(learningSession, problem);
        String reply = problem.state() == LearningSession.State.COMPLETED
            ? "전에 다 풀었던 문제를 열었어: “" + problemExcerpt(problem) + "” 지금까지 받은 힌트는 " + nextLearningSession.hintCount() + "개야."
            : "이전 문제로 돌아왔어: “" + problemExcerpt(problem) + "” 지금까지 받은 힌트는 " + nextLearningSession.hintCount() + "개야.";
        return recordTurn(nextLearningSession, student, reply);
    }

    private String problemExcerpt(Problem problem) {
        String statement = problem.statement().replaceAll("(?U)\\s+", " ").strip();
        return statement.codePointCount(0, statement.length()) <= PROBLEM_EXCERPT_LENGTH ? statement
            : statement.substring(0, statement.offsetByCodePoints(0, PROBLEM_EXCERPT_LENGTH)) + "…";
    }

    private boolean matchesProblemReference(String statement, String reference, List<String> expressions) {
        if (statement.isEmpty()) {
            return false;
        }
        return Pattern.compile("(?<![0-9])" + Pattern.quote(statement) + "(?![0-9])").matcher(reference).find()
            || ARITHMETIC_REFERENCE.matcher(statement).results().anyMatch(match -> expressions.contains(match.group()));
    }

    private String normalizeProblemReference(String text) {
        return text.strip().toLowerCase(Locale.ROOT)
            .replace('÷', '/').replace('×', '*')
            .replaceAll("\\s+", " ")
            .replaceAll("\\s*([+*/=−-])\\s*", "$1")
            .replaceAll("[.?!。？！]+$", "")
            .stripTrailing();
    }

    private String clarification(LearningSession learningSession) {
        return switch (learningSession.state()) {
            case AWAITING_QUESTION -> "어떤 문제를 같이 풀어 볼까? 문제를 적어 줘.";
            case REVIEWING_PROBLEM -> "사진에서 읽은 문제가 맞아? 고칠 부분이 있으면 문제 전체를 적어 줘.";
            case SOLVING -> "어떻게 풀었는지, 어디가 궁금한지 조금 더 알려 줄래?";
            case COMPLETED -> "이 문제는 다 마쳤어. 이어서 풀어 보고 싶은 문제를 보내 줘.";
        };
    }

    private LearningSessionResult finishProblem(LearningSession learningSession) {
        var nextLearningSession = transition(learningSession, FINISH, learningSession.hintCount());
        var problem = requireProblem(learningSession.sessionId());
        return saveProblem(nextLearningSession, problem.problemId(), problem.statement());
    }

    @Transactional
    public void delete(UUID ownerId, UUID sessionId) {
        requireSession(ownerId, sessionId, true);
        var imageKeys = repository.findImageKeys(sessionId);
        repository.deleteSession(sessionId);
        problemImages.deleteAfterCommit(imageKeys);
        changes.deleted(sessionId);
    }

    @Transactional(readOnly = true)
    public List<ConversationMessage> history(UUID ownerId, UUID sessionId, long offset, int limit) {
        requireSession(ownerId, sessionId, false);
        return repository.findConversationMessages(sessionId, offset, limit);
    }

    @Transactional(readOnly = true)
    public List<ConversationMessage> historyFromLatest(UUID ownerId, UUID sessionId, long offset, int limit) {
        requireSession(ownerId, sessionId, false);
        return repository.findConversationMessagesFromLatest(sessionId, offset, limit);
    }

    @Transactional(readOnly = true)
    public List<ConversationMessage> historyBefore(UUID ownerId, UUID sessionId, long beforeMessageId, int limit) {
        requireSession(ownerId, sessionId, false);
        return repository.findConversationMessagesBefore(sessionId, beforeMessageId, limit);
    }

    /** 지정한 메시지까지 화면에 표시했음을 기록한다. 과목 조건과 관계없이 본인 세션이면 허용한다. */
    @Transactional
    public void markRead(UUID ownerId, UUID sessionId, long lastMessageId) {
        requireSession(ownerId, sessionId, false);
        repository.markParentMessagesRead(sessionId, ownerId, lastMessageId);
    }

    private ProblemImageStoragePort.Image problemImage(Problem problem) {
        return repository.findImageKey(problem.problemId()).flatMap(problemImages::read).orElse(null);
    }

    private TutorTurnResult reply(
        LearningSession learningSession, ConversationMessage student, boolean hint, StudentSchooling studentSchooling) {
        String input = student.content();
        var sessionId = learningSession.sessionId();
        var nextLearningSession = transition(learningSession, hint ? HINT : ATTEMPT,
            learningSession.hintCount() + (hint ? 1 : 0));
        var problem = requireProblem(sessionId);
        String guidance = hint ? tutorGuidance.hint(learningSession.hintCount()) : tutorGuidance.attempt();
        var context = contexts.build(problem, historyBeforeStudent(sessionId, student), input, guidance,
            learningSession.hintCount(), problemImage(problem), studentSchooling);
        String response = aiText(() -> hint
            ? hintGeneratorPort.generateHint(context) : answerEvaluatorPort.evaluate(context));
        if (hint) {
            repository.saveHint(problem.problemId(), new ProblemHint(nextLearningSession.hintCount(), response));
        } else {
            if (CORRECT_VERDICT.matcher(response).matches()) {
                return completeCorrectAttempt(nextLearningSession, problem, student);
            }
            repository.saveProblemAttempt(new ProblemAttempt(sessionId, problem.problemId(), input, response));
        }
        saveProblem(nextLearningSession, problem.problemId(), problem.statement());
        return recordTurn(nextLearningSession, student, response);
    }

    private TutorTurnResult endProblem(LearningSession learningSession, ConversationMessage student) {
        var completedLearningSession = finishProblem(learningSession).session();
        return recordTurn(completedLearningSession, student, "좋아. 이 문제는 여기서 마칠게.");
    }

    private TutorTurnResult completeCorrectAttempt(LearningSession learningSession, Problem problem,
        ConversationMessage student) {
        var completedLearningSession = transition(learningSession, FINISH, learningSession.hintCount());
        String response = "정답이야! 이 문제를 다 풀었어.";
        repository.saveProblemAttempt(new ProblemAttempt(learningSession.sessionId(), problem.problemId(),
            student.content(), response));
        saveProblem(completedLearningSession, problem.problemId(), problem.statement());
        return recordTurn(completedLearningSession, student, response);
    }

    private List<ConversationMessage> historyBeforeStudent(UUID sessionId, ConversationMessage student) {
        return repository.findLearningMessagesBefore(sessionId, student.messageId(), TUTOR_HISTORY_LIMIT);
    }

    private TutorTurnResult recordTurn(LearningSession learningSession, ConversationMessage student, String text) {
        var reply = text == null ? null : repository.appendConversationMessage(learningSession.sessionId(),
            new ConversationMessage(ConversationMessage.Role.TUTOR, text));
        var activityAt = repository.recordSessionActivity(learningSession.sessionId());
        return new TutorTurnResult(learningSession.withLastActivityAt(activityAt), student, reply);
    }

    private LearningSession requireLearningSession(UUID ownerId, UUID sessionId) {
        var session = requireSession(ownerId, sessionId, true);
        requireSubjectAccess(ownerId, session, false);
        return session;
    }

    /** AI 호출 뒤 커밋 전에 과목 권한을 잠금 아래에서 다시 확인한다. 그사이 바뀌었으면 이번 학습을 되돌린다. */
    private void lockSubjectAccess(UUID ownerId, LearningSession session) {
        requireSubjectAccess(ownerId, session, true);
    }

    /** 사용 중지를 먼저 알리고, 사용 중인 과목의 지정·학교급 조건이 맞지 않으면 거부한다. */
    private void requireSubjectAccess(UUID ownerId, LearningSession session, boolean lock) {
        var availability = repository.findSubjectAvailability(ownerId, session.subjectCode(), lock)
            .orElseThrow(this::subjectNotPermitted);
        requireEnabled(availability.enabled());
        if (!availability.permitted()) {
            throw subjectNotPermitted();
        }
    }

    private LearningException subjectNotPermitted() {
        return new LearningException(SUBJECT_NOT_PERMITTED, "이 과목을 학습할 수 없습니다.");
    }

    private void requireEnabled(boolean enabled) {
        if (!enabled) {
            throw new LearningException(SUBJECT_DISABLED, "사용이 중지된 과목입니다.");
        }
    }

    private LearningSession requireSession(UUID ownerId, UUID sessionId, boolean lock) {
        return repository.findSession(ownerId, sessionId, lock)
            .orElseThrow(() -> new LearningException(SESSION_NOT_FOUND, "학습 세션을 찾을 수 없습니다."));
    }

    private LearningSessionResult view(LearningSession learningSession) {
        return new LearningSessionResult(learningSession, repository.findActiveProblem(learningSession.sessionId())
            .orElse(null));
    }

    private Problem requireProblem(UUID sessionId) {
        return repository.findActiveProblem(sessionId).orElseThrow(this::missingProblem);
    }

    private Problem requireProblem(UUID sessionId, long problemId) {
        return repository.findProblem(sessionId, problemId).orElseThrow(() ->
            new LearningException(PROBLEM_NOT_FOUND, "이 채팅방에서 문제를 찾을 수 없습니다."));
    }

    private LearningException missingProblem() {
        return new LearningException(INVALID_TRANSITION, "저장된 문제가 없습니다. 원래 문제를 다시 등록해 주세요.");
    }

    private LearningSession transition(LearningSession learningSession, LearningEvent learningEvent, int hintCount) {
        try {
            return new LearningSession(learningSession.sessionId(), states.next(learningSession.state(), learningEvent),
                hintCount, learningSession.subjectCode(), learningSession.title(), learningSession.subjectEnabled(),
                learningSession.subjectPermitted(), learningSession.subjectName(), learningSession.lastActivityAt(),
                learningSession.unreadParentMessages());
        } catch (IllegalStateException e) {
            throw new LearningException(INVALID_TRANSITION, e.getMessage());
        }
    }

    private String aiText(Supplier<String> request) {
        String response = requestAi(request);
        if (response == null || response.isBlank()) {
            throw emptyAiResponse();
        }
        return response.strip();
    }

    private <T> T requestAi(Supplier<T> request) {
        try {
            return request.get();
        } catch (RuntimeException e) {
            throw new LearningException(AI_RESPONSE_FAILED, "AI 응답을 받지 못했습니다.", e);
        }
    }

    private LearningException emptyAiResponse() {
        return new LearningException(AI_RESPONSE_FAILED, "AI 응답이 비어 있습니다.");
    }
}
