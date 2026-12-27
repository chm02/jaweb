package com.jaweb.config;

import com.jaweb.model.QuestionItem;
import com.jaweb.model.QuestionType;
import com.jaweb.model.Quiz;
import com.jaweb.model.User;
import com.jaweb.repository.QuizRepository;
import com.jaweb.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

@Component
public class DataSeeder implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DataSeeder.class);

    private final UserRepository userRepository;
    private final QuizRepository quizRepository;
    private final String karimPassword;
    private final String salmaPassword;

    public DataSeeder(UserRepository userRepository,
                      QuizRepository quizRepository,
                      @Value("${JA_WEB_SEED_KARIM_PASSWORD:}") String karimPassword,
                      @Value("${JA_WEB_SEED_SALMA_PASSWORD:}") String salmaPassword) {
        this.userRepository = userRepository;
        this.quizRepository = quizRepository;
        this.karimPassword = karimPassword;
        this.salmaPassword = salmaPassword;
    }

    @Override
    public void run(String... args) {
        seedUsers();
        seedQuizzes();
    }

    private void seedUsers() {
        if (userRepository.count() > 0) {
            log.info("Collection users déjà remplie : aucune insertion.");
            return;
        }

        if (karimPassword.isBlank() || salmaPassword.isBlank()) {
            log.info("Variables de mots de passe de démonstration absentes : comptes animateurs non insérés.");
            return;
        }

        Instant now = Instant.now();
        userRepository.save(new User("Karim", "karim@jaweb.ma", karimPassword, now));
        userRepository.save(new User("Salma", "salma@jaweb.ma", salmaPassword, now));
        log.info("Animateurs insérés : Karim (karim@jaweb.ma) et Salma (salma@jaweb.ma).");
    }

    private void seedQuizzes() {
        List<Quiz> catalogue = List.of(
                new Quiz("Jaweb", "Algorithmique — les fondamentaux", "Algorithmique & Structures de données", "739204", List.of(
                        question("Quelle structure fonctionne selon le principe LIFO ?", 0, "Pile", "File", "Arbre", "Graphe"),
                        question("Quel est le coût moyen d’une recherche dans une table de hachage ?", 1, "O(n)", "O(1)", "O(log n)", "O(n²)"),
                        orderQuestion("Ordonne les étapes d’un tri par insertion sur le tableau.", List.of("Prendre la clé", "Comparer à gauche", "Décaler les valeurs", "Insérer la clé"), 0, 1, 2, 3),
                        question("Quel parcours visite d’abord la racine d’un arbre ?", 0, "Préfixe", "Infixe", "Suffixe", "En largeur"),
                        trapQuestion("Quelle affirmation sur la recherche dichotomique est fausse ?", 3, "Le tableau doit être trié", "Le temps est logarithmique", "Chaque étape réduit la zone de recherche", "Elle fonctionne sans ordre préalable")
                ), Instant.now()),
                new Quiz("Jaweb", "Développement Web & API", "Développement Web & API", "482615", List.of(
                        question("Quel code HTTP indique une création réussie ?", 1, "200", "201", "301", "404"),
                        orderQuestion("Ordonne les étapes d’une requête HTTP.", List.of("Le client envoie la requête", "Le serveur traite la route", "Le serveur construit la réponse", "Le client lit la réponse"), 0, 1, 2, 3),
                        trapQuestion("Quelle affirmation sur HTTPS est fausse ?", 2, "Il chiffre le transport", "Il authentifie le serveur avec un certificat", "Il chiffre automatiquement les données en base", "Il utilise TLS"),
                        question("Quel élément HTML décrit le contenu principal d’une page ?", 0, "<main>", "<aside>", "<footer>", "<meta>"),
                        question("Quel verbe HTTP est normalement idempotent pour remplacer une ressource ?", 2, "POST", "PATCH", "PUT", "CONNECT")
                ), Instant.now()),
                new Quiz("Jaweb", "Bases de données — SQL & NoSQL", "Bases de données & SQL/NoSQL", "916307", List.of(
                        question("Quelle clause filtre les groupes après agrégation ?", 2, "WHERE", "ORDER BY", "HAVING", "LIMIT"),
                        question("Quel index convient souvent à une recherche géospatiale MongoDB ?", 1, "hashed", "2dsphere", "text", "unique"),
                        orderQuestion("Ordonne les clauses SQL d’une requête simple.", List.of("SELECT", "FROM", "WHERE", "ORDER BY"), 0, 1, 2, 3),
                        trapQuestion("Quelle affirmation sur une clé primaire est fausse ?", 3, "Elle identifie une ligne", "Elle doit être unique", "Elle ne devrait pas être nulle", "Une table peut en avoir plusieurs indépendantes"),
                        question("Quel opérateur MongoDB sélectionne une valeur supérieure à un seuil ?", 0, "$gt", "$in", "$set", "$push")
                ), Instant.now()),
                new Quiz("Jaweb", "Réseaux & Cybersécurité", "Réseaux & Cybersécurité", "274831", List.of(
                        question("Quel protocole sécurise la navigation web ?", 1, "FTP", "HTTPS", "Telnet", "HTTP"),
                        question("Quel port est standard pour SSH ?", 2, "21", "25", "22", "53"),
                        trapQuestion("Quelle pratique faut-il éviter pour se protéger du phishing ?", 1, "Vérifier le domaine avant de suivre un lien", "Réutiliser son mot de passe", "Désactiver les mises à jour", "Partager son code MFA"),
                        orderQuestion("Ordonne les couches de la pile TCP/IP de l’application vers l’accès réseau.", List.of("Application", "Transport", "Internet", "Accès réseau"), 0, 1, 2, 3),
                        question("Quel mécanisme ajoute une seconde preuve d’identité ?", 3, "NAT", "DNS", "VPN seul", "MFA")
                ), Instant.now()),
                new Quiz("Jaweb", "Architecture & DevOps", "Architecture & DevOps", "650192", List.of(
                        question("Quel outil décrit l’infrastructure sous forme de code ?", 1, "Figma", "Terraform", "Jest", "Vite"),
                        orderQuestion("Ordonne les étapes classiques d’un pipeline CI/CD.", List.of("Commit", "Build", "Tests", "Déploiement"), 0, 1, 2, 3),
                        trapQuestion("Quelle affirmation sur les conteneurs est fausse ?", 3, "Ils partagent le noyau de l’hôte", "Ils isolent des processus", "Une image peut être versionnée", "Chaque conteneur embarque un noyau complet indépendant"),
                        question("Quel motif répartit les requêtes entre plusieurs instances ?", 2, "Circuit breaker", "Saga", "Load balancer", "Singleton"),
                        question("Quel signal est principalement associé à l’observabilité des performances ?", 0, "Métriques", "Maquettes", "Migrations", "Branches Git")
                ), Instant.now())
        );

        List<String> legacyTitles = List.of("Le défi des champions", "Conjugaison express", "Culture générale & logique");
        for (Quiz existing : quizRepository.findAll()) {
            if (legacyTitles.contains(existing.getTitle())) {
                quizRepository.delete(existing);
                log.info("Ancien quiz de démonstration supprimé lors de la migration informatique : {}.", existing.getTitle());
            }
        }
        for (Quiz seed : catalogue) {
            var existingQuiz = quizRepository.findByTitle(seed.getTitle());
            if (existingQuiz.isPresent()) {
                Quiz existing = existingQuiz.get();
                if (existing.getQuestions() == null || existing.getQuestions().size() != 5
                        || existing.getQuestions().stream().anyMatch(question ->
                        question.getType() == null || question.getTimeLimitSec() != 10)) {
                    existing.setQuestions(seed.getQuestions());
                    existing.setCategory(seed.getCategory());
                    if (existing.getPinCode() == null || existing.getPinCode().isBlank()) {
                        existing.setPinCode(seed.getPinCode());
                    }
                    quizRepository.save(existing);
                    log.info("Quiz de démonstration incomplet complété à cinq questions : {}.", seed.getTitle());
                } else {
                    log.info("Quiz de démonstration complet déjà présent, données conservées : {}.", seed.getTitle());
                }
                continue;
            }
            quizRepository.save(seed);
        }
        updateQuestionDurations();
        log.info("Catalogue informatique vérifié : cinq catégories de quiz sont disponibles avec des questions de 10 secondes.");
    }

    private void updateQuestionDurations() {
        for (Quiz quiz : quizRepository.findAll()) {
            if (quiz.getQuestions() == null) {
                continue;
            }
            boolean changed = false;
            for (QuestionItem question : quiz.getQuestions()) {
                if (question != null && question.getTimeLimitSec() != 10) {
                    question.setTimeLimitSec(10);
                    changed = true;
                }
            }
            if (changed) {
                quizRepository.save(quiz);
            }
        }
    }

    private QuestionItem question(String prompt, int correctOptionIndex, String... options) {
        return new QuestionItem(prompt, 10, 1000, List.of(options), correctOptionIndex);
    }

    private QuestionItem trapQuestion(String prompt, int correctOptionIndex, String... options) {
        QuestionItem question = question(prompt, correctOptionIndex, options);
        question.setType(QuestionType.TRAP);
        return question;
    }

    private QuestionItem orderQuestion(String prompt, List<String> options, Integer... correctOrder) {
        QuestionItem question = question(prompt, 0, options.toArray(String[]::new));
        question.setType(QuestionType.ORDER);
        question.setCorrectOrder(List.of(correctOrder));
        return question;
    }
}
