package edu.hitsz.application;

/** Immutable ship configuration. Speed is logical pixels per 40 ms simulation step. */
public final class Loadout {
    public enum Ship {
        SPEED("疾风 · 速度型", 80, 24, 28), FIREPOWER("烈焰 · 火力型", 100, 36, 18), DEFENSE("磐石 · 防御型", 160, 24, 14);
        public final String label;
        final int hp, power;
        final double speed;
        Ship(String label, int hp, int power, double speed) { this.label = label; this.hp = hp; this.power = power; this.speed = speed; }
    }
    public final Ship ship;
    public final int level, hp, power;
    public final double speed;
    public Loadout(Ship ship, int level) {
        if (ship == null || level < 0 || level > 5) throw new IllegalArgumentException("Invalid ship or level");
        this.ship = ship; this.level = level; hp = ship.hp + level * 12; power = ship.power + level * 3; speed = ship.speed + level * 1.2;
    }
    public static Loadout competition() { return new Loadout(Ship.FIREPOWER, 0); }
}
