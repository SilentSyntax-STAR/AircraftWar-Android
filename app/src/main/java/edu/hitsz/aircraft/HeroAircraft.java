package edu.hitsz.aircraft;
import edu.hitsz.strategy.DirectShootStrategy;
import edu.hitsz.strategy.ShootStrategy;
/** Timed effects advance with game ticks and stop while paused. */
public class HeroAircraft extends AbstractAircraft {
    private long strategyRemaining;
    private double moveSpeed = 18;
    private edu.hitsz.application.Loadout.Ship ship = edu.hitsz.application.Loadout.Ship.FIREPOWER;
    private long skillRemaining, cooldownRemaining, hitFlash;
    public HeroAircraft(int x, int y, int sx, int sy, int hp) {
        super(x,y,sx,sy,hp); shootStrategy=new DirectShootStrategy(); direction=-1; power=30;
    }
    @Override public void forward() { }
    public void setHp(int hp) { this.hp=Math.max(0,Math.min(maxHp,hp)); }
    public void configure(edu.hitsz.application.Loadout loadout) { maxHp = loadout.hp; hp = maxHp; power = loadout.power; moveSpeed = loadout.speed; ship = loadout.ship; skillRemaining = 0; cooldownRemaining = 0; }
    public int getMaxHp() { return maxHp; }
    public void moveToward(float x, float y) {
        double dx = x - locationX, dy = y - locationY, distance = Math.hypot(dx, dy);
        double speed = skillActive() && ship == edu.hitsz.application.Loadout.Ship.SPEED ? moveSpeed * 2.5 : moveSpeed;
        if (distance <= speed) setLocation(x, y);
        else setLocation(locationX + dx * speed / distance, locationY + dy * speed / distance);
    }
    public String skillName() { return switch (ship) { case SPEED -> "疾风冲刺"; case FIREPOWER -> "爆发射击"; case DEFENSE -> "能量护盾"; }; }
    public boolean activateSkill() {
        if (hp <= 0 || cooldownRemaining > 0) return false;
        skillRemaining = ship == edu.hitsz.application.Loadout.Ship.SPEED ? 1200 : 4000;
        cooldownRemaining = ship == edu.hitsz.application.Loadout.Ship.SPEED ? 8000 : ship == edu.hitsz.application.Loadout.Ship.FIREPOWER ? 16000 : 14000;
        return true;
    }
    public boolean skillActive() { return skillRemaining > 0; }
    public boolean burstActive() { return skillActive() && ship == edu.hitsz.application.Loadout.Ship.FIREPOWER; }
    public boolean isProtected() { return skillActive() && ship != edu.hitsz.application.Loadout.Ship.FIREPOWER; }
    public long skillRemaining() { return skillRemaining; }
    public long cooldownRemaining() { return cooldownRemaining; }
    public long hitFlashRemaining() { return hitFlash; }
    @Override public int getPower() { return burstActive() ? power * 3 / 2 : power; }
    @Override public void decreaseHp(int amount) {
        if (isProtected() && amount > 0) return;
        int before = hp; super.decreaseHp(amount); if (hp < before) hitFlash = 280;
    }
    public void activateShootStrategy(ShootStrategy strategy,long durationMillis) {
        setShootStrategy(strategy); strategyRemaining=durationMillis;
    }
    public void tick(long millis) {
        skillRemaining = Math.max(0, skillRemaining - millis); cooldownRemaining = Math.max(0, cooldownRemaining - millis); hitFlash = Math.max(0, hitFlash - millis);
        if(strategyRemaining>0) {
            strategyRemaining-=millis;
            if(strategyRemaining<=0) setShootStrategy(new DirectShootStrategy());
        }
    }
}
