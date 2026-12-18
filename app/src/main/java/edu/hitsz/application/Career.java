package edu.hitsz.application;

import java.util.*;

/** Offline progress with a persistence-neutral snapshot; credited match ids prevent duplicate rewards. */
public final class Career {
    public static final String[] ACHIEVEMENTS = {"FIRST_BOSS", "SCORE_1000", "KILLS_100"};
    private final Properties state = new Properties();
    public Career() { }
    public Career(Properties data) {
        state.putAll(data);
        for (String key : state.stringPropertyNames()) if (key.equals("balance") || key.equals("kills") || key.equals("games") || key.startsWith("level.") || key.startsWith("best.") || key.startsWith("daily.") || key.startsWith("campaign.")) number(key);
    }
    public Properties snapshot() { Properties copy = new Properties(); copy.putAll(state); return copy; }
    public long balance() { return number("balance"); }
    public long totalKills() { return number("kills"); }
    public long completedGames() { return number("games"); }
    public int level(Loadout.Ship ship) { return (int) Math.min(5, number("level." + ship.name())); }
    public int upgradeCost(Loadout.Ship ship) { return level(ship) == 5 ? 0 : 200 * (level(ship) + 1); }
    public boolean unlocked(String id) { return state.containsKey("achievement." + id); }
    public String unlockedAt(String id) { return state.getProperty("achievement." + id, ""); }
    public long best(String mode, Difficulty difficulty) { return number("best." + GameMode.boardMode(mode) + "." + difficulty.name()); }
    public int unlockedStage() { return (int) Math.max(1, Math.min(5, number("campaign.unlocked"))); }
    public boolean stageCleared(int stage) { return number("campaign.clear." + stage) > 0; }
    public int stageStars(int stage, Difficulty difficulty) { return (int) Math.min(3, number("campaign.stars." + stage + "." + difficulty.name())); }
    public long dailyProgress(DailyTask task, String day) { return number("daily." + day + "." + task.name()); }
    public boolean dailyClaimed(DailyTask task, String day) { return number("daily." + day + ".claimed." + task.name()) > 0; }
    public void claimDaily(DailyTask task, String day) {
        java.time.LocalDate.parse(day);
        if (dailyClaimed(task, day)) throw new IllegalStateException("今日奖励已经领取");
        if (dailyProgress(task, day) < task.target) throw new IllegalStateException("任务尚未完成");
        put("balance", balance() + task.reward); put("daily." + day + ".claimed." + task.name(), 1);
    }
    public static String beijingDay(String timestamp) {
        try { return java.time.Instant.parse(timestamp).atOffset(java.time.ZoneOffset.ofHours(8)).toLocalDate().toString(); }
        catch (java.time.format.DateTimeParseException invalid) {
            try { return java.time.LocalDate.parse(timestamp).toString(); } catch (java.time.format.DateTimeParseException ignored) { return ""; }
        }
    }
    public void upgrade(Loadout.Ship ship) {
        int cost = upgradeCost(ship);
        if (cost == 0) throw new IllegalStateException("该战机已满级");
        if (balance() < cost) throw new IllegalStateException("积分不足，需要 " + cost + " 积分");
        put("balance", balance() - cost); put("level." + ship.name(), level(ship) + 1);
    }
    public List<String> complete(String matchId, String mode, Difficulty difficulty, int score, BattleStats stats, String time) {
        if (matchId == null || matchId.isEmpty() || score < 0 || stats.kills < 0 || stats.bossKills < 0) throw new IllegalArgumentException("Invalid result");
        if (state.containsKey("credited." + matchId)) return Collections.emptyList();
        state.setProperty("credited." + matchId, "1");
        put("balance", balance() + score); put("kills", totalKills() + stats.kills); put("games", completedGames() + 1);
        String key = "best." + GameMode.boardMode(mode) + "." + difficulty.name(); put(key, Math.max(number(key), score));
        if (GameMode.boardMode(mode).equals("CAMPAIGN_" + stats.campaignStage) && stats.campaignCleared && stats.campaignStage >= 1 && stats.campaignStage <= unlockedStage()) {
            put("campaign.clear." + stats.campaignStage, 1); put("campaign.unlocked", Math.max(unlockedStage(), Math.min(5, stats.campaignStage + 1)));
            String starsKey = "campaign.stars." + stats.campaignStage + "." + difficulty.name();
            put(starsKey, Math.max(number(starsKey), Math.max(1, Math.min(3, stats.campaignStars))));
        }
        String day = beijingDay(time);
        if (!day.isEmpty()) {
            String prefix = "daily." + day + ".";
            put(prefix + "KILLS", number(prefix + "KILLS") + stats.kills); put(prefix + "GAMES", number(prefix + "GAMES") + 1);
            String board = GameMode.boardMode(mode);
            if (!board.equals("STANDARD") && !board.equals("MULTIPLAYER") && !board.startsWith("MULTI_TIMED_")) put(prefix + "CHALLENGES", number(prefix + "CHALLENGES") + 1);
        }
        List<String> unlocked = new ArrayList<>();
        if (stats.bossKills > 0) unlock("FIRST_BOSS", time, unlocked);
        if (score >= 1000) unlock("SCORE_1000", time, unlocked);
        if (totalKills() >= 100) unlock("KILLS_100", time, unlocked);
        return unlocked;
    }
    private void unlock(String id, String time, List<String> result) { if (!unlocked(id)) { state.setProperty("achievement." + id, time); result.add(id); } }
    private long number(String key) { long value = Long.parseLong(state.getProperty(key, "0")); if (value < 0) throw new IllegalArgumentException("Negative progress value"); return value; }
    private void put(String key, long value) { state.setProperty(key, String.valueOf(value)); }
    public static String title(String id) {
        return switch (id) { case "FIRST_BOSS" -> "初战告捷 · 首次击败 Boss"; case "SCORE_1000" -> "千分王牌 · 单局达到1000分"; case "KILLS_100" -> "百机斩 · 累计击落100架敌机"; default -> id; };
    }
}
