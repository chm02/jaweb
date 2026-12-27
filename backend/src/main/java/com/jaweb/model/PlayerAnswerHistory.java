package com.jaweb.model;

import java.time.Instant;
import java.util.List;

public record PlayerAnswerHistory(
        int questionIndex,
        String question,
        QuestionType type,
        List<String> response,
        List<String> expectedResponse,
        boolean correct,
        int pointsEarned,
        Instant answeredAt
) {}
