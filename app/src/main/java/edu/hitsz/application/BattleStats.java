package edu.hitsz.application;

public final class BattleStats {
    public int kills, bossKills, shots, hits, props;
    public long elapsedMs;
    public int skillUses, campaignStage;
    public boolean campaignCleared;
    public int campaignStars;
    public double accuracy() { return shots == 0 ? 0 : Math.min(100, hits * 100.0 / shots); }
}
