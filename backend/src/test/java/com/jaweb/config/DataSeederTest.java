package com.jaweb.config;

import com.jaweb.model.Quiz;
import com.jaweb.repository.QuizRepository;
import com.jaweb.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DataSeederTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private QuizRepository quizRepository;

    @Test
    void seedsOneQuizForEachCategoryWhenNoDemoQuizzesExist() {
        DataSeeder seeder = new DataSeeder(userRepository, quizRepository, "", "");

        seeder.run();

        ArgumentCaptor<Quiz> quizzes = ArgumentCaptor.forClass(Quiz.class);
        verify(quizRepository, times(5)).save(quizzes.capture());
        assertEquals(
                List.of("Algorithmique & Structures de données", "Développement Web & API",
                        "Bases de données & SQL/NoSQL", "Réseaux & Cybersécurité", "Architecture & DevOps"),
                quizzes.getAllValues().stream().map(Quiz::getCategory).toList()
        );
        assertEquals(List.of("739204", "482615", "916307", "274831", "650192"),
                quizzes.getAllValues().stream().map(Quiz::getPinCode).toList());
        assertEquals(List.of(5, 5, 5, 5, 5), quizzes.getAllValues().stream()
                .map(quiz -> quiz.getQuestions().size()).toList());
        assertEquals(List.of(10, 10, 10, 10, 10), quizzes.getAllValues().get(0).getQuestions().stream()
                .map(com.jaweb.model.QuestionItem::getTimeLimitSec).toList());
        assertEquals(com.jaweb.model.QuestionType.ORDER,
                quizzes.getAllValues().get(0).getQuestions().get(2).getType());
    }

    @Test
    void completesAnExistingIncompleteDemoQuizAndPreservesItsPin() {
        Quiz existing = new Quiz("Jaweb", "Algorithmique — les fondamentaux", "Algorithmique & Structures de données",
                List.of(new com.jaweb.model.QuestionItem("Question personnalisée ?", 9, 200,
                        List.of("Oui", "Non"), 0)), java.time.Instant.now());
        existing.setPinCode("654321");
        when(quizRepository.findByTitle(existing.getTitle())).thenReturn(java.util.Optional.of(existing));
        DataSeeder seeder = new DataSeeder(userRepository, quizRepository, "", "");

        seeder.run();

        verify(quizRepository, times(5)).save(any(Quiz.class));
        assertEquals(5, existing.getQuestions().size());
        assertEquals("654321", existing.getPinCode());
    }

    @Test
    void preservesExistingQuizContentWhenItsQuestionsAlreadyUseTenSeconds() {
        Quiz existing = new Quiz("Jaweb", "Algorithmique — les fondamentaux", "Algorithmique & Structures de données",
                List.of(new com.jaweb.model.QuestionItem("Question personnalisée ?", 10, 200,
                        List.of("Oui", "Non"), 0),
                        new com.jaweb.model.QuestionItem("Q2", 10, 200, List.of("Oui", "Non"), 0),
                        new com.jaweb.model.QuestionItem("Q3", 10, 200, List.of("Oui", "Non"), 0),
                        new com.jaweb.model.QuestionItem("Q4", 10, 200, List.of("Oui", "Non"), 0),
                        new com.jaweb.model.QuestionItem("Q5", 10, 200, List.of("Oui", "Non"), 0)),
                java.time.Instant.now());
        when(quizRepository.findByTitle(existing.getTitle())).thenReturn(java.util.Optional.of(existing));
        when(quizRepository.findAll()).thenReturn(List.of(existing));
        DataSeeder seeder = new DataSeeder(userRepository, quizRepository, "", "");

        seeder.run();

        verify(quizRepository, times(4)).save(any(Quiz.class));
        assertEquals(List.of(10, 10, 10, 10, 10), existing.getQuestions().stream()
                .map(com.jaweb.model.QuestionItem::getTimeLimitSec).toList());
        assertEquals("Question personnalisée ?", existing.getQuestions().get(0).getPrompt());
    }
}
