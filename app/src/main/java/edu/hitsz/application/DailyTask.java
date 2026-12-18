package edu.hitsz.application;

public enum DailyTask {
    KILLS("击落30架敌机", 30, 200), GAMES("完成3局游戏", 3, 150), CHALLENGES("完成2局挑战玩法", 2, 200);
    public final String label;
    public final int target, reward;
    DailyTask(String label, int target, int reward) { this.label = label; this.target = target; this.reward = reward; }
}
