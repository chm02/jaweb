package com.jaweb.config;

import com.jaweb.model.Course;
import com.jaweb.repository.CourseRepository;
import org.bson.types.ObjectId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.data.mongodb.gridfs.GridFsTemplate;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Component
public class CourseSeeder implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(CourseSeeder.class);
    private final CourseRepository courseRepository;
    private final GridFsTemplate gridFsTemplate;

    public CourseSeeder(CourseRepository courseRepository, GridFsTemplate gridFsTemplate) {
        this.courseRepository = courseRepository;
        this.gridFsTemplate = gridFsTemplate;
    }

    @Override
    public void run(String... args) {
        if (courseRepository.count() > 0) {
            log.info("Catalogue de cours déjà renseigné : aucun cours de démonstration ajouté.");
            return;
        }
        seedCourse("Algorithmique & Structures de données", "Algorithmique pour bien raisonner",
                "Les bases pour concevoir des solutions efficaces et choisir les bonnes structures.",
                "Complexité et structures fondamentales",
                "Complexité temporelle et spatiale, tableaux, piles, files, listes et arbres.");
        seedCourse("Développement Web & API", "Développer le Web moderne",
                "Du navigateur aux API HTTP : les composants d’une application web.",
                "HTTP, HTML et API REST",
                "Requêtes et réponses HTTP, méthodes, codes de statut, HTML sémantique et contrats REST.");
        seedCourse("Bases de données & SQL/NoSQL", "Persistance des données",
                "Modéliser, interroger et faire évoluer des données relationnelles et documentaires.",
                "SQL, index et documents",
                "Modèle relationnel, jointures, agrégations, index et documents MongoDB.");
        seedCourse("Réseaux & Cybersécurité", "Réseaux et sécurité pratique",
                "Comprendre les échanges réseau et appliquer les principes essentiels de sécurité.",
                "Protocoles, TLS et hygiène numérique",
                "DNS, TCP/IP, HTTPS, gestion des secrets, mises à jour et authentification multifacteur.");
        log.info("Quatre cours informatiques et leurs supports PDF de démonstration ont été ajoutés.");
    }

    private void seedCourse(String category, String title, String description, String chapterTitle, String content) {
        Course course = new Course();
        course.setTitle(title);
        course.setCategory(category);
        course.setDescription(description);
        course.setCreatedAt(Instant.now());

        Course.Chapter chapter = new Course.Chapter();
        chapter.setId(UUID.randomUUID().toString());
        chapter.setTitle(chapterTitle);
        chapter.setDescription(content);

        byte[] pdf = createPdf(title, chapterTitle, content);
        String filename = slug(chapterTitle) + ".pdf";
        ObjectId storageId = gridFsTemplate.store(new ByteArrayInputStream(pdf), filename, "application/pdf");
        Course.PdfMaterial metadata = new Course.PdfMaterial();
        metadata.setStorageId(storageId.toHexString());
        metadata.setFilename(filename);
        metadata.setContentType("application/pdf");
        metadata.setSize(pdf.length);
        metadata.setUploadedAt(Instant.now());
        chapter.setPdf(metadata);
        course.setChapters(List.of(chapter));
        courseRepository.save(course);
    }

    private byte[] createPdf(String courseTitle, String chapterTitle, String description) {
        String[] objects = new String[5];
        objects[0] = "<< /Type /Catalog /Pages 2 0 R >>";
        objects[1] = "<< /Type /Pages /Kids [3 0 R] /Count 1 >>";
        objects[2] = "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] "
                + "/Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>";
        objects[3] = "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>";
        String stream = "BT /F1 16 Tf 50 740 Td (" + pdfText(courseTitle) + ") Tj "
                + "0 -34 Td /F1 13 Tf (" + pdfText(chapterTitle) + ") Tj "
                + "0 -34 Td /F1 11 Tf (" + pdfText(description) + ") Tj ET\n";
        objects[4] = "<< /Length " + stream.getBytes(StandardCharsets.US_ASCII).length
                + " >>\nstream\n" + stream + "endstream";

        StringBuilder pdf = new StringBuilder("%PDF-1.4\n");
        int[] offsets = new int[objects.length + 1];
        for (int index = 0; index < objects.length; index++) {
            offsets[index + 1] = pdf.toString().getBytes(StandardCharsets.US_ASCII).length;
            pdf.append(index + 1).append(" 0 obj\n").append(objects[index]).append("\nendobj\n");
        }
        int xrefOffset = pdf.toString().getBytes(StandardCharsets.US_ASCII).length;
        pdf.append("xref\n0 ").append(offsets.length).append("\n0000000000 65535 f \n");
        for (int index = 1; index < offsets.length; index++) {
            pdf.append(String.format("%010d 00000 n \n", offsets[index]));
        }
        pdf.append("trailer\n<< /Size ").append(offsets.length)
                .append(" /Root 1 0 R >>\nstartxref\n").append(xrefOffset).append("\n%%EOF\n");
        return pdf.toString().getBytes(StandardCharsets.US_ASCII);
    }

    private String pdfText(String text) {
        return text.replaceAll("[^\\x20-\\x7E]", "?").replace("\\", "\\\\")
                .replace("(", "\\(").replace(")", "\\)");
    }

    private String slug(String value) {
        return value.toLowerCase().replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
    }
}
