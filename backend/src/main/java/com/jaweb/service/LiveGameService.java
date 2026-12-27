package com.jaweb.service;

import com.jaweb.model.GameSession;
import com.jaweb.model.PlayerAnswerHistory;
import com.jaweb.model.PlayerScore;
import com.jaweb.model.QuestionItem;
import com.jaweb.model.QuestionType;
import com.jaweb.model.Quiz;
import com.jaweb.model.SessionStatus;
import com.jaweb.repository.GameSessionRepository;
import com.jaweb.repository.QuizRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

@Service
public class LiveGameService {

    private static final Duration QUESTION_DURATION = Duration.ofSeconds(10);

    private final QuizRepository quizRepository;
    private final GameSessionRepository sessionRepository;
    private final Map<String, CopyOnWriteArrayList<SseEmitter>> subscribers = new ConcurrentHashMap<>();

    public LiveGameService(QuizRepository quizRepository, GameSessionRepository sessionRepository) {
        this.quizRepository = quizRepository;
        this.sessionRepository = sessionRepository;
    }

    public synchronized GameSessionView get(String pinCode) {
        return view(findSession(pinCode));
    }

    public synchronized JoinResponse join(String pinCode, String nickname, String playerToken) {
        if (nickname == null || nickname.isBlank() || nickname.length() > 24) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Le pseudonyme doit contenir 1 à 24 caractères.");
        }
        GameSession session = getOrCreateSession(pinCode);
        if (session.getStatus() != SessionStatus.LOBBY && session.getStatus() != SessionStatus.QUESTION_ACTIVE) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cette partie est terminée.");
        }
        if (session.getPlayers() == null) session.setPlayers(new java.util.ArrayList<>());
        session.getPlayers().forEach(player -> {
            if (player.getAnswers() == null) player.setAnswers(new HashMap<>());
            if (player.getOrderAnswers() == null) player.setOrderAnswers(new HashMap<>());
            if (player.getAnswerHistory() == null) player.setAnswerHistory(new java.util.ArrayList<>());
        });
        PlayerScore player = session.getPlayers().stream()
                .filter(item -> item.getNickname().equalsIgnoreCase(nickname.trim()))
                .findFirst()
                .orElse(null);
        boolean changed = false;
        if (player == null) {
            player = new PlayerScore(nickname.trim(), 0);
            player.setPlayerToken(UUID.randomUUID().toString());
            session.getPlayers().add(player);
            changed = true;
        } else if (player.getPlayerToken() == null || player.getPlayerToken().isBlank()) {
            if (playerToken != null && !playerToken.isBlank()) {
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Jeton joueur invalide.");
            }
            player.setPlayerToken(UUID.randomUUID().toString());
            changed = true;
        } else if (playerToken == null || !playerToken.equals(player.getPlayerToken())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ce pseudo est déjà utilisé dans la partie.");
        }
        if (changed) {
            session = sessionRepository.save(session);
        }
        publish(session);
        return new JoinResponse(view(session), player.getPlayerToken());
    }

    public synchronized GameSessionView start(String pinCode) {
        GameSession session = getOrCreateSession(pinCode);
        if (session.getStatus() != SessionStatus.LOBBY) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "La partie n’est pas dans l’état d’attente.");
        }
        if (questions(quiz(session)).isEmpty()) {
            session.setStatus(SessionStatus.FINISHED);
        } else {
            beginQuestion(session, 0);
        }
        session = sessionRepository.save(session);
        publish(session);
        return view(session);
    }

    public synchronized GameSessionView openSession(String pinCode) {
        GameSession session = getOrCreateSession(pinCode);
        if (session.getStatus() == SessionStatus.QUESTION_ACTIVE) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Une partie est déjà en cours pour ce PIN.");
        }
        if (session.getStatus() == SessionStatus.FINISHED) {
            session.setPlayers(new java.util.ArrayList<>());
            session.setQuestionIndex(-1);
            session.setQuestionStartedAt(null);
            session.setQuestionEndsAt(null);
        }
        session.setStatus(SessionStatus.LOBBY);
        session.setQuizTitle(quiz(session).getTitle());
        session = sessionRepository.save(session);
        publish(session);
        return view(session);
    }

    public synchronized GameSessionView answer(String pinCode, String nickname, String playerToken, Integer optionIndex) {
        return answer(pinCode, nickname, playerToken, optionIndex, null);
    }

    public synchronized GameSessionView answer(String pinCode, String nickname, String playerToken,
                                               Integer optionIndex, List<Integer> orderedOptionIndexes) {
        GameSession session = findSession(pinCode);
        if (session.getPlayers() == null) session.setPlayers(new java.util.ArrayList<>());
        if (session.getStatus() != SessionStatus.QUESTION_ACTIVE) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Aucune question n’est en cours.");
        }
        if (session.getQuestionEndsAt() == null || !session.getQuestionEndsAt().isAfter(Instant.now())) {
            advance(session);
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Le temps de réponse est écoulé.");
        }

        PlayerScore player = session.getPlayers().stream()
                .filter(item -> item.getNickname().equalsIgnoreCase(nickname == null ? "" : nickname.trim()))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Joueur introuvable."));
        if (player.getAnswers() == null) player.setAnswers(new HashMap<>());
        if (playerToken == null || !playerToken.equals(player.getPlayerToken())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Jeton joueur invalide.");
        }
        if (player.getAnswers().containsKey(session.getQuestionIndex())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Une réponse a déjà été enregistrée.");
        }

        QuestionItem question = currentQuestion(session);
        List<String> options = safeOptions(question);
        List<String> response;
        boolean correct;
        if (question.getType() == QuestionType.ORDER) {
            if (orderedOptionIndexes == null || orderedOptionIndexes.size() != options.size()
                    || orderedOptionIndexes.stream().anyMatch(index -> index == null
                    || index < 0 || index >= options.size())
                    || orderedOptionIndexes.stream().distinct().count() != options.size()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ordre de réponse invalide.");
            }
            player.getOrderAnswers().put(session.getQuestionIndex(), List.copyOf(orderedOptionIndexes));
            player.getAnswers().put(session.getQuestionIndex(), 0);
            response = optionLabels(question, orderedOptionIndexes);
            correct = question.getCorrectOrder() != null
                    && orderedOptionIndexes.equals(question.getCorrectOrder());
        } else {
            if (optionIndex == null || optionIndex < 0 || optionIndex >= options.size()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Réponse invalide.");
            }
            player.getAnswers().put(session.getQuestionIndex(), optionIndex);
            response = optionLabels(question, List.of(optionIndex));
            correct = optionIndex == question.getCorrectOptionIndex();
        }
        int previousScore = player.getScore();
        if (correct) {
            long remainingMillis = Math.max(0, Duration.between(Instant.now(), session.getQuestionEndsAt()).toMillis());
            int maximumPoints = Math.max(0, question.getBasePoints());
            player.setScore(player.getScore() + maximumPoints / 2
                    + (int) ((maximumPoints / 2L) * remainingMillis / QUESTION_DURATION.toMillis()));
        }
        recordAnswer(session, player, question, response, correct, player.getScore() - previousScore);

        session = sessionRepository.save(session);
        publish(session);
        return view(session);
    }

    public SseEmitter subscribe(String pinCode) {
        GameSession session = findSession(pinCode);
        SseEmitter emitter = new SseEmitter(0L);
        CopyOnWriteArrayList<SseEmitter> pinSubscribers =
                subscribers.computeIfAbsent(pinCode, ignored -> new CopyOnWriteArrayList<>());
        pinSubscribers.add(emitter);
        emitter.onCompletion(() -> removeSubscriber(pinCode, emitter));
        emitter.onTimeout(() -> removeSubscriber(pinCode, emitter));
        emitter.onError(error -> removeSubscriber(pinCode, emitter));
        send(emitter, view(session));
        return emitter;
    }

    public synchronized void advanceExpiredQuestions() {
        Instant now = Instant.now();
        for (GameSession session : sessionRepository.findAll()) {
            if (session.getStatus() == SessionStatus.QUESTION_ACTIVE
                    && session.getQuestionEndsAt() != null
                    && !session.getQuestionEndsAt().isAfter(now)) {
                advance(session);
            }
        }
    }

    private void advance(GameSession session) {
        recordTimedOutAnswers(session);
        int nextIndex = session.getQuestionIndex() + 1;
        if (nextIndex >= questions(quiz(session)).size()) {
            session.setStatus(SessionStatus.FINISHED);
            session.setQuestionStartedAt(null);
            session.setQuestionEndsAt(null);
        } else {
            beginQuestion(session, nextIndex);
        }
        sessionRepository.save(session);
        publish(session);
    }

    private void beginQuestion(GameSession session, int index) {
        Instant startedAt = Instant.now();
        session.setStatus(SessionStatus.QUESTION_ACTIVE);
        session.setQuestionIndex(index);
        session.setQuestionStartedAt(startedAt);
        session.setQuestionEndsAt(startedAt.plus(QUESTION_DURATION));
    }

    private GameSession getOrCreateSession(String pinCode) {
        Quiz quiz = quizRepository.findByPinCode(pinCode)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Quiz introuvable pour ce PIN."));
        GameSession session = sessionRepository.findByPinCode(pinCode).orElseGet(GameSession::new);
        if (session.getQuizId() == null || !session.getQuizId().equals(quiz.getId())) {
            session.setPinCode(pinCode);
            session.setQuizId(quiz.getId());
            session.setQuizTitle(quiz.getTitle());
            session.setStatus(SessionStatus.LOBBY);
            session.setPlayers(new java.util.ArrayList<>());
            session.setQuestionIndex(-1);
            session.setQuestionStartedAt(null);
            session.setQuestionEndsAt(null);
            session.setCreatedAt(Instant.now());
            session = sessionRepository.save(session);
        }
        return session;
    }

    private GameSession findSession(String pinCode) {
        return sessionRepository.findByPinCode(pinCode)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Session introuvable."));
    }

    private Quiz quiz(GameSession session) {
        if (session.getQuizId() == null || session.getQuizId().isBlank()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Aucun quiz n’est associé à cette session.");
        }
        return quizRepository.findById(session.getQuizId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Quiz associé à la session introuvable."));
    }

    private List<QuestionItem> questions(Quiz quiz) {
        return quiz.getQuestions() == null ? List.of() : quiz.getQuestions();
    }

    private QuestionItem currentQuestion(GameSession session) {
        List<QuestionItem> questions = questions(quiz(session));
        if (session.getQuestionIndex() < 0 || session.getQuestionIndex() >= questions.size()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Aucune question active.");
        }
        return questions.get(session.getQuestionIndex());
    }

    private GameSessionView view(GameSession session) {
        Quiz quiz = quiz(session);
        if (session.getPlayers() == null) session.setPlayers(new java.util.ArrayList<>());
        session.getPlayers().forEach(player -> {
            if (player.getAnswers() == null) player.setAnswers(new HashMap<>());
            if (player.getOrderAnswers() == null) player.setOrderAnswers(new HashMap<>());
            if (player.getAnswerHistory() == null) player.setAnswerHistory(new java.util.ArrayList<>());
        });
        QuestionItem question = session.getStatus() == SessionStatus.QUESTION_ACTIVE
                ? currentQuestion(session)
                : null;
        List<PlayerView> players = session.getPlayers().stream()
                .map(player -> new PlayerView(player.getNickname(), player.getScore(),
                        player.getAnswers().containsKey(session.getQuestionIndex()),
                        session.getStatus() == SessionStatus.FINISHED
                                ? player.getAnswerHistory().stream()
                                .sorted(java.util.Comparator.comparingInt(PlayerAnswerHistory::questionIndex))
                                .toList()
                                : List.of()))
                .toList();
        return new GameSessionView(
                session.getPinCode(),
                session.getQuizTitle(),
                session.getStatus(),
                players,
                session.getQuestionIndex(),
                questions(quiz).size(),
                question == null ? null : question.getPrompt(),
                question == null ? List.of() : question.getOptions(),
                question == null ? null : question.getType(),
                session.getQuestionStartedAt(),
                session.getQuestionEndsAt()
        );
    }

    private void recordTimedOutAnswers(GameSession session) {
        int questionIndex = session.getQuestionIndex();
        List<QuestionItem> quizQuestions = questions(quiz(session));
        if (questionIndex < 0 || questionIndex >= quizQuestions.size()) return;

        QuestionItem question = quizQuestions.get(questionIndex);
        if (question == null) return;
        for (PlayerScore player : session.getPlayers() == null ? List.<PlayerScore>of() : session.getPlayers()) {
            if (player.getAnswerHistory() == null) player.setAnswerHistory(new java.util.ArrayList<>());
            if (player.getAnswerHistory().stream().anyMatch(entry -> entry.questionIndex() == questionIndex)) continue;

            Integer optionIndex = player.getAnswers() == null ? null : player.getAnswers().get(questionIndex);
            List<Integer> order = player.getOrderAnswers() == null ? null : player.getOrderAnswers().get(questionIndex);
            boolean orderedQuestion = question.getType() == QuestionType.ORDER;
            List<String> response = orderedQuestion
                    ? optionLabels(question, order)
                    : optionIndex == null ? List.of() : optionLabels(question, List.of(optionIndex));
            boolean answered = orderedQuestion ? order != null : optionIndex != null;
            boolean correct = answered && (orderedQuestion
                    ? question.getCorrectOrder() != null && order.equals(question.getCorrectOrder())
                    : optionIndex == question.getCorrectOptionIndex());
            recordAnswer(session, player, question,
                    answered ? response : List.of("Aucune réponse (temps écoulé)"), correct, 0);
        }
    }

    private void recordAnswer(GameSession session, PlayerScore player, QuestionItem question,
                              List<String> response, boolean correct, int pointsEarned) {
        if (player.getAnswerHistory() == null) player.setAnswerHistory(new java.util.ArrayList<>());
        int questionIndex = session.getQuestionIndex();
        if (player.getAnswerHistory().stream().anyMatch(entry -> entry.questionIndex() == questionIndex)) return;
        player.getAnswerHistory().add(new PlayerAnswerHistory(
                questionIndex,
                question.getPrompt() == null ? "" : question.getPrompt(),
                question.getType(),
                List.copyOf(response),
                expectedResponse(question),
                correct,
                Math.max(0, pointsEarned),
                Instant.now()
        ));
    }

    private List<String> expectedResponse(QuestionItem question) {
        if (question.getType() == QuestionType.ORDER) {
            return optionLabels(question, question.getCorrectOrder());
        }
        int correctIndex = question.getCorrectOptionIndex();
        return correctIndex < 0 || correctIndex >= safeOptions(question).size()
                ? List.of()
                : optionLabels(question, List.of(correctIndex));
    }

    private List<String> optionLabels(QuestionItem question, List<Integer> indexes) {
        if (indexes == null) return List.of();
        List<String> options = safeOptions(question);
        return indexes.stream()
                .filter(index -> index != null && index >= 0 && index < options.size())
                .map(options::get)
                .filter(java.util.Objects::nonNull)
                .toList();
    }

    private List<String> safeOptions(QuestionItem question) {
        return question.getOptions() == null ? List.of() : question.getOptions();
    }

    private void publish(GameSession session) {
        CopyOnWriteArrayList<SseEmitter> emitters = subscribers.get(session.getPinCode());
        if (emitters == null) return;
        GameSessionView update = view(session);
        emitters.forEach(emitter -> send(emitter, update));
    }

    private void send(SseEmitter emitter, GameSessionView update) {
        try {
            emitter.send(SseEmitter.event().name("session").data(update));
        } catch (Exception exception) {
            emitter.completeWithError(exception);
        }
    }

    private void removeSubscriber(String pinCode, SseEmitter emitter) {
        CopyOnWriteArrayList<SseEmitter> emitters = subscribers.get(pinCode);
        if (emitters != null) {
            emitters.remove(emitter);
            if (emitters.isEmpty()) subscribers.remove(pinCode, emitters);
        }
    }

    public record GameSessionView(
            String pinCode,
            String quizTitle,
            SessionStatus status,
            List<PlayerView> players,
            int questionIndex,
            int questionCount,
            String currentPrompt,
            List<String> options,
            QuestionType questionType,
            Instant questionStartedAt,
            Instant questionEndsAt
    ) {}

    public record PlayerView(String nickname, int score, boolean answeredCurrentQuestion,
                             List<PlayerAnswerHistory> answerHistory) {}

    public record JoinRequest(String nickname, String playerToken) {}

    public record JoinResponse(GameSessionView session, String playerToken) {}

    public record AnswerRequest(String nickname, String playerToken, Integer optionIndex,
                                List<Integer> orderedOptionIndexes) {
        public AnswerRequest(String nickname, String playerToken, Integer optionIndex) {
            this(nickname, playerToken, optionIndex, null);
        }
    }
}
