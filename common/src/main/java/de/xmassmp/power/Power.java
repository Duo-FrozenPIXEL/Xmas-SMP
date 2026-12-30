package de.xmassmp.power;

import de.xmassmp.ability.AbilityContext;
import de.xmassmp.ability.ActiveAbility;
import de.xmassmp.effect.Easing;
import de.xmassmp.effect.EffectCanvas;
import de.xmassmp.effect.EffectTimeline;
import de.xmassmp.effect.ParticleSpec;
import de.xmassmp.effect.SoundStack;
import de.xmassmp.platform.LivingHandle;
import de.xmassmp.util.Rgb;
import de.xmassmp.util.Vec3;

import java.time.Duration;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/** Gemeinsamer Rahmen aller aktiven Kräfte: Cooldown aus der Config, Schutzgebiete, Start der Anwendung. */
abstract class Power implements ActiveAbility {

    static final String ROOTED = "§cDu bist gefesselt!";
    static final String PROTECTED = "§cHier wirkt dein Kristall nicht (geschützter Bereich).";

    final PowerRuntime runtime;
    private final String id;
    private final int slot;

    Power(PowerRuntime runtime, String id, int slot) {
        this.runtime = runtime;
        this.id = id;
        this.slot = slot;
        if (slot == 3) {
            runtime.registerUltimate(crystalId(), id);
        }
    }

    @Override
    public final String id() {
        return id;
    }

    @Override
    public final String crystalId() {
        return id.substring(0, id.indexOf('.'));
    }

    @Override
    public final int slot() {
        return slot;
    }

    @Override
    public final int requiredTier() {
        return slot == 3 ? 2 : 1;
    }

    @Override
    public final Duration cooldown() {
        return Duration.ofMillis(Math.round(runtime.config.get().number(id, "cooldownSeconds") * 1000));
    }

    /** Die Primärkraft ist eine Kombo aus mehreren Ladungen, die letzte ist der Abschluss. */
    @Override
    public final int charges() {
        return slot == 1 ? Math.max(1, (int) runtime.config.get().number(id, "charges")) : 1;
    }

    @Override
    public final Duration chargeDelay() {
        return Duration.ofMillis(Math.round(runtime.common("chargeDelaySeconds") * 1000));
    }

    @Override
    public final String problem(AbilityContext context) {
        Cast probe = new Cast(runtime, context, id);
        return probe.isProtected(probe.origin) ? PROTECTED : problem(probe);
    }

    /** @see ActiveAbility#problem */
    String problem(Cast cast) {
        return null;
    }

    @Override
    public final void activate(AbilityContext context) {
        Cast cast = runtime.begin(context, id);
        if (slot == 1 && cast.isFinisher() && runtime.formOf(cast.player.uuid()) != null) {
            runtime.scaleCooldown(context.data(), id, runtime.common("formPrimaryCooldownFactor"));
        }
        if (slot == 3) {
            runtime.warnNearby(cast, PowerInfo.byId(id).name());
        }
        cast(cast);
    }

    abstract void cast(Cast cast);

    // ------------------------------------------------------------------ Kurzformen für Effekte

    static ParticleSpec p(String type) {
        return ParticleSpec.of("minecraft:" + type);
    }

    static ParticleSpec p(String type, int count, double spread, double speed) {
        return p(type).count(count).spread(spread).speed(speed);
    }

    static ParticleSpec crumbs(String block, int count, double spread, double speed) {
        return ParticleSpec.block("minecraft:block", block).count(count).spread(spread).speed(speed);
    }

    /**
     * Sounds in Dreiergruppen: Name, Lautstärke, Tonhöhe. {@code "name@5"} startet 5 Ticks später.
     * Lautstärke über 1 vergrößert die Hörweite.
     */
    static SoundStack snd(Object... triples) {
        SoundStack.Builder out = SoundStack.builder();
        for (int i = 0; i < triples.length; i += 3) {
            String[] name = ((String) triples[i]).split("@");
            out.layer("minecraft:" + name[0], ((Number) triples[i + 1]).floatValue(),
                    ((Number) triples[i + 2]).floatValue(), 0.05f, name.length > 1 ? Integer.parseInt(name[1]) : 0);
        }
        return out.build();
    }

    /** Zeichnet die Front einer Welle beim aktuellen Radius. */
    interface WaveFront {
        void draw(EffectCanvas canvas, double radius);
    }

    /**
     * Welle, die sich über den Boden ausbreitet; jedes Ziel wird einmal getroffen, wenn die Front es
     * erreicht.
     */
    static EffectTimeline.Builder wave(EffectTimeline.Builder timeline, int start, int ticks, Cast cast, Vec3 center,
                                       double radius, double height, WaveFront front, Consumer<LivingHandle> onHit) {
        Set<UUID> hit = new HashSet<>();
        return timeline.during(start, ticks, Easing.EASE_OUT, (c, p, f) -> {
            double r = Math.max(0.6, radius * p);
            front.draw(c, r);
            for (LivingHandle target : cast.foesInCircle(center, r, height)) {
                if (hit.add(target.uuid())) {
                    onHit.accept(target);
                }
            }
        });
    }

    /** Punkte pro Ring, damit der Abstand unabhängig vom Radius gleich wirkt. */
    static int around(double radius, double spacing) {
        return Math.max(8, (int) Math.round(2 * Math.PI * radius / spacing));
    }

    static EffectTimeline.Builder timeline() {
        return EffectTimeline.builder();
    }

    static Vec3 up(double y) {
        return new Vec3(0, y, 0);
    }

    static double horizontal(LivingHandle a, Vec3 b) {
        Vec3 d = a.position().subtract(b);
        return Math.hypot(d.x(), d.z());
    }

    /** Untergrund-Block für Splitter; Luft und Unbekanntes werden zu Stein. */
    static String groundBlock(Cast cast, Vec3 at) {
        String id = cast.host.blockAt(cast.world, at.add(0, -0.5, 0));
        return id.endsWith("air") || id.endsWith("water") || id.endsWith("lava") ? "minecraft:stone" : id;
    }

    static Rgb rgb(String hex) {
        return Rgb.hex(hex);
    }
}
