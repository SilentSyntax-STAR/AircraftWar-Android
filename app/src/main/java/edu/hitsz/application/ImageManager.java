package edu.hitsz.application;

import java.util.HashMap;
import java.util.Map;

/** Sprite metadata only. Android bitmaps belong to the renderer, not the game model. */
public final class ImageManager {
    public static final class Sprite {
        public final String resource;
        private final int width, height;
        Sprite(String resource, int width, int height) { this.resource = resource; this.width = width; this.height = height; }
        public int getWidth() { return width; }
        public int getHeight() { return height; }
    }
    private static final Map<String, Sprite> SPRITES = new HashMap<>();
    public static final Sprite HERO_IMAGE = add("aircraft.HeroAircraft", "hero", 100, 83);
    static {
        add("aircraft.MobEnemy", "mob", 75, 50);
        add("aircraft.EliteEnemy", "elite", 105, 68);
        add("aircraft.ElitePlusEnemy", "eliteplus", 105, 68);
        add("aircraft.EliteProEnemy", "elitepro", 100, 83);
        add("aircraft.BossEnemy", "boss", 300, 200);
        add("bullet.HeroBullet", "bullet_hero", 10, 25);
        add("bullet.EnemyBullet", "bullet_enemy", 10, 18);
        add("prop.BloodProp", "prop_blood", 33, 30);
        add("prop.FireProp", "prop_bullet", 35, 33);
        add("prop.FirePlusProp", "prop_bulletplus", 34, 34);
        add("prop.BombProp", "prop_bomb", 34, 34);
        add("prop.FrozenProp", "prop_freeze", 35, 35);
    }
    private static Sprite add(String type, String name, int w, int h) {
        Sprite sprite = new Sprite(name, w, h); SPRITES.put("edu.hitsz." + type, sprite); return sprite;
    }
    public static Sprite get(Object object) {
        Sprite sprite = SPRITES.get(object.getClass().getName());
        if (sprite == null) throw new IllegalArgumentException("Unknown sprite: " + object.getClass());
        return sprite;
    }
    private ImageManager() {}
}
