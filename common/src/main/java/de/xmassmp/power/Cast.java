package de.xmassmp.power;

import de.xmassmp.ability.AbilityContext;
import de.xmassmp.crystal.Crystal;
import de.xmassmp.effect.EffectHandle;
import de.xmassmp.effect.EffectTimeline;
import de.xmassmp.platform.CombatHost;
import de.xmassmp.platform.LivingHandle;
import de.xmassmp.platform.PlayerHandle;
import de.xmassmp.platform.WorldRef;
import de.xmassmp.util.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Eine laufende Anwendung einer Kraft. Animation und Wirkung stecken gemeinsam in
 * {@link EffectTimeline}s, damit Treffer immer zum Bild passen. Stirbt der Anwender, verschwindet er
 * oder wird er unterbrochen, enden alle Timelines und die {@link #onEnd Aufräumschritte} laufen.
 */
final class Cast {

    final PowerRuntime runtime;
    final AbilityContext context;
    final String id;
    final PlayerHandle player;
    final LivingHandle self;
    final CombatHost host;
    final Crystal crystal;
    final WorldRef world;
    /** Fußposition beim Auslösen. */
    final Vec3 origin;
    final GroundMap ground;

    private final List<EffectHandle> handles = new ArrayList<>();
    private final List<Runnable> cleanup = new ArrayList<>();
    private long chargingUntil;
    private double damageWhileCharging;
    private boolean finished;

    Cast(PowerRuntime runtime, AbilityContext context, String id) {
        this.runtime = runtime;
        this.context = context;
        this.id = id;
        this.player = context.player();
        this.host = runtime.host;
        this.self = host.living(player);
        this.crystal = context.crystal();
        this.world = player.world();
        this.origin = player.position();
        this.ground = new GroundMap(host, world, origin.y(), 5, 12);
    }

    // ------------------------------------------------------------------ Werte

    double number(String key) {
        return runtime.config.get().number(id, key);
    }

    int seconds(String key) {
        return (int) Math.round(number(key) * 20);
    }

    /** Dauer eines Effekts, skaliert mit der Energie. */
    int scaledSeconds(String key) {
        return (int) Math.round(number(key) * 20 * context.strength());
    }

    /** Radius/Reichweite: schrumpft mit wenig Energie nur leicht, damit die Kraft noch trifft. */
    double radius(String key) {
        double base = runtime.common("radiusBase");
        return number(key) * (base + (1 - base) * context.strength());
    }

    /** Letzte Ladung der Primär-Kombo. */
    boolean isFinisher() {
        return context.step() >= context.steps();
    }

    /** Schaden dieser Ladung: {@code hitDamageHearts}, beim Abschluss {@code finisherDamageHearts}. */
    double comboDamage() {
        return number(isFinisher() ? "finisherDamageHearts" : "hitDamageHearts");
    }

    // ------------------------------------------------------------------ Ablauf

    EffectHandle play(EffectTimeline timeline, Vec3 at) {
        return track(runtime.effects.play(timeline, world, at));
    }

    /** Effekt, der einem beweglichen Punkt folgt. */
    EffectHandle play(EffectTimeline timeline, Supplier<Vec3> anchor) {
        return track(runtime.effects.play(timeline, world, anchor));
    }

    private EffectHandle track(EffectHandle handle) {
        if (finished) {
            handle.cancel();
        }
        handles.add(handle);
        return handle;
    }

    /** Läuft genau einmal, wenn die Kraft endet – egal aus welchem Grund. */
    void onEnd(Runnable step) {
        cleanup.add(step);
    }

    boolean isDone() {
        return handles.stream().allMatch(EffectHandle::isDone);
    }

    void cancel() {
        handles.forEach(EffectHandle::cancel);
        finish();
    }

    void finish() {
        if (!finished) {
            finished = true;
            cleanup.forEach(Runnable::run);
        }
    }

    boolean isFinished() {
        return finished;
    }

    void recast(int ticks, int uses, BooleanSupplier action) {
        runtime.openRecast(player.uuid(), id, ticks, uses, action);
        onEnd(() -> runtime.closeRecast(player.uuid(), id));
    }

    /** Solange die Aufladung läuft, kann genug Schaden die Kraft unterbrechen. */
    void interruptibleFor(int ticks) {
        chargingUntil = runtime.now() + ticks;
    }

    boolean absorbInterrupt(double points, double limit) {
        if (runtime.now() >= chargingUntil || finished) {
            return false;
        }
        damageWhileCharging += points;
        return damageWhileCharging >= limit;
    }

    // ------------------------------------------------------------------ Wirkung

    List<LivingHandle> foes(Vec3 center, double radius) {
        return host.targets(player, world, center, radius, runtime.config.get().flag("common", "hitPassiveMobs"));
    }

    /** Gegner in einem stehenden Zylinder (Kreis am Boden plus Höhe) – passend zu den Bodenkreisen. */
    List<LivingHandle> foesInCircle(Vec3 center, double radius, double height) {
        return foes(center, Math.hypot(radius, height)).stream().filter(t -> {
            Vec3 d = t.position().subtract(center);
            return Math.hypot(d.x(), d.z()) <= radius + 0.3 && Math.abs(d.y()) <= height;
        }).toList();
    }

    /** @param hearts Basis-Schaden in Herzen; Energie und Config-Multiplikator kommen hier dazu */
    boolean hurt(LivingHandle target, double hearts) {
        boolean hit = hearts > 0 && target.damage(player, context.scaledDamage(hearts * 2));
        if (hit) {
            runtime.remember(player.uuid(), target);
        }
        return hit;
    }

    int control(LivingHandle target, int ticks) {
        return runtime.control(target, ticks);
    }

    void slow(LivingHandle target, int ticks, int level) {
        int allowed = control(target, ticks);
        if (allowed > 0) {
            target.addEffect("minecraft:slowness", allowed, level - 1, true);
        }
    }

    /** Stößt ein Ziel waagrecht von {@code from} weg. */
    static void knock(LivingHandle target, Vec3 from, double strength, double up) {
        Vec3 d = target.position().subtract(from);
        Vec3 flat = new Vec3(d.x(), 0, d.z());
        Vec3 dir = flat.length() < 0.05 ? Vec3.ZERO : flat.normalize();
        target.push(new Vec3(dir.x() * strength, up, dir.z() * strength));
    }

    /**
     * Der Gegner, um den es gerade geht: im Fadenkreuz, sonst der zuletzt getroffene, sonst der nächste
     * vor dem Anwender. So findet eine Kraft auch mitten in der Bewegung ihr Ziel.
     */
    LivingHandle prey(double range) {
        LivingHandle aimed = lookTarget(range);
        if (aimed != null) {
            return aimed;
        }
        Vec3 eye = player.eyePosition();
        LivingHandle last = runtime.lastPrey(player.uuid());
        LivingHandle best = null;
        double bestScore = Double.MAX_VALUE;
        for (LivingHandle foe : foes(self.center(), range)) {
            Vec3 to = foe.center().subtract(eye);
            boolean known = last != null && last.uuid().equals(foe.uuid());
            double facing = to.normalize().dot(player.lookDirection());
            // Unsichtbare verrät die Zielhilfe nicht.
            if (facing < (known ? 0 : 0.5) || foe.isInvisible() || !host.clearPath(world, eye, foe.center())) {
                continue;
            }
            double score = to.length() * (1.6 - facing) - (known ? range : 0);
            if (score < bestScore) {
                bestScore = score;
                best = foe;
            }
        }
        return best;
    }

    /** Lebt das Ziel noch und ist es in derselben Welt? */
    boolean reachable(LivingHandle target) {
        return target != null && target.isAlive() && target.world().equals(world);
    }

    /** Der nächste Gegner ungefähr im Fadenkreuz mit Sichtlinie. */
    LivingHandle lookTarget(double range) {
        return lookTarget(this, range);
    }

    private static LivingHandle lookTarget(Cast cast, double range) {
        Vec3 eye = cast.player.eyePosition();
        Vec3 look = cast.player.lookDirection();
        LivingHandle best = null;
        double bestScore = Double.MAX_VALUE;
        for (LivingHandle target : cast.foes(eye.add(look.scale(range / 2)), range / 2 + 3)) {
            Vec3 to = target.center().subtract(eye);
            double along = to.dot(look);
            if (along < 0.5 || along > range) {
                continue;
            }
            double off = to.subtract(look.scale(along)).length();
            // Etwas Zielhilfe, die mit der Entfernung wächst.
            if (off > 0.7 + along * 0.05 || !cast.host.clearPath(cast.world, eye, target.center())) {
                continue;
            }
            double score = off * 4 + along * 0.1;
            if (score < bestScore) {
                bestScore = score;
                best = target;
            }
        }
        return best;
    }

    /** Waagrechte Blickrichtung. */
    Vec3 heading() {
        Vec3 look = player.lookDirection();
        Vec3 flat = new Vec3(look.x(), 0, look.z());
        return flat.length() < 0.01 ? new Vec3(1, 0, 0) : flat.normalize();
    }

    /** Punkt am Boden unter dem Fadenkreuz. */
    Vec3 aimGround(double range) {
        CombatHost.BlockHit hit = host.raycast(world, player.eyePosition(), player.lookDirection(), range);
        double y = host.groundY(world, hit.point(), 2, hit.hit() ? 6 : 24);
        return new Vec3(hit.point().x(), Double.isNaN(y) ? hit.point().y() : y, hit.point().z());
    }

    boolean isProtected(Vec3 position) {
        return host.isProtected(player, world, position);
    }
}
