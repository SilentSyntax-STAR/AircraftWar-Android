package edu.hitsz.strategy;

import edu.hitsz.aircraft.AbstractAircraft;
import edu.hitsz.bullet.BaseBullet;
import edu.hitsz.bullet.EnemyBullet;
import java.util.*;

public final class BossShootStrategy implements ShootStrategy {
    private final int phase;
    private int volley;
    public BossShootStrategy(int phase) { this.phase = phase; }
    @Override public List<BaseBullet> shoot(AbstractAircraft aircraft) {
        List<BaseBullet> result = new ArrayList<>();
        int count = phase == 1 ? 7 : phase == 2 ? 11 : 16;
        for (int i = 0; i < count; i++) {
            double angle = phase == 3 ? Math.PI * 2 * i / count + volley * .18 : Math.toRadians((phase == 1 ? 80 : 120) * ((double) i / (count - 1) - .5));
            int speed = phase == 1 ? 7 : 9;
            int sx = (int) Math.round(Math.sin(angle) * speed), sy = (int) Math.round(Math.cos(angle) * speed);
            result.add(new EnemyBullet(aircraft.getLocationX(), aircraft.getLocationY() + 35, sx, sy, aircraft.getPower()));
        }
        volley++; return result;
    }
}
