package edu.hitsz.application;

public enum GameMode {
    STANDARD("经典生存", "击落敌机，挑战不断增强的 Boss"),
    TIMED("两分钟竞分", "存活至120秒结束，尽可能取得高分"),
    BOSS_RUSH("Boss 挑战", "连续击败3名 Boss 即为通关"),
    NO_PROPS("无道具生存", "不掉落、不使用任何道具"),
    CAMPAIGN("关卡闯关", "5个关卡，每关3波敌机与1名 Boss，通关解锁下一关");
    public final String label, description;
    GameMode(String label, String description) { this.label = label; this.description = description; }
    public static String boardMode(String stored) {
        if (stored != null && stored.matches("MULTI_TIMED_(60|120|180|300)")) return stored;
        if (stored != null && stored.matches("CAMPAIGN_[1-5]")) return stored;
        if ("CAMPAIGN".equals(stored)) return "CAMPAIGN_1";
        if ("ONLINE".equals(stored) || "MULTIPLAYER".equals(stored)) return "MULTIPLAYER";
        for (GameMode mode : values()) if (mode.name().equals(stored)) return stored;
        return STANDARD.name();
    }
    public static String boardLabel(String mode) {
        String canonical = boardMode(mode);
        if (canonical.startsWith("MULTI_TIMED_")) return "多人限时 " + Integer.parseInt(canonical.substring(12)) / 60 + "分钟";
        if (canonical.startsWith("CAMPAIGN_")) return "关卡 " + canonical.substring(9);
        return canonical.equals("MULTIPLAYER") ? "联网竞分" : valueOf(canonical).label;
    }
}
