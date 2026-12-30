package de.xmassmp.power;

import de.xmassmp.MutableClock;
import de.xmassmp.TestPlatform;
import de.xmassmp.TestPlatform.FakePlayer;
import de.xmassmp.XmasCore;
import de.xmassmp.ability.ActiveAbility;
import de.xmassmp.player.PlayerData;
import de.xmassmp.util.Vec3;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Alle Kräfte in einer simulierten Arena: Wirkung, Nachsetzen, Balance-Grenzen, Aufräumen. */
class PowersTest {

    @TempDir
    Path dir;

    private final MutableClock clock = new MutableClock(Instant.parse("2026-12-20T12:00:00Z"));
    private TestPlatform platform;
    private Arena arena;
    private XmasCore core;
    private FakePlayer steve;
    private PlayerData data;

    @BeforeEach
    void setUp() {
        platform = new TestPlatform(dir);
        arena = new Arena();
        platform.combat = arena;
        core = new XmasCore(platform, clock);
        core.start();
        steve = platform.join("Steve");
        steve.position = new Vec3(0, 64, 0);
        core.onPlayerJoin(steve);
        data = core.players().get(steve.uuid());
        data.setEnergy(10);
        data.setTier(2);
        aimAt(6);
    }

    @AfterEach
    void noErrors() {
        assertEquals(List.of(), platform.errors);
    }

    private void aimAt(double distance) {
        steve.look = new Vec3(0, -0.9, distance).normalize();
    }

    private void crystal(String id) {
        data.setCrystalId(id);
        ticks(3);
    }

    private void ticks(int n) {
        for (int i = 0; i < n; i++) {
            clock.advance(Duration.ofMillis(50));
            core.tick();
            arena.step();
        }
    }

    private void key(int slot) {
        core.onAbilityKey(steve, slot);
    }

    /** Kräfte sind vorbei: nichts läuft weiter, nichts bleibt am Ziel oder in der Welt hängen. */
    private void assertClean(Arena.Dummy... targets) {
        assertEquals(0, core.powers().activeCasts(), "laufende Kräfte");
        assertEquals(0, core.effects().activeDisplays(), "übrige Displays");
        for (Arena.Dummy target : targets) {
            assertTrue(target.modifiers.keySet().stream().noneMatch(k -> k.endsWith("/root")), "noch gefesselt: " + target.modifiers);
        }
    }

    /** Führt {@code ticks} Ticks aus, schlägt alle 12 Ticks zu und liefert den größten Schaden in einer Sekunde. */
    private double fight(Arena.Dummy target, int ticks, boolean melee) {
        double[] history = new double[ticks + 1];
        double worst = 0;
        history[0] = target.damage;
        for (int i = 1; i <= ticks; i++) {
            if (melee && i % 12 == 0) {
                core.onMeleeHit(steve, target);
            }
            ticks(1);
            history[i] = target.damage;
            worst = Math.max(worst, history[i] - history[Math.max(0, i - 20)]);
        }
        return worst;
    }

    @ParameterizedTest
    @ValueSource(strings = {"fire", "earth", "wind", "shadow", "nature"})
    void primaryComboChasesAFleeingEnemyThreeTimes(String crystal) {
        crystal(crystal);
        ActiveAbility primary = core.abilities().active(crystal, 1).orElseThrow();
        Arena.Dummy target = arena.add(0, 6);
        target.flee = new Vec3(0.12, 0, 0.25); // schräg wegsprinten
        ticks(1);
        double before = 0;
        for (int use = 1; use <= 3; use++) {
            Vec3 to = target.center().subtract(steve.eyePosition());
            steve.look = to.normalize();
            key(1);
            assertEquals(use == 3, data.isOnCooldown(primary.id(), clock.millis()), "Cooldown erst nach Ladung 3, war " + use);
            fight(target, 30, false);
            assertTrue(target.damage > before, crystal + ": Ladung " + use + " trifft den Fliehenden nicht");
            before = target.damage;
        }
        ticks(100);
        assertTrue(target.damage >= 9 && target.damage <= 16, crystal + ": Kombo macht " + target.damage);
        assertClean(target, arena.living(steve));
    }

    @Test
    void chargesShowInHudNeedAPauseAndComeBack() {
        crystal("wind");
        arena.add(0, 6);
        ticks(10);
        assertTrue(steve.lastActionBar().contains("●●●"), steve.lastActionBar());
        key(1);
        key(1); // zu schnell: zählt nicht
        ticks(12);
        assertTrue(steve.lastActionBar().contains("●●§8○"), steve.lastActionBar());
        key(1);
        ticks(12);
        assertTrue(steve.lastActionBar().contains("●§8○○"), steve.lastActionBar());
        ticks(13 * 20);
        assertTrue(steve.lastActionBar().contains("●●●"), "nach einer Cooldown-Länge Pause wieder voll: " + steve.lastActionBar());
        assertFalse(data.isOnCooldown("wind.gust", clock.millis()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"fire", "earth", "wind", "shadow", "nature"})
    void secondaryEmpowersTheWeaponAndFinishesWithARecast(String crystal) {
        crystal(crystal);
        ActiveAbility ability = core.abilities().active(crystal, 2).orElseThrow();
        Arena.Dummy target = arena.add(0, 3);
        ticks(1);
        key(2);
        double burst = fight(target, 72, true);
        assertTrue(target.damage >= 4.5, ability.id() + " verstärkt Treffer kaum: " + target.damage);
        double before = target.damage;
        assertTrue(core.powers().canRecast(steve.uuid(), ability.id()), ability.id() + ": Nachsetzen offen");
        key(2);
        burst = Math.max(burst, fight(target, 40, false));
        assertTrue(target.damage > before, ability.id() + ": Nachsetzen macht keinen Schaden");
        assertTrue(burst <= 11, ability.id() + ": " + burst + " Schaden in einer Sekunde");
        ticks(260);
        assertFalse(core.powers().isArmed(steve.uuid()));
        assertClean(target, arena.living(steve));
    }

    @ParameterizedTest
    @ValueSource(strings = {"fire", "earth", "wind", "shadow", "nature"})
    void ultimateTransformsBoostsAndCleansUp(String crystal) {
        crystal(crystal);
        ActiveAbility ability = core.abilities().active(crystal, 3).orElseThrow();
        Arena.Dummy self = arena.living(steve);
        Arena.Dummy target = arena.add(0, 3);
        ticks(1);
        key(1);
        ticks(20);
        platform.effects.clear();
        key(3);
        ticks(30);
        assertTrue(core.powers().formOf(steve.uuid()) != null, ability.id() + " verwandelt nicht");
        assertTrue(self.modifiers.containsKey("minecraft:attack_damage/" + crystal + "_form"), self.modifiers.toString());
        assertTrue(steve.lastActionBar().contains("●●●"), "Verwandlung füllt F auf: " + steve.lastActionBar());
        target.damage = 0;
        double burst = fight(target, 250, true);
        assertTrue(target.damage >= 20 && target.damage <= 60, ability.id() + " macht " + target.damage + " in 12 s Dauerkampf");
        assertTrue(burst <= 11, ability.id() + ": " + burst + " Schaden in einer Sekunde");
        assertTrue(platform.effects.stream().filter(e -> e.startsWith("p:")).count() > 1500, "zu wenig Partikel");
        ticks(120);
        assertClean(target, self);
        assertTrue(self.modifiers.keySet().stream().noneMatch(k -> k.contains("form") || k.contains("growth")), self.modifiers.toString());
    }

    @Test
    void killExtendsTheTransformation() {
        crystal("shadow");
        FakePlayer alex = platform.join("Alex");
        core.onPlayerJoin(alex);
        key(3);
        ticks(60);
        int left = core.powers().formOf(steve.uuid()).ticksLeft();
        core.onPlayerDeath(alex, steve);
        assertEquals(left + 80, core.powers().formOf(steve.uuid()).ticksLeft());
    }

    @Test
    void changingTheCrystalEndsTheTransformation() {
        crystal("earth");
        key(3);
        ticks(40);
        crystal("fire");
        assertEquals(null, core.powers().formOf(steve.uuid()));
        assertTrue(arena.living(steve).modifiers.isEmpty(), arena.living(steve).modifiers.toString());
        ticks(2);
        assertClean();
    }

    @Test
    void shadowFinisherExecutesTheWounded() {
        crystal("shadow");
        double[] damage = new double[2];
        for (int run = 0; run < 2; run++) {
            arena.bodies.clear();
            steve.position = new Vec3(0, 64, 0);
            steve.look = new Vec3(0, 0, 1);
            Arena.Dummy target = arena.add(0, 6);
            target.health = run == 0 ? 1 : 0.3;
            for (int i = 0; i < 3; i++) {
                key(1);
                ticks(25);
                steve.look = target.center().subtract(steve.eyePosition()).normalize();
            }
            damage[run] = target.damage;
            clock.advance(Duration.ofMinutes(1));
        }
        assertEquals(damage[0] + 3, damage[1], 0.01, "1,5 Herzen Hinrichtung");
    }

    @Test
    void ultimateIsInterruptedByEnoughPlayerDamage() {
        crystal("fire");
        FakePlayer alex = platform.join("Alex");
        core.onPlayerJoin(alex);
        ticks(1);
        key(3);
        ticks(10);
        long full = data.remainingCooldownMillis("fire.inferno_sun", clock.millis());
        core.onPlayerDamaged(steve, alex, 4);
        assertEquals(1, core.powers().activeCasts());
        core.onPlayerDamaged(steve, alex, 2);
        assertEquals(0, core.powers().activeCasts(), "3 Herzen unterbrechen");
        assertTrue(data.remainingCooldownMillis("fire.inferno_sun", clock.millis()) <= full / 2 + 50, "nur halber Cooldown");
        ticks(2);
        assertClean();
    }

    @Test
    void ultimateIsLockedAfterRespawn() {
        crystal("wind");
        core.onPlayerRespawn(steve);
        key(3);
        assertEquals(0, core.powers().activeCasts());
        assertTrue(steve.lastActionBar().contains("Abklingzeit"), steve.lastActionBar());
    }

    @Test
    void deathAndQuitEndRunningPowers() {
        crystal("nature");
        key(3);
        ticks(60);
        core.onPlayerDeath(steve, null);
        ticks(2);
        assertClean();
        key(2);
        ticks(5);
        core.onPlayerQuit(steve.uuid());
        platform.quit(steve);
        ticks(2);
        assertClean();
    }

    @Test
    void protectedAreaRejectsWithoutCooldown() {
        crystal("earth");
        arena.spawnProtected = true;
        key(1);
        assertFalse(data.isOnCooldown("earth.quake", clock.millis()));
        assertTrue(steve.lastActionBar().contains("geschützt"), steve.lastActionBar());
    }

    @Test
    void boulderBlocksOneHitPerRockWithPause() {
        crystal("earth");
        Arena.Dummy zombie = arena.add(0, 2);
        key(2);
        ticks(5);
        assertFalse(core.allowDamage(steve, zombie, false), "erster Felsen blockt");
        assertTrue(core.allowDamage(steve, zombie, false), "kurz danach nicht");
        ticks(20);
        assertFalse(core.allowDamage(steve, zombie, false));
        ticks(20);
        assertFalse(core.allowDamage(steve, zombie, false));
        ticks(20);
        assertTrue(core.allowDamage(steve, zombie, false), "alle drei verbraucht");
    }

    @Test
    void controlEffectsHaveDiminishingReturns() {
        Arena.Dummy target = arena.add(0, 2);
        assertEquals(40, core.powers().control(target, 40));
        assertEquals(20, core.powers().control(target, 40));
        assertEquals(0, core.powers().control(target, 40));
        ticks(6 * 20 + 1);
        assertEquals(40, core.powers().control(target, 40));
    }

    @Test
    void tornadoInsideEmbersIgnites() {
        crystal("wind");
        Arena.Dummy target = arena.add(0, 3);
        core.powers().addZone(FirePowers.EMBER_ZONE, TestPlatform.WORLD, new Vec3(0, 64, 3), 8, 200);
        key(2);
        ticks(40);
        assertTrue(target.burning > 0);
    }

    @Test
    void passivesReactAndEndWithTheCrystal() {
        Arena.Dummy self = arena.living(steve);
        crystal("wind");
        assertTrue(arena.airJump.contains(steve.uuid()));
        assertFalse(core.allowDamage(steve, null, true), "Federleicht");
        assertTrue(core.onAirJump(steve));
        assertFalse(core.onAirJump(steve), "Abklingzeit");

        crystal("fire");
        assertFalse(arena.airJump.contains(steve.uuid()));
        assertTrue(core.allowDamage(steve, null, true));
        assertTrue(self.effects.containsKey("minecraft:fire_resistance"));
        Arena.Dummy target = arena.add(0, 2);
        core.onMeleeHit(steve, target);
        assertTrue(target.burning > 50, "Brenndauer " + target.burning);

        crystal("earth");
        assertFalse(self.effects.containsKey("minecraft:fire_resistance"));
        assertEquals(0.5, self.modifiers.get("minecraft:knockback_resistance/steadfast"));
        core.onBlockBroken(steve, "minecraft:deepslate_iron_ore", steve.position, false);
        assertTrue(self.effects.containsKey("minecraft:haste"));

        crystal("shadow");
        assertTrue(self.modifiers.isEmpty());
        arena.light = 2;
        steve.sneaking = true;
        ticks(11 * 20); // Kampfsperre vom Treffer oben + 2 s schleichen
        assertTrue(self.effects.containsKey("minecraft:invisibility"));

        crystal("nature");
        ticks(60);
        assertTrue(self.healed > 0, "Wurzelkraft auf Gras");
        int doubled = 0;
        for (int i = 0; i < 400; i++) {
            doubled += core.onBlockBroken(steve, "minecraft:wheat", steve.position, true) ? 1 : 0;
        }
        assertTrue(doubled > 50 && doubled < 160, "etwa 25 %: " + doubled);
    }

    @Test
    void everyPowerHasInfoAndConfig() {
        assertEquals(25, PowerInfo.ALL.size());
        for (PowerInfo info : PowerInfo.ALL) {
            var ability = core.abilities().get(info.id()).orElseThrow();
            assertEquals(info.tier(), ability.requiredTier(), info.id());
            assertTrue(core.config().get().abilityEnabled(info.id()), info.id());
            if (ability instanceof ActiveAbility active) {
                assertEquals(info.slot(), active.slot(), info.id());
            }
        }
    }
}
