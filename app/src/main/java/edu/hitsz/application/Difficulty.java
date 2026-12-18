package edu.hitsz.application;

public enum Difficulty {
    EASY("简单"), NORMAL("普通"), HARD("困难");
    public final String label;
    Difficulty(String label) { this.label = label; }
}
