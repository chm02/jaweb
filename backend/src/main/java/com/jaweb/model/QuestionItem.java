package com.jaweb.model;

import java.util.ArrayList;
import java.util.List;

public class QuestionItem {

    private String prompt;
    private int timeLimitSec;
    private int basePoints;
    private List<String> options = new ArrayList<>();
    private int correctOptionIndex;
    private QuestionType type = QuestionType.SINGLE_CHOICE;
    private List<Integer> correctOrder = new ArrayList<>();

    public QuestionItem() {
    }

    public QuestionItem(String prompt, int timeLimitSec, int basePoints, List<String> options, int correctOptionIndex) {
        this.prompt = prompt;
        this.timeLimitSec = timeLimitSec;
        this.basePoints = basePoints;
        this.options = options;
        this.correctOptionIndex = correctOptionIndex;
    }

    public String getPrompt() {
        return prompt;
    }

    public void setPrompt(String prompt) {
        this.prompt = prompt;
    }

    public int getTimeLimitSec() {
        return timeLimitSec;
    }

    public void setTimeLimitSec(int timeLimitSec) {
        this.timeLimitSec = timeLimitSec;
    }

    public int getBasePoints() {
        return basePoints;
    }

    public void setBasePoints(int basePoints) {
        this.basePoints = basePoints;
    }

    public List<String> getOptions() {
        return options;
    }

    public void setOptions(List<String> options) {
        this.options = options;
    }

    public int getCorrectOptionIndex() {
        return correctOptionIndex;
    }

    public void setCorrectOptionIndex(int correctOptionIndex) {
        this.correctOptionIndex = correctOptionIndex;
    }

    public QuestionType getType() {
        return type == null ? QuestionType.SINGLE_CHOICE : type;
    }

    public void setType(QuestionType type) {
        this.type = type == null ? QuestionType.SINGLE_CHOICE : type;
    }

    public List<Integer> getCorrectOrder() {
        return correctOrder;
    }

    public void setCorrectOrder(List<Integer> correctOrder) {
        this.correctOrder = correctOrder;
    }
}
