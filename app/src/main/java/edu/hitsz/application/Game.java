package edu.hitsz.application;

import edu.hitsz.aircraft.*;
import edu.hitsz.basic.AbstractFlyingObject;
import edu.hitsz.bullet.BaseBullet;
import edu.hitsz.prop.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Fixed-step model adapted from the desktop Game / GameTemplate; no UI or wall-clock dependencies. */
public final class Game {
    public static final int STEP_MS = 40;
    public final Difficulty difficulty;
    public final GameMode mode;
    public final Loadout loadout;
    public final BattleStats stats = new BattleStats();
    public final HeroAircraft hero;
    public final List<AbstractAircraft> enemies = new ArrayList<>();
    public final List<BaseBullet> heroBullets = new ArrayList<>(), enemyBullets = new ArrayList<>();
    public final List<AbstractProp> props = new ArrayList<>();
    public final List<BattleEffect> effects = new ArrayList<>();
    public final int campaignStage;
    private final Random random;
    private int frame, score, nextBossScore = 200, bossHp = 500;
    private long frozenRemaining;
    private boolean over;
    private String endReason = "";
    private float targetX = 256, targetY = 670;
    private int campaignWave, waveRemaining, waveSpawnCounter;
    private boolean campaignBossSpawned;

    public Game(Difficulty difficulty) { this(difficulty, new Random()); }
    public Game(Difficulty difficulty, Random random) { this(difficulty, GameMode.STANDARD, Loadout.competition(), random); }
    public Game(Difficulty difficulty, GameMode mode, Loadout loadout, Random random) {
        this(difficulty, mode, loadout, random, 1);
    }
    public Game(Difficulty difficulty, GameMode mode, Loadout loadout, Random random, int stage) {
        if (stage < 1 || stage > 5) throw new IllegalArgumentException("Campaign stage must be 1 to 5");
        this.difficulty = difficulty;
        this.mode = mode;
        this.loadout = loadout;
        this.random = random;
        campaignStage = stage;
        stats.campaignStage = mode == GameMode.CAMPAIGN ? stage : 0;
        hero = new HeroAircraft(256, 670, 0, 0, loadout.hp);
        hero.configure(loadout);
    }

    public synchronized void tick() {
        if (over) return;
        frame++;
        stats.elapsedMs += STEP_MS;
        hero.tick(STEP_MS);
        hero.moveToward(targetX, targetY);
        updateEffects();

        int level = difficulty == Difficulty.EASY ? 0 : score / 1000;
        spawnOpponents(level);
        fireWeapons(level);
        for (AbstractAircraft enemy : enemies) enemy.forward();
        for (BaseBullet bullet : heroBullets) bullet.forward();
        for (BaseBullet bullet : enemyBullets) bullet.forward();
        for (AbstractProp prop : props) prop.forward();
        collide();
        updateBossPhase();

        enemies.removeIf(AbstractFlyingObject::notValid);
        heroBullets.removeIf(AbstractFlyingObject::notValid);
        enemyBullets.removeIf(AbstractFlyingObject::notValid);
        props.removeIf(AbstractFlyingObject::notValid);
        checkEnd();
    }

    private void updateEffects() {
        for (BattleEffect effect : effects) effect.age += STEP_MS;
        effects.removeIf(effect -> effect.age >= effect.lifetime);
        if (hero.skillActive() && loadout.ship == Loadout.Ship.SPEED && frame % 2 == 0) {
            effect(BattleEffect.Kind.TRAIL, hero.getLocationX(), hero.getLocationY(), 1, 320, "");
        }
        if (frozenRemaining == 0) return;
        frozenRemaining = Math.max(0, frozenRemaining - STEP_MS);
        if (frozenRemaining == 0) {
            for (AbstractAircraft enemy : enemies) enemy.setFrozen(false);
        }
    }

    private void spawnOpponents(int level) {
        if (mode == GameMode.CAMPAIGN) {
            campaignAction();
            return;
        }
        if (mode == GameMode.BOSS_RUSH) {
            if (!hasBoss()) spawnBoss(500 + stats.bossKills * 200 + bossHealthAdjustment());
            return;
        }

        int baseCycle = switch (difficulty) {
            case EASY -> 25;
            case NORMAL -> 20;
            case HARD -> 15;
        };
        int spawnCycle = Math.max(10, baseCycle - level * 2);
        int enemyLimit = difficulty == Difficulty.EASY ? 5 : Math.min(10, 6 + level);
        if (frame % spawnCycle == 0 && enemies.size() < enemyLimit) spawnEnemy();
        if (difficulty != Difficulty.EASY && score >= nextBossScore && !hasBoss()) {
            spawnBoss(bossHp);
            if (difficulty == Difficulty.HARD) bossHp += 100;
        }
    }

    private int bossHealthAdjustment() {
        return switch (difficulty) {
            case EASY -> -100;
            case NORMAL -> 0;
            case HARD -> 200;
        };
    }

    private void fireWeapons(int level) {
        int heroCycle = Math.max(5, 8 - level);
        if (hero.burstActive()) heroCycle = Math.max(2, heroCycle / 2);
        if (frame % heroCycle == 0) {
            List<BaseBullet> bullets = hero.shoot();
            stats.shots += bullets.size();
            heroBullets.addAll(bullets);
        }
        int enemyCycle = Math.max(10, 18 - level * 2);
        int bossCycle = difficulty == Difficulty.HARD ? 35 : 50;
        for (AbstractAircraft enemy : enemies) {
            int cycle = enemy instanceof BossEnemy boss ? boss.shootCycle(bossCycle) : enemyCycle;
            if (frame % cycle == 0) enemyBullets.addAll(enemy.shoot());
        }
    }

    private void updateBossPhase() {
        for (AbstractAircraft enemy : enemies) {
            if (enemy instanceof BossEnemy boss && !boss.notValid() && boss.consumePhaseChange()) {
                enemyBullets.clear();
                effect(BattleEffect.Kind.WARNING, 256, 210, 1, 1600, "Boss · " + boss.phaseLabel());
            }
        }
    }

    private void checkEnd() {
        if (hero.getHp() <= 0) finish("战机被击毁");
        else if (mode == GameMode.TIMED && stats.elapsedMs >= 120000) finish("两分钟挑战完成");
        else if (mode == GameMode.BOSS_RUSH && stats.bossKills >= 3) finish("三名 Boss 全部击败");
        else if (mode == GameMode.CAMPAIGN && stats.bossKills > 0) {
            stats.campaignCleared = true;
            stats.campaignStars = CampaignRating.evaluate(stats, hero.getHp(), hero.getMaxHp());
            finish("第" + campaignStage + "关通关");
        }
    }

    private void spawnBoss(int hp) {
        addEnemy(new BossEnemy(256, 110, 5, 0, hp));
        enemyBullets.clear();
        effect(BattleEffect.Kind.WARNING, 256, 210, 1, 2000, "BOSS 接近");
    }
    private void campaignAction() {
        if (campaignBossSpawned) return;
        if (waveRemaining == 0 && enemies.isEmpty()) {
            if (campaignWave == 3) {
                campaignBossSpawned = true;
                spawnBoss(400 + campaignStage * 200 + bossHealthAdjustment());
                return;
            }
            campaignWave++; waveRemaining = 4 + campaignStage * 2 + campaignWave * 2; waveSpawnCounter = 0;
            enemyBullets.clear(); effect(BattleEffect.Kind.WARNING, 256, 210, 1, 1400, "第" + campaignStage + "关 · 第" + campaignWave + "波");
        }
        if (waveRemaining > 0 && ++waveSpawnCounter >= Math.max(8, 22 - campaignStage * 2)) {
            waveSpawnCounter = 0; waveRemaining--;
            int variant = random.nextInt(Math.min(4, campaignWave + (campaignStage - 1) / 2));
            EnemyFactory factory = variant == 0 ? new MobEnemyFactory() : variant == 1 ? new EliteEnemyFactory() : variant == 2 ? new ElitePlusEnemyFactory() : new EliteProEnemyFactory();
            addEnemy(factory.createEnemy(55 + random.nextInt(402), 20));
        }
    }
    public int campaignWave() { return campaignWave; }
    public boolean campaignBossActive() { return campaignBossSpawned; }
    private void effect(BattleEffect.Kind kind, float x, float y, float size, int life, String label) {
        if (effects.size() == 64) effects.remove(0); effects.add(new BattleEffect(kind, x, y, size, life, label));
    }
    public synchronized boolean activateSkill() {
        if (over || !hero.activateSkill()) return false;
        stats.skillUses++; effect(BattleEffect.Kind.SKILL, hero.getLocationX(), hero.getLocationY(), 60, 600, hero.skillName()); return true;
    }
    private void spawnEnemy() {
        int roll = random.nextInt(100);
        EnemyFactory factory = roll < 45 ? new MobEnemyFactory() : roll < 75 ? new EliteEnemyFactory() : roll < 92 ? new ElitePlusEnemyFactory() : new EliteProEnemyFactory();
        addEnemy(factory.createEnemy(55 + random.nextInt(402), 20));
    }

    private void addEnemy(AbstractAircraft enemy) {
        enemy.setFrozen(frozenRemaining > 0);
        enemies.add(enemy);
    }
    private void collide() {
        for (BaseBullet b : enemyBullets) if (!b.notValid() && hero.crash(b)) { hero.decreaseHp(b.getPower()); b.vanish(); SoundPlayer.playOnce("bullet_hit.wav"); effect(BattleEffect.Kind.HIT, b.getLocationX(), b.getLocationY(), 14, 200, ""); }
        for (BaseBullet b : heroBullets) {
            if (b.notValid()) continue;
            for (AbstractAircraft e : enemies) if (!e.notValid() && e.crash(b)) {
                e.decreaseHp(b.getPower()); b.vanish(); SoundPlayer.playOnce("bullet_hit.wav");
                stats.hits++;
                effect(BattleEffect.Kind.HIT, b.getLocationX(), b.getLocationY(), 12, 200, "");
                if (e.notValid()) awardKill(e);
                break;
            }
        }
        for (AbstractAircraft e : enemies) if (!e.notValid() && !hero.isProtected() && e.crash(hero)) { e.vanish(); hero.decreaseHp(hero.getHp()); }
        if (hero.getHp() <= 0 || mode == GameMode.NO_PROPS) return;
        // Bomb kills can drop new supplies. Pickups only consider the props from this frame.
        int existingProps = props.size();
        for (int i = 0; i < existingProps; i++) {
            AbstractProp prop = props.get(i);
            if (!prop.notValid() && prop.crash(hero)) {
                prop.effect(hero);
                prop.vanish();
                stats.props++;
            }
        }
    }
    private void awardKill(AbstractAircraft e) {
        effect(BattleEffect.Kind.EXPLOSION, e.getLocationX(), e.getLocationY(), e instanceof BossEnemy ? 100 : 38, e instanceof BossEnemy ? 1000 : 600, "");
        stats.kills++;
        if (e instanceof BossEnemy) stats.bossKills++;
        score += e instanceof BossEnemy ? 500 : e instanceof EliteProEnemy ? 50 : e instanceof ElitePlusEnemy ? 30 : e instanceof EliteEnemy ? 20 : 10;
        if (e instanceof BossEnemy) nextBossScore = score + 200;
        if (mode == GameMode.NO_PROPS) return;
        int count = e instanceof BossEnemy ? 3 : (e instanceof ElitePlusEnemy || e instanceof EliteProEnemy) ? 1 : 0;
        String[] types = {"BLOOD", "FIRE", "FIRE_PLUS", "BOMB", "FROZEN"};
        for (int i = 0; i < count; i++) props.add(PropFactory.createProp(types[random.nextInt(e instanceof ElitePlusEnemy ? 4 : 5)],
                Math.max(20, Math.min(492, e.getLocationX() + (i - count / 2) * 38)), e.getLocationY(), 0, 5, this));
    }
    public void addScoreByBomb() {
        for (AbstractAircraft e : enemies) if (!e.notValid() && (!(e instanceof BossEnemy) || e.getHp() <= 100)) awardKill(e);
    }
    public void freezeEnemies(long duration) {
        if (duration <= 0) return;
        frozenRemaining = Math.max(frozenRemaining, duration); enemyBullets.clear();
        for (AbstractAircraft e : enemies) e.setFrozen(true);
    }
    public synchronized void moveHero(float x, float y) {
        targetX = Math.max(50, Math.min(462, x)); targetY = Math.max(45, Math.min(726, y));
    }
    private void finish(String reason) { over = true; endReason = reason; SoundPlayer.playOnce("game_over.wav"); }
    public synchronized void finishCompetition(int authoritativeScore) {
        if (authoritativeScore < 0) throw new IllegalArgumentException("Invalid score");
        score = authoritativeScore; if (!over) finish("限时竞分结束");
    }
    public String endReason() { return endReason; }
    public long remainingMs() { return Math.max(0, 120000 - stats.elapsedMs); }
    public boolean hasBoss() { for (AbstractAircraft e : enemies) if (e instanceof BossEnemy && !e.notValid()) return true; return false; }
    public synchronized int getScore() { return score; }
    public synchronized boolean isOver() { return over; }
    public synchronized int getFrame() { return frame; }
    public List<AbstractAircraft> getEnemyAircraft() { return enemies; }
    public List<BaseBullet> getEnemyBullets() { return enemyBullets; }
}
