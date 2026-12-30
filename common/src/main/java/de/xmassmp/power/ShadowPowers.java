package de.xmassmp.power;

import de.xmassmp.effect.Easing;
import de.xmassmp.effect.EffectCanvas;
import de.xmassmp.effect.EffectHandle;
import de.xmassmp.effect.ParticleSpec;
import de.xmassmp.effect.Shapes;
import de.xmassmp.platform.CombatHost;
import de.xmassmp.platform.LivingHandle;
import de.xmassmp.util.Rgb;
import de.xmassmp.util.Vec3;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Schatten: Flanken, Lebensraub, Hinrichtung. */
final class ShadowPowers {

    private static final Rgb VIOLET = Rgb.hex("#8E3BFF");
    private static final Rgb ABYSS = Rgb.hex("#2A0B4F");
    private static final Rgb PALE = Rgb.hex("#D9B8FF");
    private static final Rgb SOUL = Rgb.hex("#4FE0E6");
    private static final ParticleSpec CLAW = ParticleSpec.transition(PALE, VIOLET, 1.3f);

    private ShadowPowers() {
    }

    static List<Power> create(PowerRuntime runtime) {
        return List.of(new ShadowStep(runtime), new SoulChains(runtime), new Nightmare(runtime));
    }

    /** Ziel eines Schattenschritts; {@code target} ist {@code null} beim Sprung ins Leere. */
    private record Step(Vec3 position, LivingHandle target) {
    }

    /** Bis vor den angepeilten Block. {@code null} = kein Platz. */
    private static Step ahead(Cast cast, double blockRange) {
        Vec3 eye = cast.player.eyePosition();
        Vec3 look = cast.player.lookDirection();
        CombatHost.BlockHit hit = cast.host.raycast(cast.world, eye, look, blockRange);
        double reach = hit.point().subtract(eye).length();
        for (double back = hit.hit() ? 0.6 : 0; back < reach; back += 0.8) {
            Vec3 spot = stand(cast, eye.add(look.scale(reach - back)));
            if (spot != null) {
                return new Step(spot, null);
            }
        }
        return null;
    }

    /** Freier Platz hinter dem Ziel, notfalls daneben; {@code null}, wenn alles verstellt ist. */
    private static Step behind(Cast cast, LivingHandle target) {
        Vec3 d = target.position().subtract(cast.player.position());
        Vec3 dir = Math.hypot(d.x(), d.z()) < 0.1 ? cast.heading() : new Vec3(d.x(), 0, d.z()).normalize();
        for (double angle : new double[]{0, 0.7, -0.7, 1.4, -1.4, Math.PI}) {
            Vec3 spot = stand(cast, target.position().add(dir.rotateY(angle).scale(1.7)));
            if (spot != null && cast.host.clearPath(cast.world, spot.add(0, 1.4, 0), target.center())) {
                return new Step(spot, target);
            }
        }
        return null;
    }

    private static Vec3 stand(Cast cast, Vec3 near) {
        double y = cast.host.groundY(cast.world, near, 1, 3);
        Vec3 spot = new Vec3(near.x(), Double.isNaN(y) ? near.y() : y, near.z());
        return cast.host.canStand(cast.world, spot) && !cast.isProtected(spot) ? spot : null;
    }

    /** Teleport mit Tintenwirbel an beiden Enden und einem Riss dazwischen. */
    private static void jump(Cast cast, Step step) {
        Vec3 from = cast.player.position();
        Vec3 to = step.position();
        cast.self.teleport(to, step.target() == null ? null : step.target().center());
        cast.self.resetFall();
        cast.play(Power.timeline().sound(0, Power.snd("entity.enderman.teleport", 0.9, 0.6, "entity.warden.heartbeat", 1, 1.4,
                "block.sculk_shrieker.shriek", 0.25, 1.8)).during(0, 8, Easing.EASE_OUT, (c, p, f) -> {
                    if (f == 0) {
                        Vec3 up = Power.up(1);
                        c.particlesAt(Power.p("squid_ink").speed(0.01), Shapes.line(from.add(up), to.add(up), 12));
                        c.particlesAt(ParticleSpec.transition(VIOLET, ABYSS, 1.4f), Shapes.wave(from.add(up), to.add(up), 0.4, 3, 50, 0));
                        c.particleAt(Power.p("squid_ink", 16, 0.3, 0.05), from.add(up));
                        c.particleAt(Power.p("reverse_portal", 50, 0.4, 0.08), to.add(up));
                    }
                    c.particles(ParticleSpec.transition(PALE, VIOLET, 1.1f), Shapes.spiral(1.2 * (1 - p) + 0.2, 2, 2, 20, f * 0.6));
                    c.particles(ParticleSpec.dust(ABYSS, 1.5f), Shapes.ring(0.3 + 1.1 * p, 18, 0));
                }).build(), to);
    }

    /** Schattenhafte Kopie des Anwenders, die {@code foe} von {@code angle} aus schlägt. */
    private static void phantom(Cast cast, LivingHandle foe, double angle, int delay, double hearts) {
        Vec3 offset = new Vec3(Math.cos(angle) * 1.5, 0, Math.sin(angle) * 1.5);
        cast.play(Power.timeline().during(0, delay + 4, (c, p, f) -> {
            if (f % 2 == 0) {
                c.particles(ParticleSpec.transition(VIOLET, ABYSS, 0.9f), Shapes.offset(
                        Shapes.orient(Shapes.silhouette(), offset.scale(-1).normalize()), offset));
            }
        }).at(delay, c -> {
            if (cast.reachable(foe)) {
                cast.hurt(foe, hearts);
                Hunt.slash(cast, foe.center(), offset.scale(-1), 1.5, angle > Math.PI ? 0.8 : -0.8, CLAW);
                c.soundAt(Power.snd("entity.phantom.bite", 1, 0.8, "entity.player.attack.crit", 0.8, 0.7), foe.center());
            }
        }).build(), foe::position);
    }

    // ------------------------------------------------------------------ Primär

    /** Dreimal hinter den Gegner; der dritte Sprung ist eine Hinrichtung mit Phantomen von allen Seiten. */
    private static final class ShadowStep extends Power {
        ShadowStep(PowerRuntime runtime) {
            super(runtime, "shadow.shadow_step", 1);
        }

        @Override
        String problem(Cast cast) {
            if (runtime.isRooted(cast.self)) {
                return ROOTED;
            }
            return target(cast) == null ? "§7Dort ist kein Platz für einen Schattenschritt." : null;
        }

        private static Step target(Cast cast) {
            LivingHandle prey = cast.prey(cast.number("range"));
            Step behind = prey == null ? null : behind(cast, prey);
            return behind != null ? behind : ahead(cast, cast.number("blockRange"));
        }

        @Override
        void cast(Cast cast) {
            Step step = target(cast);
            if (step == null) {
                return;
            }
            jump(cast, step);
            LivingHandle foe = step.target();
            if (foe == null) {
                return;
            }
            Hunt.mark(cast, foe, 24, ParticleSpec.dust(VIOLET, 1f));
            if (!cast.isFinisher()) {
                cast.hurt(foe, cast.comboDamage());
                Hunt.slash(cast, foe.center(), foe.center().subtract(cast.self.center()), 1.6, cast.context.step() % 2 == 0 ? 0.8 : -0.8, CLAW);
                cast.play(timeline().sound(0, snd("entity.player.attack.crit", 1.2, 0.6, "entity.phantom.bite", 1, 0.9))
                        .at(0, c -> c.particle(p("sculk_soul", 3, 0.2, 0.03), Vec3.ZERO)).build(), foe.center());
                return;
            }
            boolean execute = foe.healthFraction() <= cast.number("executeBelow");
            double each = cast.comboDamage() / 3;
            cast.hurt(foe, each);
            phantom(cast, foe, 1, 4, each);
            phantom(cast, foe, 4, 8, each + (execute ? cast.number("executeBonusHearts") : 0));
            cast.play(timeline().sound(0, snd("entity.warden.sonic_charge", 0.8, 1.9))
                    .sound(8, snd(execute ? "entity.warden.sonic_boom" : "entity.vex.hurt", 0.7, 1.4, "entity.wither.hurt", 0.6, 1.5))
                    .during(8, 6, Easing.EASE_OUT, (c, p, f) -> {
                        c.particles(ParticleSpec.transition(PALE, ABYSS, 1.5f), Shapes.sphere(0.3 + 1.8 * p, 30));
                        if (f == 0) {
                            c.particle(p("squid_ink", 24, 0.3, 0.12), Vec3.ZERO);
                            c.particle(p("sculk_soul", execute ? 12 : 4, 0.3, 0.05), Vec3.ZERO);
                        }
                    }).build(), foe::center);
        }
    }

    // ------------------------------------------------------------------ Sekundär

    /** Seelenketten vom Anwender zu seinen Opfern: sie wandern mit, saugen Leben und reißen auf Druck heran. */
    private static final class SoulChains extends Power {
        SoulChains(PowerRuntime runtime) {
            super(runtime, "shadow.soul_ban", 2);
        }

        @Override
        String problem(Cast cast) {
            return cast.prey(cast.number("range")) == null ? "§7Kein Gegner in Reichweite." : null;
        }

        @Override
        void cast(Cast cast) {
            LivingHandle first = cast.prey(cast.number("range"));
            Map<UUID, LivingHandle> chained = new LinkedHashMap<>();
            if (first != null) {
                chained.put(first.uuid(), first);
            }
            int most = (int) cast.number("maxTargets");
            for (LivingHandle foe : cast.foes(cast.self.center(), cast.number("range") * 0.6)) {
                if (chained.size() < most) {
                    chained.putIfAbsent(foe.uuid(), foe);
                }
            }
            chained.values().forEach(foe -> {
                cast.hurt(foe, cast.number("damageHearts"));
                foe.addEffect("minecraft:darkness", 40, 0, false);
            });
            int duration = Math.max(20, cast.scaledSeconds("durationSeconds"));
            double leash = cast.number("leashLength");
            runtime.arm(cast, new PowerRuntime.Weapon(cast.number("bonusHearts"), (foe, count) -> {
                cast.self.heal(cast.number("bonusHearts"));
                Hunt.slash(cast, foe.center(), cast.player.lookDirection(), 1.4, count % 2 == 0 ? 0.8 : -0.8, CLAW);
            }));

            EffectHandle[] chains = new EffectHandle[1];
            chains[0] = cast.play(timeline().sound(0, snd("entity.warden.sonic_charge", 0.8, 1.6, "block.sculk_shrieker.shriek", 0.6, 0.7,
                    "block.chain.place@3", 1.5, 0.5)).during(0, duration, (c, p, f) -> {
                        chained.values().removeIf(foe -> !cast.reachable(foe)
                                || foe.center().subtract(cast.self.center()).length() > leash * 2.2);
                        if (chained.isEmpty()) {
                            chains[0].cancel();
                            c.sound(snd("block.chain.break", 1.4, 0.8));
                            return;
                        }
                        Vec3 hand = cast.player.position().add(0, 1, 0);
                        for (LivingHandle foe : chained.values()) {
                            Vec3 to = hand.subtract(foe.center());
                            if (to.length() > leash) {
                                foe.push(to.normalize().scale(Math.min(0.22, 0.06 + (to.length() - leash) * 0.04)));
                            }
                            if (f % 2 == 0) {
                                chain(c, hand, foe.center(), f);
                            }
                            if (f % 20 == 10) {
                                double drain = cast.number("drainHeartsPerSecond");
                                if (cast.hurt(foe, drain)) {
                                    cast.self.heal(cast.context.scaledDamage(drain * 2) * cast.number("drainHealFactor"));
                                }
                                c.particleAt(ParticleSpec.trail(SOUL, hand, 12).count(5).spread(0.3), foe.center());
                                c.soundAt(snd("particle.soul_escape", 1.6, 0.8), foe.center());
                            }
                        }
                        if (f % 3 == 0) {
                            Hunt.blade(cast, c, ParticleSpec.dust(VIOLET, 0.8f), p("soul_fire_flame"), f);
                        }
                    }).build(), cast.player::position);

            cast.recast(duration, 1, () -> {
                if (chained.isEmpty()) {
                    return true;
                }
                chains[0].cancel();
                runtime.disarm(cast);
                List.copyOf(chained.values()).forEach(foe -> yank(cast, foe));
                return true;
            });
        }

        private static void chain(EffectCanvas c, Vec3 hand, Vec3 end, int f) {
            double length = end.subtract(hand).length();
            int links = Math.max(5, (int) (length * 2.5));
            for (int i = 1; i <= links; i++) {
                double t = (double) i / links;
                // Ein heller Puls läuft vom Opfer zum Anwender.
                boolean pulse = Math.abs(1 - t - f % 20 / 20.0) < 0.07;
                Vec3 at = hand.lerp(end, t).add(0, -Math.sin(Math.PI * t) * Math.max(0.1, 0.9 - length * 0.08), 0);
                c.particleAt(pulse ? ParticleSpec.dust(SOUL, 1.4f) : ParticleSpec.dust(i % 2 == 0 ? VIOLET : ABYSS, 0.8f), at);
            }
        }

        private void yank(Cast cast, LivingHandle foe) {
            Vec3 to = cast.self.center().subtract(foe.center());
            if (to.length() > 1.5) {
                foe.setVelocity(to.normalize().scale(Math.min(1.5, 0.35 + to.length() * 0.14)).add(0, 0.25, 0));
            }
            cast.hurt(foe, cast.number("yankDamageHearts"));
            cast.slow(foe, 30, 2);
            cast.play(timeline().sound(0, snd("block.chain.break", 2, 0.6, "entity.vex.hurt", 1.2, 0.6, "entity.fishing_bobber.retrieve", 1.4, 0.5))
                    .during(0, 6, (c, p, f) -> {
                        c.particle(p("sculk_soul", 2, 0.2, 0.03), Vec3.ZERO);
                        c.particles(CLAW, Shapes.ring(1.2 * (1 - p) + 0.3, 12, f * 0.6));
                    }).build(), foe::center);
        }
    }

    // ------------------------------------------------------------------ Ultimate

    /** Albtraum: Schattenbestie, deren Treffer ein Phantom wiederholt; sie saugt Leben und richtet Schwache hin. */
    private static final class Nightmare extends FormPower {
        Nightmare(PowerRuntime runtime) {
            super(runtime, "shadow.nightfall");
        }

        @Override
        void gather(Cast cast, EffectCanvas c, double p, int f) {
            if (f == 0) {
                c.sound(snd("entity.warden.heartbeat", 2, 0.6, "entity.warden.heartbeat@10", 2, 0.8, "ambient.cave", 1, 0.6));
            }
            c.particles(ParticleSpec.transition(VIOLET, ABYSS, 1.6f), Shapes.offset(Shapes.spiral(2 - 1.5 * p, 2.2, 3, 26, -f * 0.5), up(0)));
            c.particle(p("squid_ink", 3, 0.4, 0.02), up(0.8));
        }

        @Override
        void transform(Body body) {
            Cast cast = body.cast;
            cast.play(timeline().sound(0, snd("entity.warden.roar", 1.2, 1.4, "entity.wither.spawn", 0.4, 1.7)).during(0, 9, Easing.EASE_OUT, (c, p, f) -> {
                if (f == 0) {
                    c.particle(p("squid_ink", 60, 0.5, 0.2), up(1));
                }
                c.particles(ParticleSpec.transition(PALE, ABYSS, 2f).visibleFromAfar(), Shapes.offset(Shapes.sphere(0.4 + 4 * p, 50), up(1)));
            }).build(), cast.player.position());
            for (LivingHandle foe : cast.foes(cast.self.center(), cast.radius("finaleRadius"))) {
                foe.addEffect("minecraft:darkness", 80, 0, false);
            }
        }

        @Override
        List<Boost> boosts() {
            return List.of(new Boost("minecraft:movement_speed", 0.3, true), new Boost("minecraft:attack_damage", 0.25, true),
                    new Boost("minecraft:sneaking_speed", 0.7, false), new Boost("minecraft:step_height", 0.6, false));
        }

        @Override
        void live(Body body, EffectCanvas c, int f) {
            Cast cast = body.cast;
            Vec3 heading = cast.heading();
            if (f % 2 == 0) {
                c.particle(p("smoke", 4, 0.3, 0.01), up(0.9));
                c.particle(p("squid_ink", 1, 0.25, 0.01), up(0.4));
            }
            if (f % 4 == 0) {
                // Rauchschwingen und glühende Augen
                c.particles(ParticleSpec.transition(VIOLET, ABYSS, 1.2f), Shapes.orient(Shapes.offset(
                        Shapes.wings(1.5, -0.4 + 0.3 * Math.sin(f * 0.2), 6), up(1.3)), heading));
                for (int s = -1; s <= 1; s += 2) {
                    c.particleAt(ParticleSpec.dust(SOUL, 0.6f), beside(cast, 0.13 * s, 0.35, 1.7));
                }
                Hunt.blade(cast, c, CLAW, p("soul_fire_flame"), f);
            }
            if (f % 30 == 0) {
                c.sound(snd("entity.warden.heartbeat", 1.6, 1));
            }
        }

        @Override
        void strike(Body body, LivingHandle target, int count) {
            Cast cast = body.cast;
            cast.self.heal(cast.number("healHeartsPerHit") * 2);
            phantom(cast, target, count * 2.1 % (2 * Math.PI), 6, cast.number("phantomDamageHearts"));
            if (target.healthFraction() <= cast.number("executeBelow")) {
                cast.hurt(target, cast.number("executeBonusHearts"));
                cast.play(timeline().sound(0, snd("entity.warden.sonic_boom", 0.5, 1.6))
                        .at(0, c -> c.particle(p("sculk_soul", 10, 0.3, 0.06), Vec3.ZERO)).build(), target.center());
            }
        }

        @Override
        void finale(Body body) {
            Cast cast = body.cast;
            cast.play(timeline().sound(0, snd("entity.warden.sonic_charge", 1.4, 1.2, "entity.vex.charge", 1.4, 0.6)).build(), cast.player::position);
            for (LivingHandle foe : cast.foes(cast.self.center(), cast.radius("finaleRadius"))) {
                for (int i = 0; i < 3; i++) {
                    phantom(cast, foe, 0.5 + i * 2.1, 5 + i * 4, cast.number("finaleDamageHearts") / 3);
                }
            }
        }
    }
}
