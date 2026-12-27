package com.jaweb.controller;

import com.jaweb.model.Quiz;
import com.jaweb.repository.QuizRepository;
import com.jaweb.service.LiveGameService;
import com.jaweb.service.LiveGameService.AnswerRequest;
import com.jaweb.service.LiveGameService.GameSessionView;
import com.jaweb.service.LiveGameService.JoinRequest;
import com.jaweb.service.LiveGameService.JoinResponse;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;

@RestController
@RequestMapping("/api")
public class GameController {

    private final QuizRepository quizRepository;
    private final LiveGameService liveGameService;

    public GameController(QuizRepository quizRepository, LiveGameService liveGameService) {
        this.quizRepository = quizRepository;
        this.liveGameService = liveGameService;
    }

    @GetMapping("/quizzes")
    public List<QuizSummary> quizzes() {
        return quizRepository.findAll().stream()
                .map(quiz -> new QuizSummary(
                        quiz.getId(),
                        quiz.getHostName(),
                        quiz.getTitle(),
                        quiz.getCategory(),
                        quiz.getPinCode(),
                        quiz.getCreatedAt(),
                        quiz.getQuestions() == null ? 0 : quiz.getQuestions().size(),
                        quiz.getQuestions() == null ? List.of() : quiz.getQuestions().stream()
                                .map(question -> new QuestionSummary(
                                        question.getPrompt(),
                                        question.getOptions(),
                                        question.getTimeLimitSec(),
                                        question.getBasePoints(),
                                        question.getType()
                                ))
                                .toList()
                ))
                .toList();
    }

    @GetMapping("/sessions/{pinCode}")
    public GameSessionView session(@PathVariable String pinCode) {
        return liveGameService.get(pinCode);
    }

    @GetMapping(value = "/sessions/{pinCode}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter events(@PathVariable String pinCode) {
        return liveGameService.subscribe(pinCode);
    }

    @PostMapping("/sessions/{pinCode}/join")
    public JoinResponse join(@PathVariable String pinCode, @RequestBody JoinRequest request) {
        return liveGameService.join(pinCode, request.nickname(), request.playerToken());
    }

    @PostMapping("/sessions/{pinCode}/start")
    public GameSessionView start(@PathVariable String pinCode) {
        return liveGameService.start(pinCode);
    }

    @PostMapping("/sessions/{pinCode}/open")
    public GameSessionView open(@PathVariable String pinCode) {
        return liveGameService.openSession(pinCode);
    }

    @PostMapping("/sessions/{pinCode}/answers")
    public GameSessionView answer(@PathVariable String pinCode, @RequestBody AnswerRequest request) {
        return liveGameService.answer(pinCode, request.nickname(), request.playerToken(),
                request.optionIndex(), request.orderedOptionIndexes());
    }

    @Scheduled(fixedRate = 100)
    public void advanceExpiredQuestions() {
        liveGameService.advanceExpiredQuestions();
    }

    public record QuizSummary(
            String id,
            String hostName,
            String title,
            String category,
            String pinCode,
            java.time.Instant createdAt,
            int questionCount,
            List<QuestionSummary> questions
    ) {}

    public record QuestionSummary(String prompt, List<String> options, int timeLimitSec, int basePoints,
                                  com.jaweb.model.QuestionType type) {}
}
