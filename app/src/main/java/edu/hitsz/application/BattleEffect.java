package edu.hitsz.application;

/** Short lived model events rendered by Canvas; cosmetic events never consume gameplay randomness. */
public final class BattleEffect {
    public enum Kind { EXPLOSION, HIT, TRAIL, WARNING, SKILL }
    public final Kind kind;
    public final float x, y, size;
    public final int lifetime;
    public final String label;
    public int age;
    public BattleEffect(Kind kind, float x, float y, float size, int lifetime, String label) {
        this.kind = kind; this.x = x; this.y = y; this.size = size; this.lifetime = lifetime; this.label = label;
    }
    public float progress() { return Math.min(1, (float) age / lifetime); }
}
