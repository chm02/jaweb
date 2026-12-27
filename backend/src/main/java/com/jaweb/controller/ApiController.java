package com.jaweb.controller;

import com.jaweb.model.Quiz;
import com.jaweb.model.QuestionItem;
import com.jaweb.repository.QuizRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@RestController
@RequestMapping("/api")
public class ApiController {

    private static final Logger LOGGER = LoggerFactory.getLogger(ApiController.class);
    private static final Duration ADMIN_TOKEN_LIFETIME = Duration.ofMinutes(15);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final QuizRepository quizRepository;
    private final String adminKey;
    private final ConcurrentMap<String, Instant> adminTokens = new ConcurrentHashMap<>();

    @Autowired
    public ApiController(QuizRepository quizRepository, Environment environment) {
        this.quizRepository = quizRepository;
        boolean keyConfigured = environment.containsProperty("JA_WEB_ADMIN_KEY");
        boolean developmentProfile = environment.acceptsProfiles(Profiles.of("dev"));
        this.adminKey = keyConfigured
                ? environment.getProperty("JA_WEB_ADMIN_KEY", "")
                : developmentProfile ? "admin123" : "";
        if (keyConfigured && adminKey.isBlank()) {
            LOGGER.error("JA_WEB_ADMIN_KEY is defined but empty; admin authentication is disabled.");
        } else if (keyConfigured) {
            LOGGER.info("Admin authentication key loaded from JA_WEB_ADMIN_KEY.");
        } else if (developmentProfile) {
            LOGGER.warn("JA_WEB_ADMIN_KEY is not set; using the development fallback admin key.");
        } else {
            LOGGER.error("JA_WEB_ADMIN_KEY is not set outside dev; admin authentication is disabled.");
        }
    }

    ApiController(QuizRepository quizRepository, String adminKey) {
        this.quizRepository = quizRepository;
        this.adminKey = adminKey;
    }

    @org.springframework.web.bind.annotation.GetMapping("/admin/quizzes")
    public ResponseEntity<?> adminQuizzes(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestHeader(value = "X-Admin-Key", required = false) String adminKeyHeader) {
        if (!isAdmin(authorization, adminKeyHeader)) return unauthorized();
        return ResponseEntity.ok(quizRepository.findAll());
    }

    @PostMapping("/admin/auth")
    public ResponseEntity<?> authenticateAdmin(@RequestBody AdminKeyRequest request) {
        if (adminKey.isBlank()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(new ApiError("L’accès administrateur n’est pas configuré."));
        }
        if (request == null || request.key() == null || !matchesKey(request.key())) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new ApiError("Mot clé administrateur invalide."));
        }

        Instant expiresAt = Instant.now().plus(ADMIN_TOKEN_LIFETIME);
        String token = UUID.randomUUID().toString();
        removeExpiredTokens();
        adminTokens.put(token, expiresAt);
        return ResponseEntity.ok(new AdminTokenResponse(token, expiresAt));
    }

    @PostMapping("/quizzes")
    public ResponseEntity<?> createQuiz(@RequestHeader(value = "Authorization", required = false) String authorization,
                                        @RequestHeader(value = "X-Admin-Key", required = false) String adminKeyHeader,
                                        @RequestBody Quiz quiz) {
        if (!isAdmin(authorization, adminKeyHeader)) return unauthorized();
        String validationError = validateQuiz(quiz);
        if (validationError != null) {
            return ResponseEntity.badRequest().body(new ApiError(validationError));
        }

        quiz.setId(null);
        if (isBlank(quiz.getPinCode())) quiz.setPinCode(generatePinCode());
        if (quiz.getCreatedAt() == null) quiz.setCreatedAt(Instant.now());
        return ResponseEntity.status(HttpStatus.CREATED).body(quizRepository.save(quiz));
    }

    @PutMapping("/quizzes/{id}")
    public ResponseEntity<?> updateQuiz(@RequestHeader(value = "Authorization", required = false) String authorization,
                                        @RequestHeader(value = "X-Admin-Key", required = false) String adminKeyHeader,
                                        @PathVariable String id,
                                        @RequestBody Quiz quiz) {
        if (!isAdmin(authorization, adminKeyHeader)) return unauthorized();
        String validationError = validateQuiz(quiz);
        if (validationError != null) {
            return ResponseEntity.badRequest().body(new ApiError(validationError));
        }

        return quizRepository.findById(id)
                .map(existing -> {
                    quiz.setId(id);
                    if (isBlank(quiz.getPinCode())) quiz.setPinCode(existing.getPinCode());
                    if (quiz.getCreatedAt() == null) quiz.setCreatedAt(existing.getCreatedAt());
                    return ResponseEntity.ok(quizRepository.save(quiz));
                })
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @DeleteMapping("/quizzes/{id}")
    public ResponseEntity<?> deleteQuiz(@RequestHeader(value = "Authorization", required = false) String authorization,
                                        @RequestHeader(value = "X-Admin-Key", required = false) String adminKeyHeader,
                                        @PathVariable String id) {
        if (!isAdmin(authorization, adminKeyHeader)) return unauthorized();
        if (!quizRepository.existsById(id)) return ResponseEntity.notFound().build();
        quizRepository.deleteById(id);
        return ResponseEntity.noContent().build();
    }

    private boolean matchesKey(String suppliedKey) {
        if (adminKey.isBlank() || suppliedKey == null) return false;
        return MessageDigest.isEqual(
                adminKey.getBytes(StandardCharsets.UTF_8),
                suppliedKey.getBytes(StandardCharsets.UTF_8)
        );
    }

    private boolean isAdmin(String authorization, String suppliedAdminKey) {
        if (matchesKey(suppliedAdminKey)) return true;
        if (authorization == null || !authorization.startsWith("Bearer ")) return false;
        String token = authorization.substring("Bearer ".length()).trim();
        Instant expiresAt = adminTokens.get(token);
        if (expiresAt == null) return false;
        if (!expiresAt.isAfter(Instant.now())) {
            adminTokens.remove(token, expiresAt);
            return false;
        }
        return true;
    }

    public boolean isAdminRequest(String authorization, String suppliedAdminKey) {
        return isAdmin(authorization, suppliedAdminKey);
    }

    private void removeExpiredTokens() {
        Instant now = Instant.now();
        adminTokens.entrySet().removeIf(entry -> !entry.getValue().isAfter(now));
    }

    private ResponseEntity<ApiError> unauthorized() {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(new ApiError("Authentification administrateur requise ou expirée."));
    }

    private String validateQuiz(Quiz quiz) {
        if (quiz == null) return "Le quiz est obligatoire.";
        if (isBlank(quiz.getTitle())) return "Le titre du quiz est obligatoire.";
        if (isBlank(quiz.getCategory())) return "La catégorie du quiz est obligatoire.";
        if (isBlank(quiz.getHostName())) return "Le nom de l’animateur est obligatoire.";
        if (quiz.getQuestions() == null || quiz.getQuestions().size() != 5) {
            return "Un quiz doit contenir exactement 5 questions.";
        }
        for (QuestionItem question : quiz.getQuestions()) {
            if (question == null || isBlank(question.getPrompt())) {
                return "Chaque question doit contenir un énoncé.";
            }
            if (question.getOptions() == null || question.getOptions().size() < 2
                    || question.getOptions().stream().anyMatch(this::isBlank)) {
                return "Chaque question doit proposer des réponses et un index de bonne réponse valide.";
            }
            if (question.getType() == com.jaweb.model.QuestionType.ORDER) {
                if (question.getCorrectOrder() == null
                        || question.getCorrectOrder().size() != question.getOptions().size()
                        || question.getCorrectOrder().stream().anyMatch(index -> index == null
                        || index < 0 || index >= question.getOptions().size())
                        || question.getCorrectOrder().stream().distinct().count() != question.getOptions().size()) {
                    return "Chaque question de classement doit définir un ordre complet et valide.";
                }
            } else if (question.getCorrectOptionIndex() < 0
                    || question.getCorrectOptionIndex() >= question.getOptions().size()) {
                return "Chaque question doit proposer un index de bonne réponse valide.";
            }
        }
        return null;
    }

    private String generatePinCode() {
        String pin;
        do {
            pin = String.format("%06d", RANDOM.nextInt(1_000_000));
        } while (quizRepository.findByPinCode(pin).isPresent());
        return pin;
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    public record AdminKeyRequest(String key) {}
    public record AdminTokenResponse(String token, Instant expiresAt) {}
    public record ApiError(String message) {}
}
