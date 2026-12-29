package de.xmassmp.power;

import de.xmassmp.crystal.Crystal;
import de.xmassmp.crystal.CrystalRegistry;
import de.xmassmp.effect.EffectTimeline;
import de.xmassmp.effect.ParticleSpec;
import de.xmassmp.effect.Shapes;
import de.xmassmp.platform.PlayerHandle;
import de.xmassmp.player.PlayerData;
import de.xmassmp.player.PlayerDataStore;
import de.xmassmp.util.Vec3;

import java.util.Map;

/** Dezente Aura um Spieler mit Tier-2-Kristall; beim Schleichen oder unsichtbar verschwindet sie. */
public final class TierAura {

    private static final int INTERVAL = 40;
    private static final Map<String, String> SPARK = Map.of("fire", "small_flame", "wind", "cloud",
            "shadow", "witch", "nature", "cherry_leaves");

    private final PowerRuntime runtime;
    private final CrystalRegistry crystals;
    private final PlayerDataStore players;

    public TierAura(PowerRuntime runtime, CrystalRegistry crystals, PlayerDataStore players) {
        this.runtime = runtime;
        this.crystals = crystals;
        this.players = players;
    }

    /** Einmal pro Server-Tick. */
    public void tick(long ticks) {
        if (ticks % INTERVAL != 0 || !runtime.config.get().flag("common", "tier2Aura")) {
            return;
        }
        for (PlayerHandle player : runtime.platform.onlinePlayers()) {
            PlayerData data = players.get(player.uuid());
            if (data.tier() >= 2 && player.isAlive()) {
                crystals.get(data.crystalId()).ifPresent(crystal ->
                        runtime.effects.play(orbit(crystal, player, ticks), player.world(), player::position));
            }
        }
    }

    /** Zwei Funken auf gegenläufigen, gekippten Bahnen. */
    private EffectTimeline orbit(Crystal crystal, PlayerHandle player, long ticks) {
        ParticleSpec dust = ParticleSpec.transition(crystal.color(), crystal.accentColor(), 0.7f);
        String spark = SPARK.get(crystal.id());
        return EffectTimeline.builder().during(0, INTERVAL, (c, p, f) -> {
            if (f % 2 != 0 || player.isSneaking() || runtime.host.living(player).isInvisible()) {
                return;
            }
            double angle = (ticks + f) * 0.14;
            Vec3 waist = new Vec3(0, 0.9, 0);
            c.particle(dust, Shapes.orbitPoint(0.85, angle, 0.5, 0.4).add(waist));
            c.particle(dust, Shapes.orbitPoint(0.85, -angle, -0.5, 0.4).add(waist));
            if (spark != null && f == 20) {
                c.particle(Power.p(spark), Shapes.orbitPoint(0.85, angle, 0.5, 0.4).add(waist));
            }
        }).build();
    }
}
