package com.jaweb.service;

import com.jaweb.model.GameSession;
import com.jaweb.model.PlayerScore;
import com.jaweb.model.QuestionItem;
import com.jaweb.model.Quiz;
import com.jaweb.model.SessionStatus;
import com.jaweb.repository.GameSessionRepository;
import com.jaweb.repository.QuizRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LiveGameServiceTest {

    @Mock
    private QuizRepository quizRepository;

    @Mock
    private GameSessionRepository sessionRepository;

    @Test
    void startsTenSecondQuestionsAndScoresAgainstTheTenSecondWindow() {
        Quiz quiz = quiz();
        GameSession lobby = new GameSession("123456", quiz.getTitle(), SessionStatus.LOBBY,
                List.of(new PlayerScore("Lea", 0)), Instant.now());
        lobby.setQuizId(quiz.getId());
        lobby.getPlayers().get(0).setPlayerToken("player-token");

        when(quizRepository.findByPinCode("123456")).thenReturn(Optional.of(quiz));
        when(quizRepository.findById("quiz-id")).thenReturn(Optional.of(quiz));
        when(sessionRepository.findByPinCode("123456")).thenReturn(Optional.of(lobby));
        when(sessionRepository.save(any(GameSession.class))).thenAnswer(invocation -> invocation.getArgument(0));
        LiveGameService service = new LiveGameService(quizRepository, sessionRepository);

        LiveGameService.GameSessionView started = service.start("123456");

        assertEquals(SessionStatus.QUESTION_ACTIVE, started.status());
        assertEquals(0, started.questionIndex());
        assertEquals(10000, Duration.between(started.questionStartedAt(), started.questionEndsAt()).toMillis());
        assertEquals(List.of("Non", "Oui"), started.options());
        assertTrue(started.players().get(0).answerHistory().isEmpty());

        lobby.setQuestionEndsAt(Instant.now().plusSeconds(5));
        LiveGameService.GameSessionView answered = service.answer("123456", "Lea", "player-token", 1);

        assertTrue(answered.players().get(0).score() >= 749);
        assertTrue(answered.players().get(0).score() <= 750);
        assertTrue(answered.players().get(0).answeredCurrentQuestion());
        assertTrue(answered.players().get(0).answerHistory().isEmpty());

        when(sessionRepository.findAll()).thenReturn(List.of(lobby));
        lobby.setQuestionEndsAt(Instant.now().minusMillis(1));
        service.advanceExpiredQuestions();

        var history = service.get("123456").players().get(0).answerHistory();
        assertEquals(1, history.size());
        assertEquals("Question ?", history.get(0).question());
        assertEquals(List.of("Oui"), history.get(0).response());
        assertEquals(List.of("Oui"), history.get(0).expectedResponse());
        assertTrue(history.get(0).correct());
        assertTrue(history.get(0).pointsEarned() >= 749);
    }

    @Test
    void rejectsAnswersThatDoNotCarryThePlayerToken() {
        Quiz quiz = quiz();
        GameSession active = new GameSession("123456", quiz.getTitle(), SessionStatus.QUESTION_ACTIVE,
                List.of(new PlayerScore("Lea", 0)), Instant.now());
        active.setQuizId(quiz.getId());
        active.setQuestionIndex(0);
        active.setQuestionStartedAt(Instant.now());
        active.setQuestionEndsAt(Instant.now().plusSeconds(10));
        active.getPlayers().get(0).setPlayerToken("valid-token");

        when(sessionRepository.findByPinCode("123456")).thenReturn(Optional.of(active));
        LiveGameService service = new LiveGameService(quizRepository, sessionRepository);

        assertThrows(ResponseStatusException.class, () -> service.answer("123456", "Lea", "wrong-token", 1));
    }

    @Test
    void persistsNewPlayerBeforeReturningUpdatedLobbySnapshot() {
        Quiz quiz = quiz();
        GameSession lobby = new GameSession("123456", quiz.getTitle(), SessionStatus.LOBBY,
                new ArrayList<>(), Instant.now());
        lobby.setQuizId(quiz.getId());

        when(quizRepository.findByPinCode("123456")).thenReturn(Optional.of(quiz));
        when(quizRepository.findById("quiz-id")).thenReturn(Optional.of(quiz));
        when(sessionRepository.findByPinCode("123456")).thenReturn(Optional.of(lobby));
        when(sessionRepository.save(any(GameSession.class))).thenAnswer(invocation -> invocation.getArgument(0));
        LiveGameService service = new LiveGameService(quizRepository, sessionRepository);

        LiveGameService.JoinResponse joined = service.join("123456", "Nora", null);

        verify(sessionRepository).save(lobby);
        assertEquals("123456", joined.session().pinCode());
        assertEquals(SessionStatus.LOBBY, joined.session().status());
        assertEquals(List.of("Nora"), joined.session().players().stream()
                .map(LiveGameService.PlayerView::nickname).toList());
    }

    @Test
    void allowsUnboundedNewPlayersToJoinAnActiveGameAndReconnectWithTheirToken() {
        Quiz quiz = quiz();
        PlayerScore host = new PlayerScore("Animateur", 0);
        host.setPlayerToken("host-token");
        GameSession active = new GameSession("123456", quiz.getTitle(), SessionStatus.QUESTION_ACTIVE,
                new ArrayList<>(List.of(host)), Instant.now());
        active.setQuizId(quiz.getId());
        active.setQuestionIndex(0);
        active.setQuestionStartedAt(Instant.now());
        active.setQuestionEndsAt(Instant.now().plusSeconds(10));

        when(quizRepository.findByPinCode("123456")).thenReturn(Optional.of(quiz));
        when(quizRepository.findById("quiz-id")).thenReturn(Optional.of(quiz));
        when(sessionRepository.findByPinCode("123456")).thenReturn(Optional.of(active));
        when(sessionRepository.save(any(GameSession.class))).thenAnswer(invocation -> invocation.getArgument(0));
        LiveGameService service = new LiveGameService(quizRepository, sessionRepository);

        LiveGameService.JoinResponse lastPlayer = null;
        for (int index = 0; index < 30; index++) {
            lastPlayer = service.join("123456", "Joueur " + index, null);
        }

        assertEquals(31, lastPlayer.session().players().size());
        assertEquals(SessionStatus.QUESTION_ACTIVE, lastPlayer.session().status());
        LiveGameService.JoinResponse reconnected = service.join("123456", "Joueur 29", lastPlayer.playerToken());
        assertEquals(31, reconnected.session().players().size());
        assertEquals(lastPlayer.playerToken(), reconnected.playerToken());
    }

    @Test
    void rejectsRejoiningAnotherPlayersNicknameWithoutItsToken() {
        Quiz quiz = quiz();
        PlayerScore player = new PlayerScore("Lea", 0);
        player.setPlayerToken("private-token");
        GameSession active = new GameSession("123456", quiz.getTitle(), SessionStatus.QUESTION_ACTIVE,
                new ArrayList<>(List.of(player)), Instant.now());
        active.setQuizId(quiz.getId());
        active.setQuestionIndex(0);
        active.setQuestionEndsAt(Instant.now().plusSeconds(10));

        when(quizRepository.findByPinCode("123456")).thenReturn(Optional.of(quiz));
        when(sessionRepository.findByPinCode("123456")).thenReturn(Optional.of(active));
        LiveGameService service = new LiveGameService(quizRepository, sessionRepository);

        assertThrows(ResponseStatusException.class, () -> service.join("123456", "Lea", null));
    }

    @Test
    void scoresAPlayerOnlyWhenEveryItemIsSubmittedInTheExpectedOrder() {
        QuestionItem orderQuestion = new QuestionItem("Ordonne les étapes.", 10, 1000,
                List.of("Étape A", "Étape B", "Étape C"), 0);
        orderQuestion.setType(com.jaweb.model.QuestionType.ORDER);
        orderQuestion.setCorrectOrder(List.of(1, 0, 2));
        Quiz quiz = new Quiz("Jaweb", "Classement", "Algorithmique", "123456",
                List.of(orderQuestion), Instant.now());
        quiz.setId("quiz-id");
        PlayerScore player = new PlayerScore("Lea", 0);
        player.setPlayerToken("player-token");
        GameSession active = new GameSession("123456", quiz.getTitle(), SessionStatus.QUESTION_ACTIVE,
                new ArrayList<>(List.of(player)), Instant.now());
        active.setQuizId(quiz.getId());
        active.setQuestionIndex(0);
        active.setQuestionEndsAt(Instant.now().plusSeconds(10));
        when(sessionRepository.findByPinCode("123456")).thenReturn(Optional.of(active));
        when(quizRepository.findById("quiz-id")).thenReturn(Optional.of(quiz));
        when(sessionRepository.save(any(GameSession.class))).thenAnswer(invocation -> invocation.getArgument(0));
        LiveGameService service = new LiveGameService(quizRepository, sessionRepository);

        LiveGameService.GameSessionView answered = service.answer("123456", "Lea", "player-token",
                null, List.of(1, 0, 2));

        assertEquals(com.jaweb.model.QuestionType.ORDER, answered.questionType());
        assertTrue(answered.players().get(0).score() >= 999);
        assertTrue(answered.players().get(0).answeredCurrentQuestion());
        assertEquals(List.of(1, 0, 2), player.getOrderAnswers().get(0));
        assertTrue(answered.players().get(0).answerHistory().isEmpty());
        assertEquals(List.of("Étape B", "Étape A", "Étape C"), player.getAnswerHistory().get(0).response());
        assertEquals(List.of("Étape B", "Étape A", "Étape C"),
                player.getAnswerHistory().get(0).expectedResponse());
        assertTrue(player.getAnswerHistory().get(0).correct());
    }

    @Test
    void advancesExpiredQuestionsAndFinishesAfterTheLastQuestion() {
        Quiz quiz = new Quiz("Jaweb", "Test quiz", "Sport", "123456", List.of(
                new QuestionItem("Question 1 ?", 10, 1000, List.of("A", "B"), 0),
                new QuestionItem("Question 2 ?", 10, 1000, List.of("A", "B"), 1)
        ), Instant.now());
        quiz.setId("quiz-id");
        GameSession active = new GameSession("123456", quiz.getTitle(), SessionStatus.QUESTION_ACTIVE,
                List.of(), Instant.now());
        active.setQuizId(quiz.getId());
        active.setQuestionIndex(0);
        active.setQuestionEndsAt(Instant.now().minusMillis(1));

        when(sessionRepository.findAll()).thenReturn(List.of(active));
        when(quizRepository.findById("quiz-id")).thenReturn(Optional.of(quiz));
        when(sessionRepository.save(any(GameSession.class))).thenAnswer(invocation -> invocation.getArgument(0));
        LiveGameService service = new LiveGameService(quizRepository, sessionRepository);

        service.advanceExpiredQuestions();

        assertEquals(SessionStatus.QUESTION_ACTIVE, active.getStatus());
        assertEquals(1, active.getQuestionIndex());
        assertEquals(10000, Duration.between(active.getQuestionStartedAt(), active.getQuestionEndsAt()).toMillis());

        active.setQuestionEndsAt(Instant.now().minusMillis(1));
        service.advanceExpiredQuestions();

        assertEquals(SessionStatus.FINISHED, active.getStatus());
        assertEquals(1, active.getQuestionIndex());
    }

    @Test
    void recordsTimedOutAnswersAndRevealsExpectedAnswersOnlyAfterTheGameFinishes() {
        Quiz quiz = quiz();
        PlayerScore player = new PlayerScore("Lea", 0);
        GameSession active = new GameSession("123456", quiz.getTitle(), SessionStatus.QUESTION_ACTIVE,
                new ArrayList<>(List.of(player)), Instant.now());
        active.setQuizId(quiz.getId());
        active.setQuestionIndex(0);
        active.setQuestionEndsAt(Instant.now().minusMillis(1));

        when(sessionRepository.findAll()).thenReturn(List.of(active));
        when(sessionRepository.findByPinCode("123456")).thenReturn(Optional.of(active));
        when(quizRepository.findById("quiz-id")).thenReturn(Optional.of(quiz));
        when(sessionRepository.save(any(GameSession.class))).thenAnswer(invocation -> invocation.getArgument(0));
        LiveGameService service = new LiveGameService(quizRepository, sessionRepository);

        service.advanceExpiredQuestions();

        assertEquals(SessionStatus.FINISHED, active.getStatus());
        assertEquals(1, player.getAnswerHistory().size());
        assertEquals(List.of("Aucune réponse (temps écoulé)"), player.getAnswerHistory().get(0).response());
        assertEquals(List.of("Oui"), player.getAnswerHistory().get(0).expectedResponse());
        assertEquals(0, player.getAnswerHistory().get(0).pointsEarned());
        assertTrue(!player.getAnswerHistory().get(0).correct());
        assertEquals(1, service.get("123456").players().get(0).answerHistory().size());
    }

    private Quiz quiz() {
        Quiz quiz = new Quiz("Jaweb", "Test quiz", "Sport", "123456",
                List.of(new QuestionItem("Question ?", 10, 1000, List.of("Non", "Oui"), 1)),
                Instant.now());
        quiz.setId("quiz-id");
        return quiz;
    }
}
