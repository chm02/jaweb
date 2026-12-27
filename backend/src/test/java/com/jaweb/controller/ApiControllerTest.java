package com.jaweb.controller;

import com.jaweb.model.Quiz;
import com.jaweb.model.QuestionItem;
import com.jaweb.model.Course;
import com.jaweb.repository.CourseRepository;
import com.jaweb.repository.QuizRepository;
import com.jaweb.service.LiveGameService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.mongodb.gridfs.GridFsTemplate;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.http.HttpStatus.NOT_FOUND;

@ExtendWith(MockitoExtension.class)
class ApiControllerTest {

    @Mock
    private QuizRepository quizRepository;

    @Mock
    private CourseRepository courseRepository;

    @Mock
    private GridFsTemplate gridFsTemplate;

    @Mock
    private LiveGameService liveGameService;

    private ApiController controller;
    private CourseController courseController;
    private GameController gameController;

    @BeforeEach
    void setUp() {
        controller = new ApiController(quizRepository, "test-secret");
        courseController = new CourseController(courseRepository, gridFsTemplate, controller);
        gameController = new GameController(quizRepository, liveGameService);
    }

    @Test
    void rejectsQuizCreationWithoutAdminToken() {
        ResponseEntity<?> response = controller.createQuiz(null, null, quiz());

        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
    }

    @Test
    void createsAQuestionWithAnOrderedAnswerUsingTheAdminToken() {
        ApiController.AdminTokenResponse token = (ApiController.AdminTokenResponse) controller.authenticateAdmin(
                new ApiController.AdminKeyRequest("test-secret")
        ).getBody();
        Quiz orderedQuiz = quiz();
        QuestionItem orderedQuestion = orderedQuiz.getQuestions().get(0);
        orderedQuestion.setType(com.jaweb.model.QuestionType.ORDER);
        orderedQuestion.setCorrectOrder(List.of(1, 0));
        when(quizRepository.save(any(Quiz.class))).thenAnswer(invocation -> invocation.getArgument(0));

        ResponseEntity<?> response = controller.createQuiz("Bearer " + token.token(), null, orderedQuiz);

        assertEquals(HttpStatus.CREATED, response.getStatusCode());
    }

    @Test
    void protectsCourseCreationAndPersistsChapterMetadataWithTheAdminToken() {
        assertEquals(HttpStatus.UNAUTHORIZED, courseController.create(null, null, course()).getStatusCode());
        ApiController.AdminTokenResponse token = (ApiController.AdminTokenResponse) controller.authenticateAdmin(
                new ApiController.AdminKeyRequest("test-secret")
        ).getBody();
        when(courseRepository.save(any(Course.class))).thenAnswer(invocation -> invocation.getArgument(0));

        ResponseEntity<?> response = courseController.create("Bearer " + token.token(), null, course());

        assertEquals(HttpStatus.CREATED, response.getStatusCode());
        verify(courseRepository).save(any(Course.class));
    }

    @Test
    void rejectsAnIncorrectAdminKey() {
        ResponseEntity<?> response = controller.authenticateAdmin(new ApiController.AdminKeyRequest("wrong"));

        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
    }

    @Test
    void acceptsTheDocumentedDevelopmentAdminKey() {
        ApiController developmentController = new ApiController(quizRepository, "admin123");

        ResponseEntity<?> response = developmentController.authenticateAdmin(
                new ApiController.AdminKeyRequest("admin123")
        );

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertInstanceOf(ApiController.AdminTokenResponse.class, response.getBody());
    }

    @Test
    void usesAdmin123OnlyWhenEnvironmentKeyIsUndefined() {
        MockEnvironment developmentEnvironment = new MockEnvironment();
        developmentEnvironment.setDefaultProfiles("dev");
        ApiController fallbackController = new ApiController(
                quizRepository,
                developmentEnvironment
        );
        ApiController configuredController = new ApiController(
                quizRepository,
                new MockEnvironment().withProperty("JA_WEB_ADMIN_KEY", "configured-secret")
        );

        ResponseEntity<?> fallbackResponse = fallbackController.authenticateAdmin(
                new ApiController.AdminKeyRequest("admin123")
        );
        ResponseEntity<?> configuredResponse = configuredController.authenticateAdmin(
                new ApiController.AdminKeyRequest("configured-secret")
        );
        ResponseEntity<?> rejectedFallback = configuredController.authenticateAdmin(
                new ApiController.AdminKeyRequest("admin123")
        );

        assertEquals(HttpStatus.OK, fallbackResponse.getStatusCode());
        assertEquals(HttpStatus.OK, configuredResponse.getStatusCode());
        assertEquals(HttpStatus.UNAUTHORIZED, rejectedFallback.getStatusCode());
    }

    @Test
    void doesNotUseDevelopmentAdminKeyOutsideDevProfile() {
        ApiController productionController = new ApiController(quizRepository, new MockEnvironment());

        ResponseEntity<?> response = productionController.authenticateAdmin(
                new ApiController.AdminKeyRequest("admin123")
        );

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.getStatusCode());
    }

    @Test
    void acceptsAdminKeyAndCreatesQuizWithIssuedToken() {
        ResponseEntity<?> authResponse = controller.authenticateAdmin(
                new ApiController.AdminKeyRequest("test-secret")
        );
        ApiController.AdminTokenResponse token = assertInstanceOf(
                ApiController.AdminTokenResponse.class,
                authResponse.getBody()
        );
        when(quizRepository.save(any(Quiz.class))).thenAnswer(invocation -> invocation.getArgument(0));

        ResponseEntity<?> createResponse = controller.createQuiz("Bearer " + token.token(), null, quiz());

        assertEquals(HttpStatus.CREATED, createResponse.getStatusCode());
        verify(quizRepository).save(any(Quiz.class));
    }

    @Test
    void rejectsQuizzesThatDoNotContainExactlyFiveQuestions() {
        ResponseEntity<?> authResponse = controller.authenticateAdmin(
                new ApiController.AdminKeyRequest("test-secret")
        );
        ApiController.AdminTokenResponse token = assertInstanceOf(
                ApiController.AdminTokenResponse.class,
                authResponse.getBody()
        );
        Quiz incompleteQuiz = quiz();
        incompleteQuiz.setQuestions(incompleteQuiz.getQuestions().subList(0, 4));

        ResponseEntity<?> response = controller.createQuiz("Bearer " + token.token(), null, incompleteQuiz);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
    }

    @Test
    void updatesQuizWithIssuedAdminToken() {
        ResponseEntity<?> authResponse = controller.authenticateAdmin(
                new ApiController.AdminKeyRequest("test-secret")
        );
        ApiController.AdminTokenResponse token = assertInstanceOf(
                ApiController.AdminTokenResponse.class,
                authResponse.getBody()
        );
        Quiz existing = quiz();
        existing.setId("quiz-id");
        when(quizRepository.findById("quiz-id")).thenReturn(Optional.of(existing));
        when(quizRepository.save(any(Quiz.class))).thenAnswer(invocation -> invocation.getArgument(0));

        ResponseEntity<?> response = controller.updateQuiz("Bearer " + token.token(), null, "quiz-id", quiz());

        assertEquals(HttpStatus.OK, response.getStatusCode());
        verify(quizRepository).save(any(Quiz.class));
    }

    @Test
    void deletesQuizWithIssuedAdminToken() {
        ResponseEntity<?> authResponse = controller.authenticateAdmin(
                new ApiController.AdminKeyRequest("test-secret")
        );
        ApiController.AdminTokenResponse token = assertInstanceOf(
                ApiController.AdminTokenResponse.class,
                authResponse.getBody()
        );
        when(quizRepository.existsById("quiz-id")).thenReturn(true);

        ResponseEntity<?> response = controller.deleteQuiz("Bearer " + token.token(), null, "quiz-id");

        assertEquals(HttpStatus.NO_CONTENT, response.getStatusCode());
        verify(quizRepository).deleteById("quiz-id");
    }

    @Test
    void acceptsConfiguredAdminKeyHeaderForQuizCreation() {
        when(quizRepository.save(any(Quiz.class))).thenAnswer(invocation -> invocation.getArgument(0));

        ResponseEntity<?> response = controller.createQuiz(null, "test-secret", quiz());

        assertEquals(HttpStatus.CREATED, response.getStatusCode());
        verify(quizRepository).save(any(Quiz.class));
    }

    @Test
    void acceptsConfiguredAdminKeyHeaderForQuizUpdateAndDeletion() {
        Quiz existing = quiz();
        existing.setId("quiz-id");
        when(quizRepository.findById("quiz-id")).thenReturn(Optional.of(existing));
        when(quizRepository.save(any(Quiz.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(quizRepository.existsById("quiz-id")).thenReturn(true);

        ResponseEntity<?> updateResponse = controller.updateQuiz(null, "test-secret", "quiz-id", quiz());
        ResponseEntity<?> deleteResponse = controller.deleteQuiz(null, "test-secret", "quiz-id");

        assertEquals(HttpStatus.OK, updateResponse.getStatusCode());
        assertEquals(HttpStatus.NO_CONTENT, deleteResponse.getStatusCode());
        verify(quizRepository).deleteById("quiz-id");
    }

    @Test
    void refusesAdminAuthenticationWhenKeyIsNotConfigured() {
        ApiController unconfiguredController = new ApiController(quizRepository, " ");

        ResponseEntity<?> response = unconfiguredController.authenticateAdmin(
                new ApiController.AdminKeyRequest("anything")
        );

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.getStatusCode());
    }

    @Test
    void servesQuizAndSessionReadsAndReturnsNotFoundForUnknownPin() throws Exception {
        Quiz quiz = new Quiz("Jaweb", "Quiz de test", "Sport",
                List.of(new QuestionItem("Question publique ?", 5, 1000, List.of("A", "B"), 1)),
                Instant.now());
        when(quizRepository.findAll()).thenReturn(List.of(quiz));
        when(liveGameService.get("739204")).thenThrow(new ResponseStatusException(NOT_FOUND));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(gameController).build();

        String response = mvc.perform(get("/api/quizzes"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertTrue(response.contains("Question publique ?"));
        assertTrue(response.contains("\"options\":[\"A\",\"B\"]"));
        assertFalse(response.contains("correctOptionIndex"));
        mvc.perform(get("/api/sessions/739204")).andExpect(status().isNotFound());
    }

    @Test
    void reportsMongoReadFailuresAsServiceUnavailable() throws Exception {
        when(quizRepository.findAll()).thenThrow(new DataAccessResourceFailureException("MongoDB offline"));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(gameController)
                .setControllerAdvice(new ApiExceptionHandler())
                .build();

        mvc.perform(get("/api/quizzes")).andExpect(status().isServiceUnavailable());
    }

    private Quiz quiz() {
        List<QuestionItem> questions = java.util.stream.IntStream.range(0, 5)
                .mapToObj(index -> new QuestionItem(
                        "Question " + index,
                        5,
                        1000,
                        List.of("Option A", "Option B"),
                        0
                ))
                .toList();
        return new Quiz("Jaweb", "Quiz de test", "Sport", questions, Instant.now());
    }

    private Course course() {
        Course course = new Course();
        course.setTitle("Introduction aux API");
        course.setCategory("Développement Web & API");
        Course.Chapter chapter = new Course.Chapter();
        chapter.setId("chapter-id");
        chapter.setTitle("HTTP");
        course.setChapters(List.of(chapter));
        return course;
    }
}
