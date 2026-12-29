package de.xmassmp.power;

import de.xmassmp.effect.DisplayHandle;
import de.xmassmp.effect.DisplaySpec;
import de.xmassmp.effect.DisplayTransform;
import de.xmassmp.effect.Easing;
import de.xmassmp.effect.EffectCanvas;
import de.xmassmp.effect.EffectHandle;
import de.xmassmp.effect.EffectTimeline;
import de.xmassmp.effect.ParticleSpec;
import de.xmassmp.effect.Shapes;
import de.xmassmp.platform.CombatHost;
import de.xmassmp.platform.LivingHandle;
import de.xmassmp.util.Rgb;
import de.xmassmp.util.Vec3;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Schatten: Assassine – Position, Täuschung, Entzug. */
final class ShadowPowers {

    /** Element-Name der Schattendomäne; dort gilt es für den Schattenmantel als dunkel. */
    static final String DARK_ZONE = "dark";

    private static final Rgb VIOLET = Rgb.hex("#8E3BFF");
    private static final Rgb ABYSS = Rgb.hex("#2A0B4F");
    private static final Rgb PALE = Rgb.hex("#D9B8FF");
    private static final Rgb SOUL = Rgb.hex("#4FE0E6");

    private ShadowPowers() {
    }

    static List<Power> create(PowerRuntime runtime) {
        return List.of(new ShadowStep(runtime), new SoulChains(runtime), new Nightfall(runtime));
    }

    /** Ziel eines Schattenschritts; {@code target} ist {@code null} beim Sprung ins Leere. */
    private record Step(Vec3 position, LivingHandle target) {
    }

    /** Hinter das Ziel im Fadenkreuz, sonst bis vor den angepeilten Block. {@code null} = kein Platz. */
    private static Step destination(Cast cast, double targetRange, double blockRange) {
        LivingHandle target = targetRange <= 0 ? null : cast.lookTarget(targetRange);
        if (target != null) {
            Vec3 d = target.position().subtract(cast.player.position());
            Vec3 dir = Math.hypot(d.x(), d.z()) < 0.1 ? cast.heading() : new Vec3(d.x(), 0, d.z()).normalize();
            for (double angle : new double[]{0, 0.7, -0.7, 1.4, -1.4, Math.PI}) {
                Vec3 spot = stand(cast, target.position().add(dir.rotateY(angle).scale(1.7)));
                if (spot != null && cast.host.clearPath(cast.world, spot.add(0, 1.4, 0), target.center())) {
                    return new Step(spot, target);
                }
            }
        }
        if (blockRange <= 0) {
            return null;
        }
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

    // ------------------------------------------------------------------ Primär

    /** Sprung hinter das Ziel; am Start bleibt ein Trugbild, das bei Berührung explodiert. */
    private static final class ShadowStep extends Power {
        private static final int DECOY_TICKS = 60;

        ShadowStep(PowerRuntime runtime) {
            super(runtime, "shadow.shadow_step", 1);
        }

        @Override
        String problem(Cast cast) {
            if (runtime.isRooted(cast.self)) {
                return ROOTED;
            }
            return destination(cast, cast.number("targetRange"), cast.number("blockRange")) == null
                    ? "§7Dort ist kein Platz für einen Schattenschritt." : null;
        }

        @Override
        void cast(Cast cast) {
            Step step = destination(cast, cast.number("targetRange"), cast.number("blockRange"));
            if (step == null) {
                return;
            }
            Vec3 dir = cast.heading();
            decoy(cast, cast.origin, dir);
            jump(cast, step);
            int ambush = cast.seconds("ambushSeconds");
            runtime.ambush(cast.player.uuid(), ambush, cast.context.scaledDamage(cast.number("ambushBonusHearts")), target ->
                    cast.runtime.effects.play(timeline().sound(0, snd("entity.player.attack.crit", 1.2, 0.6,
                                    "entity.phantom.bite", 1.2, 0.7, "block.sculk_catalyst.bloom", 1, 1.4))
                            .during(0, 5, Easing.EASE_OUT, (c, p, f) -> {
                                // Zwei gekreuzte Klingenspuren
                                for (int s = -1; s <= 1; s += 2) {
                                    Vec3 a = dir.cross(Vec3.UP).scale(1.2 * s).add(0, 0.9, 0);
                                    c.particles(ParticleSpec.transition(PALE, VIOLET, 1.3f), Shapes.line(a, a.scale(-1).lerp(a, 1 - p), 14));
                                }
                                c.particle(p("sculk_soul", 3, 0.3, 0.03), Vec3.ZERO);
                            }).build(), cast.world, target.center()));
            // Kreisende Klingen zeigen, dass der Hinterhalt bereit ist.
            cast.play(timeline().during(0, ambush, (c, p, f) -> {
                if (runtime.hasAmbush(cast.player.uuid())) {
                    c.particles(ParticleSpec.dust(VIOLET, 0.8f), Shapes.offset(Shapes.ring(0.75, 3, f * 0.45), up(1)));
                }
            }).build(), cast.player::position);
        }

        private void decoy(Cast cast, Vec3 at, Vec3 dir) {
            EffectHandle[] handle = new EffectHandle[1];
            handle[0] = cast.play(timeline().during(0, DECOY_TICKS, (c, p, f) -> {
                if (f % 3 == 0) {
                    c.particles(ParticleSpec.transition(VIOLET, ABYSS, 0.9f), Shapes.orient(Shapes.silhouette(), dir));
                    c.particle(p("smoke", 2, 0.2, 0.01), up(1));
                }
                boolean touched = f > 8 && !cast.foes(at.add(0, 0.9, 0), 1.6).isEmpty();
                if (touched || f == DECOY_TICKS - 1) {
                    handle[0].cancel();
                    pop(cast, at);
                }
            }).build(), at);
        }

        private void pop(Cast cast, Vec3 at) {
            double radius = cast.radius("decoyRadius");
            for (LivingHandle target : cast.foes(at.add(0, 0.9, 0), radius)) {
                cast.hurt(target, cast.number("decoyDamageHearts"));
                cast.slow(target, 40, 1);
            }
            cast.play(timeline().sound(0, snd("entity.illusioner.mirror_move", 1.4, 0.7, "entity.generic.explode", 0.5, 1.5,
                    "entity.vex.death", 0.8, 0.6)).during(0, 7, Easing.EASE_OUT, (c, p, f) -> {
                        if (f == 0) {
                            c.particle(p("squid_ink", 30, 0.3, 0.12), up(1));
                            c.particle(p("sculk_soul", 6, 0.3, 0.04), up(1));
                        }
                        c.particles(ParticleSpec.transition(PALE, ABYSS, 1.5f), Shapes.offset(Shapes.sphere(0.3 + radius * p, 40), up(0.9)));
                    }).build(), at);
        }
    }

    // ------------------------------------------------------------------ Sekundär

    /** Kettet Gegner an einen Seelenanker: Bleiben entzieht Leben, Losreißen schadet einmalig. */
    private static final class SoulChains extends Power {
        SoulChains(PowerRuntime runtime) {
            super(runtime, "shadow.soul_ban", 2);
        }

        @Override
        void cast(Cast cast) {
            double radius = cast.radius("radius");
            Vec3 center = cast.origin;
            Vec3 anchor = center.add(0, 1.6, 0);
            Map<UUID, LivingHandle> chained = new LinkedHashMap<>();
            int chainTicks = Math.max(20, cast.scaledSeconds("chainSeconds"));
            EffectHandle[] chains = new EffectHandle[1];

            EffectTimeline.Builder t = timeline().sound(0, snd("entity.warden.sonic_charge", 0.8, 1.6, "block.sculk_shrieker.shriek", 0.6, 0.7,
                    "block.chain.place@4", 1.5, 0.5, "entity.vex.charge@4", 1, 0.5));
            wave(t, 0, 10, cast, center, radius, 4, (c, r) -> {
                c.particlesAt(ParticleSpec.transition(VIOLET, ABYSS, 1.6f), cast.ground.drape(center, Shapes.ring(r, around(r, 0.35), r)));
                c.particlesAt(p("soul_fire_flame").speed(0.01), cast.ground.drape(center, Shapes.star(r, 5, 2, 7, r * 0.2)));
            }, target -> {
                cast.hurt(target, cast.number("damageHearts"));
                target.addEffect("minecraft:darkness", cast.scaledSeconds("darknessSeconds"), 0, false);
                if (target.isAlive()) {
                    chained.put(target.uuid(), target);
                }
            });
            cast.play(t.build(), center);

            chains[0] = cast.play(timeline().during(0, 10 + chainTicks, (c, p, f) -> {
                if (f == 0) {
                    c.displayAt(DisplaySpec.item("minecraft:soul_lantern").scale(1.1).fullBright().glow(VIOLET), anchor);
                }
                if (f > 10 && chained.isEmpty()) {
                    chains[0].cancel();
                    return;
                }
                c.particlesAt(ParticleSpec.dust(SOUL, 0.8f), Shapes.offset(Shapes.orbit(0.7, 6, f * 0.25, 0.6, f * 0.1), anchor));
                if (f % 4 == 0) {
                    // Diese Grenze muss man überschreiten, um sich loszureißen.
                    c.particlesAt(ParticleSpec.dust(VIOLET, 1f), cast.ground.drape(center, Shapes.ring(radius + 1, around(radius, 0.8), f * 0.03)));
                }
                for (LivingHandle target : List.copyOf(chained.values())) {
                    pull(cast, c, anchor, center, radius, target, chained, f);
                }
                if (f == 9 + chainTicks) {
                    c.sound(snd("block.chain.break", 1.4, 0.8));
                }
            }).build(), center);
        }

        private void pull(Cast cast, EffectCanvas c, Vec3 anchor, Vec3 center, double radius, LivingHandle target,
                          Map<UUID, LivingHandle> chained, int f) {
            if (!target.isAlive() || !target.world().equals(cast.world)) {
                chained.remove(target.uuid());
                return;
            }
            Vec3 end = target.center();
            double length = end.subtract(anchor).length();
            if (horizontal(target, center) > radius + 1) {
                chained.remove(target.uuid());
                cast.hurt(target, cast.number("snapDamageHearts"));
                c.soundAt(snd("block.chain.break", 2, 0.6, "entity.vex.hurt", 1.2, 0.6), end);
                c.particlesAt(p("sculk_soul", 1, 0.1, 0.05), Shapes.line(anchor, end, 14));
                c.particleAt(p("crit", 20, 0.3, 0.4), end);
                return;
            }
            if (f % 2 == 0) {
                int links = Math.max(6, (int) (length * 3));
                for (int i = 0; i <= links; i++) {
                    double t = (double) i / links;
                    // Durchhängende Kette mit wechselnden Gliedern; ein heller Puls läuft zum Anker.
                    Vec3 at = anchor.lerp(end, t).add(0, -Math.sin(Math.PI * t) * Math.max(0.1, 1.2 - length * 0.1), 0);
                    boolean pulse = Math.abs(1 - t - (f % 20) / 20.0) < 0.06;
                    c.particleAt(pulse ? ParticleSpec.dust(SOUL, 1.4f) : ParticleSpec.dust(i % 2 == 0 ? VIOLET : ABYSS, 0.8f), at);
                }
            }
            if (f >= 20 && f % 20 == 10) {
                double hearts = cast.number("drainHeartsPerSecond");
                if (cast.hurt(target, hearts)) {
                    cast.self.heal(cast.context.scaledDamage(hearts * 2) * cast.number("drainHealFactor"));
                    c.particleAt(p("damage_indicator", 2, 0.2, 0.05), end);
                    for (int i = 0; i < 4; i++) {
                        c.particleAt(ParticleSpec.trail(SOUL, cast.self.center(), 14).spread(0.2), end);
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ Ultimate

    /** Schattendomäne: unsichtbar, drei freie Schattenschritte, Seelenmale, die am Ende explodieren. */
    private static final class Nightfall extends Power {
        private static final int CHARGE = 30;

        Nightfall(PowerRuntime runtime) {
            super(runtime, "shadow.nightfall", 3);
        }

        @Override
        void cast(Cast cast) {
            double radius = cast.radius("radius");
            int duration = Math.max(40, cast.scaledSeconds("durationSeconds"));
            Vec3 center = cast.origin;
            Map<UUID, Integer> marks = new LinkedHashMap<>();
            Map<UUID, LivingHandle> marked = new LinkedHashMap<>();
            DisplayHandle[] moon = new DisplayHandle[1];
            cast.interruptibleFor(CHARGE);

            EffectTimeline.Builder t = timeline()
                    .sound(0, snd("entity.warden.nearby_closest", 2, 0.6, "block.beacon.deactivate", 2, 0.5, "ambient.cave@8", 1.5, 0.6,
                            "entity.warden.heartbeat@14", 2, 0.8, "entity.warden.heartbeat@22", 2, 1))
                    .sound(CHARGE, snd("entity.wither.shoot", 1, 0.5, "entity.enderman.stare", 0.8, 0.6, "block.end_portal.spawn", 0.5, 1.4));
            t.during(0, CHARGE + duration, (c, p, f) -> {
                double grow = Easing.EASE_OUT.apply(Math.min(1, (f + 1.0) / CHARGE));
                if (f == 0) {
                    moon[0] = c.display(DisplaySpec.block("minecraft:crying_obsidian").scale(0.1).fullBright().glow(VIOLET), up(radius * 0.8));
                }
                if (f % 4 == 2) {
                    moon[0].transform(DisplayTransform.scaled(1.8 * grow).withRotation(f * 4, f * 3, 20), 4);
                }
                if (f % 3 == 0) {
                    List<Vec3> dome = Shapes.dome(radius * grow, 110, f * 0.03);
                    c.particles(ParticleSpec.transition(VIOLET, ABYSS, 2.2f).visibleFromAfar(), dome);
                    Sigils.draw(c, cast.ground, cast.crystal, center, radius, f * 0.012, grow);
                }
                // Tränen aus dem schwarzen Mond
                c.particle(p("falling_obsidian_tear", 2, 0.7, 0), up(radius * 0.8 - 0.8));
                c.particle(p("witch", 3, radius * 0.4, 0), up(2));
                if (f < CHARGE) {
                    for (Vec3 v : Shapes.ring(radius * 1.2, 5, f * 0.5)) {
                        c.particleAt(ParticleSpec.trail(VIOLET, center.add(0, radius * 0.8, 0), 18), cast.ground.snap(center.add(v)));
                    }
                } else if (f % 25 == 0) {
                    c.sound(snd("entity.warden.heartbeat", 2, 0.7));
                }
            });
            t.at(CHARGE, c -> {
                cast.self.addEffect("minecraft:invisibility", duration, 0, false);
                cast.onEnd(() -> cast.self.removeEffect("minecraft:invisibility"));
                runtime.addZone(DARK_ZONE, cast.world, center, radius, duration);
                c.particleAt(p("squid_ink", 40, 0.4, 0.1), cast.player.position().add(0, 1, 0));
                cast.recast(duration, (int) cast.number("freeSteps"), () -> freeStep(cast, center, radius, marks, marked));
                runtime.hud.flash(cast.player, "§5Ultimate-Taste: freier Schattenschritt zum Ziel im Blick");
            });
            t.during(CHARGE, duration, (c, p, f) -> {
                if (f % 20 == 0) {
                    for (LivingHandle target : cast.foesInCircle(center, radius, radius)) {
                        target.addEffect("minecraft:darkness", 50, 0, false);
                    }
                }
                marked.values().forEach(target -> {
                    int count = marks.get(target.uuid());
                    for (int i = 0; i < count; i++) {
                        double a = f * 0.16 + i * 2 * Math.PI / count;
                        Vec3 at = target.position().add(Math.cos(a) * 0.6, target.height() + 0.5, Math.sin(a) * 0.6);
                        c.particleAt(p("soul_fire_flame"), at);
                        c.particleAt(ParticleSpec.dust(PALE, 0.9f), at);
                    }
                });
            });
            t.at(CHARGE + duration, c -> collapse(cast, c, center, radius, marks, marked, moon[0]));
            cast.play(t.build(), center);
        }

        private boolean freeStep(Cast cast, Vec3 center, double radius, Map<UUID, Integer> marks, Map<UUID, LivingHandle> marked) {
            Step step = runtime.isRooted(cast.self) ? null : destination(cast, radius * 2, 0);
            if (step == null || horizontal(step.target(), center) > radius + 1) {
                runtime.hud.flash(cast.player, "§7Kein Gegner der Domäne im Blick.");
                return false;
            }
            jump(cast, step);
            LivingHandle target = step.target();
            marked.put(target.uuid(), target);
            int count = Math.min((int) cast.number("maxMarks"), marks.getOrDefault(target.uuid(), 0) + 1);
            marks.put(target.uuid(), count);
            cast.play(timeline().sound(0, snd("block.sculk_catalyst.bloom", 1.4, 0.8 + count * 0.2, "entity.vex.charge", 0.8, 1.2))
                    .during(0, 10, Easing.EASE_OUT, (c, p, f) -> c.particles(ParticleSpec.transition(PALE, VIOLET, 1.2f),
                            Shapes.offset(Shapes.star(1.6 * (1 - p) + 0.2, 5, 2, 5, f * 0.2), up(0.2)))).build(), target::position);
            return true;
        }

        private void collapse(Cast cast, EffectCanvas canvas, Vec3 center, double radius, Map<UUID, Integer> marks,
                              Map<UUID, LivingHandle> marked, DisplayHandle moon) {
            moon.remove();
            cast.play(timeline().sound(0, snd("entity.warden.sonic_boom", 1.6, 0.7, "block.end_portal.spawn", 0.6, 0.7,
                    "entity.generic.explode@8", 1.2, 0.6)).during(0, 9, Easing.EASE_IN, (c, p, f) ->
                            c.particles(ParticleSpec.transition(ABYSS, VIOLET, 2.4f).visibleFromAfar(), Shapes.dome(radius * (1 - p) + 0.3, 90, f * 0.2)))
                    .at(9, c -> {
                        c.particle(ParticleSpec.flash(VIOLET).visibleFromAfar(), up(1));
                        c.particle(p("reverse_portal", 120, 0.5, 0.5), up(1.2));
                    }).build(), center);
            Set<UUID> done = new HashSet<>();
            marked.values().forEach(target -> {
                if (target.isAlive() && target.world().equals(cast.world) && done.add(target.uuid())) {
                    // Alle Male zünden als ein Treffer, sonst würde die Unverwundbarkeit sie schlucken.
                    cast.hurt(target, cast.number("markDamageHearts") * marks.get(target.uuid()));
                    canvas.soundAt(snd("entity.wither.break_block", 0.8, 1.3, "entity.vex.death", 1.4, 0.5), target.position());
                    canvas.particleAt(p("sculk_soul", 14, 0.4, 0.06), target.center());
                    canvas.particlesAt(ParticleSpec.transition(PALE, VIOLET, 1.8f), Shapes.offset(Shapes.sphere(1.3, 50), target.center()));
                }
            });
        }
    }
}
