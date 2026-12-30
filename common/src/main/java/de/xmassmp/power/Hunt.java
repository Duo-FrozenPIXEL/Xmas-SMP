package de.xmassmp.power;

import de.xmassmp.effect.EffectCanvas;
import de.xmassmp.effect.EffectHandle;
import de.xmassmp.effect.ParticleSpec;
import de.xmassmp.effect.Shapes;
import de.xmassmp.platform.LivingHandle;
import de.xmassmp.util.Vec3;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** Bausteine für Kampf in Bewegung: Sturmangriff, zielsuchende Geschosse, Waffen-Leuchten. */
final class Hunt {

    private Hunt() {
    }

    /** Zeichnet einen bewegten Gegenstand; {@code direction} ist normalisiert. */
    interface Trail {
        void draw(EffectCanvas canvas, Vec3 at, Vec3 direction, int frame);
    }

    /**
     * Sturmangriff. Mit Ziel folgt er dessen Bewegung, sonst geht es in Blickrichtung. Jeder berührte
     * Gegner wird einmal getroffen.
     *
     * @param pierce {@code true}: durch das Ziel hindurch, {@code false}: beim Ziel abbremsen
     */
    static void dash(Cast cast, LivingHandle target, double speed, int ticks, boolean pierce, Trail trail,
                     Consumer<LivingHandle> onHit) {
        Vec3 look = cast.player.lookDirection();
        Vec3[] dir = {new Vec3(look.x(), Math.max(-0.35, Math.min(0.5, look.y())), look.z()).normalize()};
        Set<UUID> hit = new HashSet<>();
        EffectHandle[] run = new EffectHandle[1];
        int[] passed = {0};
        cast.runtime.preventFall(cast.player.uuid(), ticks + 60);
        run[0] = cast.play(Power.timeline().during(0, ticks, (c, p, f) -> {
            if (cast.runtime.isRooted(cast.self)) {
                run[0].cancel();
                return;
            }
            Vec3 here = cast.self.center();
            double step = speed;
            if (cast.reachable(target) && !hit.contains(target.uuid())) {
                Vec3 to = target.center().subtract(here);
                if (to.length() > 0.3) {
                    dir[0] = to.normalize();
                }
                step = pierce ? speed : Math.min(speed, Math.max(0.35, to.length() * 0.7));
            }
            Vec3 lift = cast.self.isOnGround() && dir[0].y() < 0.12 ? new Vec3(0, 0.12, 0) : Vec3.ZERO;
            cast.self.setVelocity(dir[0].scale(step).add(lift));
            trail.draw(c, here, dir[0], f);
            for (LivingHandle foe : cast.foes(here, 1.9)) {
                if (hit.add(foe.uuid())) {
                    onHit.accept(foe);
                }
            }
            boolean arrived = target != null && hit.contains(target.uuid());
            if (arrived && passed[0]++ >= 2) {
                // Knapp hinter dem Ziel abbremsen, damit der nächste Angriff sofort passt.
                cast.self.setVelocity(dir[0].scale(0.25));
                run[0].cancel();
            } else if (arrived && !pierce) {
                cast.self.setVelocity(dir[0].scale(0.15).add(0, 0.12, 0));
                run[0].cancel();
            } else if (f == ticks - 1) {
                cast.self.setVelocity(dir[0].scale(speed * 0.35));
            }
        }).build(), cast.player::position);
    }

    /**
     * Geschoss, das sein Ziel verfolgt.
     *
     * @param turn     0 = fliegt geradeaus, 1 = dreht sofort zum Ziel
     * @param onImpact Einschlagpunkt und getroffener Gegner ({@code null} bei einem Block oder am Ende)
     */
    static void homing(Cast cast, Vec3 from, Vec3 direction, LivingHandle target, double speed, double turn, int life,
                       Trail trail, BiConsumer<Vec3, LivingHandle> onImpact) {
        Vec3[] at = {from};
        Vec3[] dir = {direction.normalize()};
        EffectHandle[] flight = new EffectHandle[1];
        flight[0] = cast.play(Power.timeline().during(0, life, (c, p, f) -> {
            if (cast.reachable(target)) {
                Vec3 to = target.center().subtract(at[0]);
                // Wird mit der Zeit wendiger, damit es nicht ewig kreist.
                double t = Math.min(1, turn + f * 0.02);
                Vec3 mixed = dir[0].lerp(to.normalize(), t);
                dir[0] = mixed.length() < 0.05 ? to.normalize() : mixed.normalize();
            }
            Vec3 next = at[0].add(dir[0].scale(speed));
            LivingHandle victim = cast.foes(at[0].lerp(next, 0.5), 0.9 + speed / 2).stream().findFirst().orElse(null);
            boolean wall = victim == null && !cast.host.clearPath(cast.world, at[0], next);
            if (!wall) {
                at[0] = next;
            }
            trail.draw(c, at[0], dir[0], f);
            if (victim != null || wall || f == life - 1) {
                flight[0].cancel();
                onImpact.accept(victim != null ? victim.center() : at[0], victim);
            }
        }).build(), from);
    }

    /** Leuchtende Klinge neben der Waffenhand; hält das eigene Fadenkreuz frei. */
    static void blade(Cast cast, EffectCanvas c, ParticleSpec edge, ParticleSpec spark, int frame) {
        Vec3 ahead = cast.heading();
        Vec3 right = ahead.cross(Vec3.UP);
        Vec3 hand = cast.player.position().add(right.scale(0.48)).add(ahead.scale(0.25)).add(0, 0.85, 0);
        Vec3 tip = hand.add(ahead.scale(0.75)).add(right.scale(0.15)).add(0, 0.75, 0);
        c.particlesAt(edge, Shapes.line(hand, tip, 6));
        if (frame % 3 == 0) {
            c.particleAt(spark, hand.lerp(tip, c.random().nextDouble()));
        }
    }

    /** Halbkreisförmige Schnittspur vor {@code center}, quer zu {@code dir}. */
    static void slash(Cast cast, Vec3 center, Vec3 dir, double size, double tilt, ParticleSpec edge) {
        Vec3 flat = new Vec3(dir.x(), 0, dir.z());
        Vec3 ahead = flat.length() < 0.05 ? cast.heading() : flat.normalize();
        Vec3 side = ahead.cross(Vec3.UP);
        cast.play(Power.timeline().during(0, 4, (c, p, f) -> {
            for (int i = 0; i < 9; i++) {
                double a = -1.3 + 2.6 * (f + i / 9.0) / 4;
                Vec3 v = side.scale(Math.sin(a) * size).add(ahead.scale((Math.cos(a) - 0.6) * size))
                        .add(0, Math.sin(a) * size * tilt, 0);
                c.particleAt(edge, center.add(v));
            }
            if (f == 1) {
                c.particleAt(Power.p("sweep_attack"), center);
            }
        }).build(), center);
    }

    /** Zielkreis, der am Gegner klebt – beide Seiten sehen, wer gejagt wird. */
    static void mark(Cast cast, LivingHandle target, int ticks, ParticleSpec dust) {
        cast.play(Power.timeline().during(0, ticks, (c, p, f) -> {
            if (f % 2 == 0 && target.isAlive()) {
                List<Vec3> ring = Shapes.star(0.75, 3, 1, 3, f * 0.2);
                c.particles(dust, Shapes.offset(ring, Power.up(target.height() + 0.45)));
                c.particles(dust, Shapes.offset(Shapes.ring(0.8, 6, -f * 0.25), Power.up(0.1)));
            }
        }).build(), target::position);
    }
}
