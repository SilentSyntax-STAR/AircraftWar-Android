package edu.hitsz.aircraft;

import edu.hitsz.strategy.BossShootStrategy;

/** Health thresholds immediately change both movement and barrage; freeze still pauses both. */
public class BossEnemy extends AbstractAircraft {
    public static final int SCORE_THRESHOLD = 200;
    private int phase = 1, motionTick, horizontal = 1;
    private boolean phaseChanged;
    public BossEnemy(int x, int y, int sx, int sy) { this(x, y, sx, sy, 500); }
    public BossEnemy(int x, int y, int sx, int sy, int hp) {
        super(x, y, sx, sy, hp); direction = 1; power = 25; horizontal = sx < 0 ? -1 : 1; shootStrategy = new BossShootStrategy(1);
    }
    @Override public void decreaseHp(int amount) {
        super.decreaseHp(amount);
        int next = hp * 100L <= maxHp * 20L ? 3 : hp * 100L <= maxHp * 50L ? 2 : 1;
        if (next > phase && hp > 0) { phase = next; phaseChanged = true; shootStrategy = new BossShootStrategy(phase); }
    }
    @Override public void forward() {
        if (isFrozen() || notValid()) return;
        motionTick++; locationX += horizontal * (phase == 1 ? 4 : phase == 2 ? 7 : 10);
        if (locationX >= 362) { locationX = 362; horizontal = -1; }
        if (locationX <= 150) { locationX = 150; horizontal = 1; }
        if (phase > 1) locationY = 110 + (int) (Math.sin(motionTick / (phase == 2 ? 22.0 : 10.0)) * (phase == 2 ? 25 : 50));
    }
    public int getMaxHp() { return maxHp; }
    public int getPhase() { return phase; }
    public String phaseLabel() { return phase == 1 ? "巡航" : phase == 2 ? "狂暴" : "绝境"; }
    public int shootCycle(int base) { return phase == 1 ? base : phase == 2 ? base * 2 / 3 : base / 2; }
    public boolean consumePhaseChange() { boolean value = phaseChanged; phaseChanged = false; return value; }
}
