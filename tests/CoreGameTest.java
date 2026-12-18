import edu.hitsz.application.*;
import edu.hitsz.aircraft.*;
import edu.hitsz.bullet.*;
import edu.hitsz.prop.*;
import edu.hitsz.strategy.*;
import java.util.Random;

/** Behavioral regression checks executable with the Android Studio JDK; no Android device needed. */
public class CoreGameTest {
    static int checks;
    static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); checks++; }
    public static void main(String[] args) throws Exception {
        java.util.List<String> sounds = new java.util.ArrayList<>();
        SoundPlayer.Sink sink = sounds::add;
        SoundPlayer.bind(sink);
        Game hit = new Game(Difficulty.EASY, new Random(1));
        hit.enemyBullets.add(new EnemyBullet(256, 670, 0, 0, 10));
        hit.tick();
        check(hit.hero.getHp() == hit.hero.getMaxHp() - 10 && sounds.equals(java.util.List.of("bullet_hit")),
                "Enemy bullet hit must damage hero and play exactly one hit sound");
        hit.tick();
        check(sounds.size() == 1, "Consumed enemy bullet must not replay hit sound");
        sounds.clear();
        hit.enemies.add(new MobEnemy(200, 200, 0, 0, 20));
        hit.heroBullets.add(new HeroBullet(200, 200, 0, 0, 30));
        hit.tick();
        check(sounds.equals(java.util.List.of("bullet_hit")), "Hero bullet hit must still play one hit sound");
        SoundPlayer.Sink replacement = sounds::add;
        SoundPlayer.bind(replacement);
        SoundPlayer.unbind(sink);
        SoundPlayer.playOnce("bullet_hit.wav");
        check(sounds.size() == 2, "Destroying old audio owner must not unbind current Activity");
        SoundPlayer.unbind(replacement);
        Game g = new Game(Difficulty.NORMAL, new Random(1));
        g.moveHero(-20, 900); for (int i = 0; i < 30; i++) g.tick();
        check(g.hero.getLocationX() == 50 && g.hero.getLocationY() == 726, "Touch boundary clamp");
        g.hero.activateShootStrategy(new ScatterShootStrategy(), 3000);
        g.hero.tick(2960); check(g.hero.getShootStrategy() instanceof ScatterShootStrategy, "Effect expires too early");
        g.hero.tick(40); check(g.hero.getShootStrategy() instanceof DirectShootStrategy, "Effect must expire after game time");
        g.hero.activateShootStrategy(new ScatterShootStrategy(), 3000); g.hero.tick(2000);
        g.hero.activateShootStrategy(new CircleShootStrategy(), 3000); g.hero.tick(1000);
        check(g.hero.getShootStrategy() instanceof CircleShootStrategy, "New pickup must refresh duration");

        // Two overlapping targets must not both be hit by the same bullet.
        g = new Game(Difficulty.EASY, new Random(2));
        g.enemies.add(new MobEnemy(200, 200, 0, 0, 20)); g.enemies.add(new MobEnemy(200, 200, 0, 0, 20));
        g.heroBullets.add(new HeroBullet(200, 200, 0, 0, 30)); g.tick();
        check(g.getScore() == 10 && g.enemies.size() == 1, "Single bullet hit more than one enemy");

        // A bomb that delivers the final Boss hit must award exactly one kill and drops.
        g = new Game(Difficulty.NORMAL, new Random(3));
        BossEnemy boss = new BossEnemy(256, 100, 0, 0, 100); g.enemies.add(boss);
        BombProp bomb = new BombProp(256, 670, 0, 0, g); bomb.effect(g.hero);
        check(boss.notValid() && g.getScore() == 500 && g.props.size() == 3, "Bomb Boss kill / score / drops");

        g = new Game(Difficulty.EASY, new Random(4));
        AbstractAircraft enemy = new MobEnemy(200, 100, 0, 4, 20); g.enemies.add(enemy); g.freezeEnemies(80);
        g.tick(); check(enemy.getLocationY() == 100, "Frozen enemy moved");
        g.tick(); check(enemy.getLocationY() > 100, "Enemy did not thaw");

        Game frozenBossGame = new Game(Difficulty.NORMAL, GameMode.BOSS_RUSH, Loadout.competition(), new Random(4));
        frozenBossGame.freezeEnemies(80);
        frozenBossGame.tick();
        AbstractAircraft frozenBoss = frozenBossGame.enemies.get(0);
        check(frozenBoss.isFrozen() && frozenBoss.getLocationX() == 256 && frozenBoss.shoot().isEmpty(),
                "A Boss spawned during a freeze must stay frozen");
        frozenBossGame.tick();
        check(!frozenBoss.isFrozen() && frozenBoss.getLocationX() > 256, "A newly spawned Boss must thaw on time");

        g = new Game(Difficulty.EASY, new Random(5)); g.hero.decreaseHp(100); g.tick(); int frame = g.getFrame();
        g.tick(); check(g.isOver() && g.getFrame() == frame, "Game must stop after death");
        BossEnemy phased = new BossEnemy(256, 110, 5, 0, 500);
        check(phased.getPhase() == 1 && phased.shoot().size() == 7, "Initial Boss pattern");
        phased.decreaseHp(250); check(phased.getPhase() == 2 && phased.shoot().size() == 11 && phased.shootCycle(50) < 50, "Half health rage threshold");
        phased.decreaseHp(150); check(phased.getPhase() == 3 && phased.shoot().size() == 16, "Critical Boss threshold");
        check(phased.shoot().stream().anyMatch(b -> b.getSpeedY() < 0), "Final phase must have a full ring");
        phased.setFrozen(true); int frozenX = phased.getLocationX(); phased.forward(); check(phased.getLocationX() == frozenX && phased.shoot().isEmpty(), "Frozen raging Boss must stop");

        Game speed = new Game(Difficulty.EASY, GameMode.STANDARD, new Loadout(Loadout.Ship.SPEED, 0), new Random(1));
        Game defense = new Game(Difficulty.EASY, GameMode.STANDARD, new Loadout(Loadout.Ship.DEFENSE, 0), new Random(1));
        speed.moveHero(450, 670); defense.moveHero(450, 670); speed.tick(); defense.tick();
        check(speed.hero.getLocationX() > defense.hero.getLocationX(), "Ship speed must affect actual movement");
        check(defense.hero.getMaxHp() > speed.hero.getMaxHp(), "Defensive ship health");
        check(new Loadout(Loadout.Ship.FIREPOWER, 5).power > new Loadout(Loadout.Ship.FIREPOWER, 0).power, "Upgrade must change combat power");

        Game timed = new Game(Difficulty.EASY, GameMode.TIMED, Loadout.competition(), new Random(6));
        for (int i = 0; i < 2999; i++) { timed.enemies.clear(); timed.enemyBullets.clear(); timed.tick(); }
        check(!timed.isOver() && timed.remainingMs() == 40, "Timed mode ended before 120 seconds");
        timed.enemies.clear(); timed.tick(); check(timed.isOver() && timed.stats.elapsedMs == 120000 && timed.hero.getHp() > 0, "Timed completion must not require death");
        Game rush = new Game(Difficulty.EASY, GameMode.BOSS_RUSH, Loadout.competition(), new Random(7));
        for (int i = 0; i < 3; i++) { rush.heroBullets.add(new HeroBullet(256, 110, 0, 0, 2000)); rush.tick(); }
        check(rush.isOver() && rush.stats.bossKills == 3 && rush.getScore() == 1500, "Boss challenge must end after three kills");
        Game noProps = new Game(Difficulty.EASY, GameMode.NO_PROPS, Loadout.competition(), new Random(8));
        noProps.enemies.add(new ElitePlusEnemy(256, 110, 0, 0, 20)); noProps.heroBullets.add(new HeroBullet(256, 110, 0, 0, 200)); noProps.tick();
        check(noProps.props.isEmpty(), "No-prop mode generated supplies");
        check(noProps.stats.kills == 1 && noProps.stats.hits == 1 && noProps.stats.props == 0, "Battle statistics must count actual combat events");
        Game accuracy = new Game(Difficulty.EASY, new Random(1));
        for (int i = 0; i < 7; i++) accuracy.tick();
        accuracy.enemies.add(new MobEnemy(256, 640, 0, 0, 20)); accuracy.tick();
        check(accuracy.stats.shots == 1 && accuracy.stats.hits == 1 && accuracy.stats.accuracy() == 100, "Accuracy must use real emitted and colliding projectiles");

        Career career = new Career(); BattleStats stats = new BattleStats(); stats.kills = 100; stats.bossKills = 1;
        check(career.complete("match-a", "TIMED", Difficulty.NORMAL, 1000, stats, "2026-11-11").size() == 3, "All three achievements should unlock");
        career.complete("match-a", "TIMED", Difficulty.NORMAL, 1000, stats, "2026-11-11");
        check(career.balance() == 1000 && career.totalKills() == 100 && career.completedGames() == 1, "Repeated saves duplicated rewards");
        career.upgrade(Loadout.Ship.SPEED); check(career.balance() == 800 && career.level(Loadout.Ship.SPEED) == 1 && career.upgradeCost(Loadout.Ship.SPEED) == 400, "Upgrade deduction / level / cost");
        Career restored = new Career(career.snapshot());
        check(restored.unlocked("FIRST_BOSS") && restored.balance() == 800 && restored.best("TIMED", Difficulty.NORMAL) == 1000, "Progress snapshot lost data");
        check(restored.best("NO_PROPS", Difficulty.NORMAL) == 0, "History mixed different modes");
        boolean rejected = false; try { new Career().upgrade(Loadout.Ship.DEFENSE); } catch (IllegalStateException e) { rejected = true; }
        check(rejected, "An upgrade must not spend unavailable points");
        Career rich = new Career(); rich.complete("rich", "STANDARD", Difficulty.EASY, 10000, new BattleStats(), "time");
        for (int i = 0; i < 5; i++) rich.upgrade(Loadout.Ship.DEFENSE);
        rejected = false; try { rich.upgrade(Loadout.Ship.DEFENSE); } catch (IllegalStateException e) { rejected = true; }
        check(rejected && rich.balance() == 7000, "Upgrade cap / cumulative spending");
        java.io.StringWriter serialized = new java.io.StringWriter(); career.snapshot().store(serialized, "test");
        java.util.Properties loaded = new java.util.Properties(); loaded.load(new java.io.StringReader(serialized.toString()));
        Career fromDiskFormat = new Career(loaded);
        fromDiskFormat.complete("match-a", "TIMED", Difficulty.NORMAL, 1000, stats, "time");
        check(fromDiskFormat.balance() == 800 && fromDiskFormat.level(Loadout.Ship.SPEED) == 1 && fromDiskFormat.unlocked("KILLS_100"), "Serialized progress lost idempotence or upgrades");
        loaded.setProperty("best.STANDARD.EASY", "broken"); rejected = false;
        try { new Career(loaded); } catch (IllegalArgumentException e) { rejected = true; }
        check(rejected, "Corrupt numeric progress must be rejected before it can be overwritten");
        Career accumulated = new Career(); BattleStats sixty = new BattleStats(); sixty.kills = 60;
        accumulated.complete("first", "STANDARD", Difficulty.EASY, 600, sixty, "time");
        BattleStats forty = new BattleStats(); forty.kills = 40;
        accumulated.complete("second", "STANDARD", Difficulty.EASY, 400, forty, "time");
        check(accumulated.unlocked("KILLS_100") && !accumulated.unlocked("SCORE_1000"), "Cumulative kills and single-round score were confused");
        Game dash = new Game(Difficulty.EASY, GameMode.STANDARD, new Loadout(Loadout.Ship.SPEED, 0), new Random(3));
        dash.moveHero(450, 670); check(dash.activateSkill() && !dash.activateSkill() && dash.stats.skillUses == 1, "Skill activation / cooldown / count");
        dash.tick(); check(dash.hero.getLocationX() - 256 > 28 && dash.hero.isProtected(), "Dash must improve movement and protect the hero");
        dash.hero.decreaseHp(1000); check(dash.hero.getHp() == 80, "Dash did not protect against damage");
        dash.hero.tick(1160); check(!dash.hero.skillActive() && dash.hero.cooldownRemaining() == 6800, "Dash duration / cooldown elapsed incorrectly");
        dash.hero.tick(6800); check(dash.activateSkill(), "Skill must recharge using simulation time");
        Game burst = new Game(Difficulty.EASY, new Random(4)); burst.activateSkill();
        for (int i = 0; i < 8; i++) burst.tick();
        check(burst.stats.shots == 2 && burst.hero.getPower() == 54, "Burst must change actual firing rate and damage");
        burst.hero.tick(3680); check(!burst.hero.burstActive() && burst.hero.getPower() == 36, "Burst must restore base attack");
        Game shield = new Game(Difficulty.EASY, GameMode.STANDARD, new Loadout(Loadout.Ship.DEFENSE, 0), new Random(5));
        shield.activateSkill(); BossEnemy overlap = new BossEnemy(256, 670, 0, 0, 500); shield.enemies.add(overlap); shield.tick();
        check(shield.hero.getHp() == 160 && !overlap.notValid(), "A shield must not erase a colliding Boss");
        shield.hero.tick(3960); shield.hero.decreaseHp(10); check(shield.hero.getHp() == 150 && shield.hero.hitFlashRemaining() > 0, "Shield expiry / damage flash");
        check(noProps.effects.stream().anyMatch(e -> e.kind == BattleEffect.Kind.EXPLOSION), "Enemy destruction must create an explosion event");
        Game campaign = new Game(Difficulty.EASY, GameMode.CAMPAIGN, Loadout.competition(), new Random(6), 1);
        for (int i = 0; i < 3000 && !campaign.campaignBossActive(); i++) {
            for (AbstractAircraft e : campaign.enemies) if (!(e instanceof BossEnemy)) e.vanish();
            campaign.enemyBullets.clear(); campaign.tick();
        }
        check(campaign.campaignWave() == 3 && campaign.hasBoss() && !campaign.isOver(), "Campaign must run three waves then a Boss");
        BossEnemy stageBoss = (BossEnemy) campaign.enemies.stream().filter(e -> e instanceof BossEnemy).findFirst().orElseThrow();
        campaign.heroBullets.add(new HeroBullet(stageBoss.getLocationX(), stageBoss.getLocationY(), 0, 0, 10000)); campaign.tick();
        check(campaign.isOver() && campaign.stats.campaignCleared && campaign.stats.campaignStage == 1, "Campaign must complete only after the Boss dies");
        Career stages = new Career(); stages.complete("clear-one", "CAMPAIGN_1", Difficulty.EASY, campaign.getScore(), campaign.stats, "2026-11-11T00:00:00Z");
        check(stages.unlockedStage() == 2 && stages.stageCleared(1) && new Career(stages.snapshot()).unlockedStage() == 2, "Campaign unlocks must persist");
        BattleStats failedStage = new BattleStats(); failedStage.campaignStage = 2;
        stages.complete("fail-two", "CAMPAIGN_2", Difficulty.EASY, 0, failedStage, "2026-11-11T00:00:00Z"); check(stages.unlockedStage() == 2, "Failure must not unlock a stage");
        failedStage.campaignStage = 5; failedStage.campaignCleared = true;
        stages.complete("skip", "CAMPAIGN_5", Difficulty.EASY, 0, failedStage, "2026-11-11T00:00:00Z"); check(stages.unlockedStage() == 2, "Campaign stages must not be skipped");
        for (int stage = 2; stage <= 5; stage++) { BattleStats cleared = new BattleStats(); cleared.campaignStage = stage; cleared.campaignCleared = true; stages.complete("stage-" + stage, "CAMPAIGN_" + stage, Difficulty.EASY, 0, cleared, "2026-11-11T00:00:00Z"); }
        check(stages.unlockedStage() == 5 && stages.stageCleared(5), "Final stage must be recorded without creating an invalid stage six");
        check(GameMode.boardMode("CAMPAIGN_3").equals("CAMPAIGN_3") && GameMode.boardLabel("CAMPAIGN_3").contains("3"), "Stage rankings must retain their stage identity");
        Career daily = new Career(); BattleStats dailyStats = new BattleStats(); dailyStats.kills = 10;
        daily.complete("day-a", "STANDARD", Difficulty.EASY, 100, dailyStats, "2026-11-11T00:00:00Z");
        daily.complete("day-b", "TIMED", Difficulty.EASY, 100, dailyStats, "2026-11-11T01:00:00Z");
        daily.complete("day-c", "BOSS_RUSH", Difficulty.EASY, 100, dailyStats, "2026-11-11T02:00:00Z");
        check(daily.dailyProgress(DailyTask.KILLS, "2026-11-11") == 30 && daily.dailyProgress(DailyTask.GAMES, "2026-11-11") == 3 && daily.dailyProgress(DailyTask.CHALLENGES, "2026-11-11") == 2, "Daily progress must count completed games correctly");
        for (DailyTask task : DailyTask.values()) daily.claimDaily(task, "2026-11-11");
        check(daily.balance() == 850, "Daily rewards must be added exactly once");
        rejected = false; try { daily.claimDaily(DailyTask.KILLS, "2026-11-11"); } catch (IllegalStateException e) { rejected = true; }
        check(rejected && new Career(daily.snapshot()).dailyClaimed(DailyTask.KILLS, "2026-11-11"), "Daily claim must remain idempotent after reload");
        check(Career.beijingDay("2026-11-11T15:59:59Z").equals("2026-11-11") && Career.beijingDay("2026-11-11T16:00:00Z").equals("2026-11-12"), "Daily refresh must follow Shanghai midnight");
        daily.complete("day-c", "BOSS_RUSH", Difficulty.EASY, 100, dailyStats, "2026-11-12T00:00:00Z");
        check(daily.dailyProgress(DailyTask.GAMES, "2026-11-12") == 0 && !daily.dailyClaimed(DailyTask.KILLS, "2026-11-12"), "Old results must not be credited again on a new day");
        rejected = false; try { daily.claimDaily(DailyTask.KILLS, "2026-11-12"); } catch (IllegalStateException e) { rejected = true; }
        check(rejected, "Unfinished daily tasks must not pay out");
        BattleStats rating = new BattleStats(); rating.campaignStage = 1; rating.campaignCleared = true; rating.elapsedMs = CampaignRating.parTimeMs(1); rating.shots = 100; rating.hits = 40;
        check(CampaignRating.evaluate(rating, 50, 100) == 3, "Three-star criteria must include their exact boundaries");
        rating.elapsedMs++; check(CampaignRating.evaluate(rating, 50, 100) == 2, "Slow clear must lose the time criterion");
        check(CampaignRating.evaluate(rating, 49, 100) == 1, "Only one passed condition must still give one star");
        rating.hits = 0; check(CampaignRating.evaluate(rating, 10, 100) == 1, "A successful clear must award at least one star");
        rating.campaignCleared = false; check(CampaignRating.evaluate(rating, 100, 100) == 0, "Failed clears must not award stars");
        rating.campaignCleared = true; check(CampaignRating.evaluate(rating, 0, 100) == 0, "A destroyed hero must not earn a clear rating");
        check(CampaignRating.parTimeMs(5) > CampaignRating.parTimeMs(1) && CampaignRating.stars(2).equals("★★☆"), "Rating targets / display");
        Career starCareer = new Career(); rating.campaignStars = 3;
        starCareer.complete("three-stars", "CAMPAIGN_1", Difficulty.NORMAL, 100, rating, "2026-11-11T00:00:00Z");
        rating.campaignStars = 1; starCareer.complete("retry-low", "CAMPAIGN_1", Difficulty.NORMAL, 100, rating, "2026-11-11T01:00:00Z");
        check(starCareer.stageStars(1, Difficulty.NORMAL) == 3, "A lower replay must not downgrade the saved star record");
        check(new Career(starCareer.snapshot()).stageStars(1, Difficulty.NORMAL) == 3 && starCareer.stageStars(1, Difficulty.HARD) == 0, "Stars must persist and remain separate by difficulty");
        Game ending = new Game(Difficulty.EASY, new Random(1)); ending.tick(); ending.finishCompetition(123); int endingFrame = ending.getFrame(); ending.tick();
        check(ending.isOver() && ending.hero.getHp() > 0 && ending.getScore() == 123 && ending.getFrame() == endingFrame, "Server-timed settlement must stop a living hero and use server score");
        check(GameMode.boardMode("MULTI_TIMED_120").equals("MULTI_TIMED_120") && GameMode.boardLabel("MULTI_TIMED_120").contains("2"), "Timed multiplayer board identity");
        Career multiplayerDaily = new Career(); multiplayerDaily.complete("timed-online", "MULTI_TIMED_120", Difficulty.EASY, 100, new BattleStats(), "2026-11-11T00:00:00Z");
        check(multiplayerDaily.dailyProgress(DailyTask.CHALLENGES, "2026-11-11") == 0, "Timed multiplayer must not count as a single-player challenge task");
        System.out.println("CoreGameTest: " + checks + " behavioral checks passed");
    }
}
