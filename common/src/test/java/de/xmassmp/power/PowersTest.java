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
import org.junit.jupiter.params.provider.CsvSource;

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

    @ParameterizedTest
    @CsvSource({"fire,true", "earth,true", "wind,true", "shadow,true", "nature,true",
            "fire,false", "earth,false", "wind,false", "shadow,false", "nature,false"})
    void everyPowerHitsStaysBalancedAndCleansUp(String crystal, boolean recast) {
        crystal(crystal);
        for (int slot = 1; slot <= 3; slot++) {
            ActiveAbility ability = core.abilities().active(crystal, slot).orElseThrow();
            arena.bodies.clear();
            steve.position = new Vec3(0, 64, 0);
            aimAt(5);
            Arena.Dummy target = arena.add(0, 5);
            ticks(1);
            platform.effects.clear();
            key(slot);
            assertTrue(data.isOnCooldown(ability.id(), clock.millis()), ability.id() + " startet: " + steve.actionBar);
            for (int i = 0; i < 40; i++) {
                ticks(10);
                if (recast) {
                    key(slot);
                }
            }
            ticks(200);
            // Heilung, oder Schaden erst beim zweiten Druck
            boolean harmless = ability.id().equals("nature.blossom_heal")
                    || !recast && List.of("earth.boulder", "shadow.shadow_step", "shadow.nightfall").contains(ability.id());
            assertTrue(harmless || target.damage > 0, ability.id() + " trifft nicht");
            // Samt Nachbrennen, mit und ohne Nachsetzen: kein Ein-Knopf-Kill (20 Punkte = volles Leben ohne Rüstung).
            double limit = slot == 3 ? 15 : 10;
            assertTrue(target.damage <= limit, ability.id() + " macht " + target.damage + " Schaden");
            assertTrue(platform.effects.stream().filter(e -> e.startsWith("p:")).count() > 400, ability.id() + ": zu wenig Partikel");
            assertTrue(platform.effects.stream().anyMatch(e -> e.startsWith("s:")), ability.id() + ": kein Sound");
            assertClean(target, arena.living(steve));
            clock.advance(Duration.ofMinutes(5));
            ticks(140); // Kontroll-Schutz läuft aus
        }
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
    void recastWorksDuringCooldownAndShowsInHud() {
        crystal("wind");
        steve.look = new Vec3(0, 0, 1);
        key(1);
        ticks(12);
        assertTrue(steve.lastActionBar().contains("§e↻"), steve.lastActionBar());
        assertTrue(steve.position.z() > 2, "nach vorn gesprungen: " + steve.position);
        key(1);
        assertEquals(0, steve.position.z(), 0.01, "zurück beim Windecho");
    }

    @Test
    void ambushAddsDamageToNextMeleeHitOnly() {
        crystal("shadow");
        Arena.Dummy target = arena.add(0, 6);
        ticks(1);
        key(1);
        assertTrue(steve.position.z() > 6, "hinter dem Ziel: " + steve.position);
        core.onMeleeHit(steve, target);
        assertEquals(3, target.damage, 0.01, "1,5 Herzen Bonus");
        core.onMeleeHit(steve, target);
        assertEquals(3, target.damage, 0.01);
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
