package com.jaweb.model;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Document(collection = "quizzes")
public class Quiz {

    @Id
    private String id;

    private String hostName;
    private String title;
    private String category;
    private String pinCode;
    private List<QuestionItem> questions = new ArrayList<>();
    private Instant createdAt;

    public Quiz() {
    }

    public Quiz(String hostName, String title, List<QuestionItem> questions, Instant createdAt) {
        this.hostName = hostName;
        this.title = title;
        this.questions = questions;
        this.createdAt = createdAt;
    }

    public Quiz(String hostName, String title, String category, List<QuestionItem> questions, Instant createdAt) {
        this(hostName, title, questions, createdAt);
        this.category = category;
    }

    public Quiz(String hostName, String title, String category, String pinCode,
                List<QuestionItem> questions, Instant createdAt) {
        this(hostName, title, category, questions, createdAt);
        this.pinCode = pinCode;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getHostName() {
        return hostName;
    }

    public void setHostName(String hostName) {
        this.hostName = hostName;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getCategory() {
        return category;
    }

    public void setCategory(String category) {
        this.category = category;
    }

    public String getPinCode() {
        return pinCode;
    }

    public void setPinCode(String pinCode) {
        this.pinCode = pinCode;
    }

    public List<QuestionItem> getQuestions() {
        return questions;
    }

    public void setQuestions(List<QuestionItem> questions) {
        this.questions = questions;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
