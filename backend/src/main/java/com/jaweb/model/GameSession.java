package com.jaweb.model;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Document(collection = "game_sessions")
public class GameSession {

    @Id
    private String id;

    private String pinCode;
    private String quizId;
    private String quizTitle;
    private SessionStatus status;
    private List<PlayerScore> players = new ArrayList<>();
    private int questionIndex = -1;
    private Instant questionStartedAt;
    private Instant questionEndsAt;
    private Instant createdAt;

    public GameSession() {
    }

    public GameSession(String pinCode, String quizTitle, SessionStatus status, List<PlayerScore> players, Instant createdAt) {
        this.pinCode = pinCode;
        this.quizTitle = quizTitle;
        this.status = status;
        this.players = players;
        this.createdAt = createdAt;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getPinCode() {
        return pinCode;
    }

    public void setPinCode(String pinCode) {
        this.pinCode = pinCode;
    }

    public String getQuizTitle() {
        return quizTitle;
    }

    public void setQuizTitle(String quizTitle) {
        this.quizTitle = quizTitle;
    }

    public String getQuizId() {
        return quizId;
    }

    public void setQuizId(String quizId) {
        this.quizId = quizId;
    }

    public SessionStatus getStatus() {
        return status;
    }

    public void setStatus(SessionStatus status) {
        this.status = status;
    }

    public List<PlayerScore> getPlayers() {
        return players;
    }

    public void setPlayers(List<PlayerScore> players) {
        this.players = players;
    }

    public int getQuestionIndex() {
        return questionIndex;
    }

    public void setQuestionIndex(int questionIndex) {
        this.questionIndex = questionIndex;
    }

    public Instant getQuestionStartedAt() {
        return questionStartedAt;
    }

    public void setQuestionStartedAt(Instant questionStartedAt) {
        this.questionStartedAt = questionStartedAt;
    }

    public Instant getQuestionEndsAt() {
        return questionEndsAt;
    }

    public void setQuestionEndsAt(Instant questionEndsAt) {
        this.questionEndsAt = questionEndsAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
