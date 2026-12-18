package edu.hitsz.application;

/** Three independent criteria, with one guaranteed star for a successful clear. */
public final class CampaignRating {
    public static long parTimeMs(int stage) {
        if (stage < 1 || stage > 5) throw new IllegalArgumentException("Invalid stage");
        return 60000L + stage * 15000L;
    }
    public static boolean timeMet(BattleStats stats) { return stats.elapsedMs <= parTimeMs(stats.campaignStage); }
    public static boolean healthMet(int hp, int maxHp) { return maxHp > 0 && hp * 100L >= maxHp * 50L; }
    public static boolean accuracyMet(BattleStats stats) { return stats.shots > 0 && stats.hits * 100L >= stats.shots * 40L; }
    public static int evaluate(BattleStats stats, int hp, int maxHp) {
        if (!stats.campaignCleared || hp <= 0) return 0;
        int met = (timeMet(stats) ? 1 : 0) + (healthMet(hp, maxHp) ? 1 : 0) + (accuracyMet(stats) ? 1 : 0);
        return Math.max(1, met);
    }
    public static String stars(int count) { StringBuilder text = new StringBuilder(); for (int i = 0; i < 3; i++) text.append(i < count ? "★" : "☆"); return text.toString(); }
    private CampaignRating() { }
}
