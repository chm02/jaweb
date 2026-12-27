package com.jaweb.controller;

import com.jaweb.model.Course;
import com.jaweb.repository.CourseRepository;
import com.mongodb.client.gridfs.model.GridFSFile;
import org.bson.types.ObjectId;
import org.springframework.core.io.Resource;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.gridfs.GridFsResource;
import org.springframework.data.mongodb.gridfs.GridFsTemplate;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping("/api")
public class CourseController {

    private static final long MAX_PDF_SIZE = 20L * 1024 * 1024;

    private final CourseRepository courseRepository;
    private final GridFsTemplate gridFsTemplate;
    private final ApiController apiController;

    public CourseController(CourseRepository courseRepository, GridFsTemplate gridFsTemplate,
                            ApiController apiController) {
        this.courseRepository = courseRepository;
        this.gridFsTemplate = gridFsTemplate;
        this.apiController = apiController;
    }

    @GetMapping("/courses")
    public List<Course> courses() {
        return courseRepository.findAll();
    }

    @GetMapping("/admin/courses")
    public ResponseEntity<?> adminCourses(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestHeader(value = "X-Admin-Key", required = false) String adminKey) {
        if (!isAdmin(authorization, adminKey)) return unauthorized();
        return ResponseEntity.ok(courseRepository.findAll());
    }

    @PostMapping("/courses")
    public ResponseEntity<?> create(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestHeader(value = "X-Admin-Key", required = false) String adminKey,
            @RequestBody Course submitted) {
        if (!isAdmin(authorization, adminKey)) return unauthorized();
        String error = validate(submitted);
        if (error != null) return ResponseEntity.badRequest().body(new ApiController.ApiError(error));
        Course course = normalize(submitted, null);
        course.setId(null);
        course.setCreatedAt(Instant.now());
        return ResponseEntity.status(HttpStatus.CREATED).body(courseRepository.save(course));
    }

    @PutMapping("/courses/{courseId}")
    public ResponseEntity<?> update(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestHeader(value = "X-Admin-Key", required = false) String adminKey,
            @PathVariable String courseId,
            @RequestBody Course submitted) {
        if (!isAdmin(authorization, adminKey)) return unauthorized();
        String error = validate(submitted);
        if (error != null) return ResponseEntity.badRequest().body(new ApiController.ApiError(error));
        return courseRepository.findById(courseId)
                .map(existing -> {
                    Course course = normalize(submitted, existing);
                    course.setId(courseId);
                    course.setCreatedAt(existing.getCreatedAt());
                    Course saved = courseRepository.save(course);
                    removeUnreferencedFiles(existing, saved);
                    return ResponseEntity.ok(saved);
                })
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @DeleteMapping("/courses/{courseId}")
    public ResponseEntity<?> delete(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestHeader(value = "X-Admin-Key", required = false) String adminKey,
            @PathVariable String courseId) {
        if (!isAdmin(authorization, adminKey)) return unauthorized();
        return courseRepository.findById(courseId)
                .map(course -> {
                    courseRepository.delete(course);
                    deleteFiles(course);
                    return ResponseEntity.noContent().build();
                })
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PutMapping(value = "/courses/{courseId}/chapters/{chapterId}/pdf",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> uploadPdf(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestHeader(value = "X-Admin-Key", required = false) String adminKey,
            @PathVariable String courseId,
            @PathVariable String chapterId,
            @RequestParam("file") MultipartFile file) throws IOException {
        if (!isAdmin(authorization, adminKey)) return unauthorized();
        if (file.isEmpty() || file.getSize() > MAX_PDF_SIZE) {
            return ResponseEntity.badRequest().body(new ApiController.ApiError("Le PDF doit peser entre 1 octet et 20 Mo."));
        }
        byte[] signature;
        try (var input = file.getInputStream()) {
            signature = input.readNBytes(5);
        }
        if (signature.length < 5 || !new String(signature, StandardCharsets.US_ASCII).equals("%PDF-")) {
            return ResponseEntity.badRequest().body(new ApiController.ApiError("Le fichier envoyé n’est pas un PDF valide."));
        }
        Course course = findCourse(courseId);
        Course.Chapter chapter = findChapter(course, chapterId);
        Course.PdfMaterial previous = chapter.getPdf();
        ObjectId storedId = gridFsTemplate.store(file.getInputStream(), safeFilename(file.getOriginalFilename()),
                MediaType.APPLICATION_PDF_VALUE);
        Course.PdfMaterial metadata = new Course.PdfMaterial();
        metadata.setStorageId(storedId.toHexString());
        metadata.setFilename(safeFilename(file.getOriginalFilename()));
        metadata.setContentType(MediaType.APPLICATION_PDF_VALUE);
        metadata.setSize(file.getSize());
        metadata.setUploadedAt(Instant.now());
        chapter.setPdf(metadata);
        try {
            courseRepository.save(course);
        } catch (RuntimeException saveError) {
            gridFsTemplate.delete(Query.query(Criteria.where("_id").is(storedId)));
            throw saveError;
        }
        deleteFile(previous);
        return ResponseEntity.ok(course);
    }

    @DeleteMapping("/courses/{courseId}/chapters/{chapterId}/pdf")
    public ResponseEntity<?> deletePdf(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestHeader(value = "X-Admin-Key", required = false) String adminKey,
            @PathVariable String courseId,
            @PathVariable String chapterId) {
        if (!isAdmin(authorization, adminKey)) return unauthorized();
        Course course = findCourse(courseId);
        Course.Chapter chapter = findChapter(course, chapterId);
        Course.PdfMaterial previous = chapter.getPdf();
        chapter.setPdf(null);
        Course saved = courseRepository.save(course);
        deleteFile(previous);
        return ResponseEntity.ok(saved);
    }

    @GetMapping("/courses/{courseId}/chapters/{chapterId}/pdf")
    public ResponseEntity<Resource> readPdf(@PathVariable String courseId,
                                            @PathVariable String chapterId,
                                            @RequestParam(defaultValue = "false") boolean download) throws IOException {
        Course course = findCourse(courseId);
        Course.PdfMaterial pdf = findChapter(course, chapterId).getPdf();
        if (pdf == null || pdf.getStorageId() == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Aucun support PDF n’est disponible pour ce chapitre.");
        }
        GridFSFile file = gridFsTemplate.findOne(fileQuery(pdf.getStorageId()));
        if (file == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Fichier PDF introuvable.");
        GridFsResource resource = gridFsTemplate.getResource(file);
        ContentDisposition disposition = (download ? ContentDisposition.attachment() : ContentDisposition.inline())
                .filename(pdf.getFilename(), StandardCharsets.UTF_8).build();
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .contentLength(pdf.getSize())
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .body(resource);
    }

    private boolean isAdmin(String authorization, String adminKey) {
        return apiController.isAdminRequest(authorization, adminKey);
    }

    private ResponseEntity<ApiController.ApiError> unauthorized() {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(new ApiController.ApiError("Authentification administrateur requise ou expirée."));
    }

    private String validate(Course course) {
        if (course == null || isBlank(course.getTitle()) || isBlank(course.getCategory())) {
            return "Le titre et la catégorie du cours sont obligatoires.";
        }
        if (course.getChapters() == null || course.getChapters().isEmpty()) {
            return "Un cours doit contenir au moins un chapitre.";
        }
        Set<String> ids = new HashSet<>();
        for (Course.Chapter chapter : course.getChapters()) {
            if (chapter == null || isBlank(chapter.getTitle())) return "Chaque chapitre doit avoir un titre.";
            if (!isBlank(chapter.getId()) && !ids.add(chapter.getId())) {
                return "Les identifiants des chapitres doivent être uniques.";
            }
        }
        return null;
    }

    private Course normalize(Course submitted, Course existing) {
        Map<String, Course.Chapter> oldChapters = new HashMap<>();
        if (existing != null && existing.getChapters() != null) {
            existing.getChapters().forEach(chapter -> oldChapters.put(chapter.getId(), chapter));
        }
        List<Course.Chapter> chapters = new ArrayList<>();
        for (Course.Chapter source : submitted.getChapters()) {
            Course.Chapter chapter = new Course.Chapter();
            chapter.setId(isBlank(source.getId()) ? UUID.randomUUID().toString() : source.getId());
            chapter.setTitle(source.getTitle().trim());
            chapter.setDescription(source.getDescription());
            Course.Chapter previous = oldChapters.get(chapter.getId());
            chapter.setPdf(previous == null ? null : previous.getPdf());
            chapters.add(chapter);
        }
        Course course = new Course();
        course.setTitle(submitted.getTitle().trim());
        course.setCategory(submitted.getCategory().trim());
        course.setDescription(submitted.getDescription());
        course.setChapters(chapters);
        return course;
    }

    private void removeUnreferencedFiles(Course existing, Course updated) {
        Set<String> retainedIds = new HashSet<>();
        if (updated.getChapters() != null) {
            updated.getChapters().stream().map(Course.Chapter::getPdf).filter(pdf -> pdf != null)
                    .map(Course.PdfMaterial::getStorageId).filter(id -> id != null).forEach(retainedIds::add);
        }
        if (existing.getChapters() != null) {
            existing.getChapters().stream().map(Course.Chapter::getPdf).filter(pdf -> pdf != null)
                    .filter(pdf -> pdf.getStorageId() != null && !retainedIds.contains(pdf.getStorageId()))
                    .forEach(this::deleteFile);
        }
    }

    private void deleteFiles(Course course) {
        if (course.getChapters() != null) {
            course.getChapters().stream().map(Course.Chapter::getPdf).filter(pdf -> pdf != null)
                    .forEach(this::deleteFile);
        }
    }

    private void deleteFile(Course.PdfMaterial pdf) {
        if (pdf != null && pdf.getStorageId() != null) {
            gridFsTemplate.delete(fileQuery(pdf.getStorageId()));
        }
    }

    private Query fileQuery(String storageId) {
        if (!ObjectId.isValid(storageId)) {
            throw new IllegalStateException("Identifiant GridFS invalide dans les métadonnées du cours.");
        }
        return Query.query(Criteria.where("_id").is(new ObjectId(storageId)));
    }

    private Course findCourse(String id) {
        return courseRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Cours introuvable."));
    }

    private Course.Chapter findChapter(Course course, String chapterId) {
        return course.getChapters().stream().filter(chapter -> chapterId.equals(chapter.getId())).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Chapitre introuvable."));
    }

    private String safeFilename(String filename) {
        String normalized = filename == null ? "support.pdf" : filename.replace('\\', '/');
        String basename = normalized.substring(normalized.lastIndexOf('/') + 1).replaceAll("[\\r\\n\"]", "_");
        return basename.toLowerCase().endsWith(".pdf") ? basename : basename + ".pdf";
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
