package com.jaweb.model;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class PlayerScore {

    private String nickname;
    private int score;
    private Map<Integer, Integer> answers = new HashMap<>();
    private Map<Integer, List<Integer>> orderAnswers = new HashMap<>();
    private List<PlayerAnswerHistory> answerHistory = new java.util.ArrayList<>();
    private String playerToken;

    public PlayerScore() {
    }

    public PlayerScore(String nickname, int score) {
        this.nickname = nickname;
        this.score = score;
    }

    public String getNickname() {
        return nickname;
    }

    public void setNickname(String nickname) {
        this.nickname = nickname;
    }

    public int getScore() {
        return score;
    }

    public void setScore(int score) {
        this.score = score;
    }

    public Map<Integer, Integer> getAnswers() {
        return answers;
    }

    public void setAnswers(Map<Integer, Integer> answers) {
        this.answers = answers;
    }

    public Map<Integer, List<Integer>> getOrderAnswers() {
        return orderAnswers;
    }

    public void setOrderAnswers(Map<Integer, List<Integer>> orderAnswers) {
        this.orderAnswers = orderAnswers;
    }

    public List<PlayerAnswerHistory> getAnswerHistory() {
        return answerHistory;
    }

    public void setAnswerHistory(List<PlayerAnswerHistory> answerHistory) {
        this.answerHistory = answerHistory;
    }

    public String getPlayerToken() {
        return playerToken;
    }

    public void setPlayerToken(String playerToken) {
        this.playerToken = playerToken;
    }
}
