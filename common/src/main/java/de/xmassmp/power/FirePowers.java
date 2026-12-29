package de.xmassmp.power;

import de.xmassmp.effect.DisplayHandle;
import de.xmassmp.effect.DisplaySpec;
import de.xmassmp.effect.DisplayTransform;
import de.xmassmp.effect.Easing;
import de.xmassmp.effect.EffectHandle;
import de.xmassmp.effect.EffectTimeline;
import de.xmassmp.effect.ParticleSpec;
import de.xmassmp.effect.Shapes;
import de.xmassmp.effect.SoundStack;
import de.xmassmp.platform.LivingHandle;
import de.xmassmp.util.Rgb;
import de.xmassmp.util.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Feuer: Tempo und Flächenbrand. */
final class FirePowers {

    /** Element-Name glühender Flächen; ein Tornado darin wird zum Feuertornado. */
    static final String EMBER_ZONE = "ember";

    private static final Rgb WHITE_HOT = Rgb.hex("#FFF3B0");
    private static final Rgb GOLD = Rgb.hex("#FFB400");
    private static final Rgb EMBER = Rgb.hex("#FF3B1F");

    private FirePowers() {
    }

    static List<Power> create(PowerRuntime runtime) {
        return List.of(new PhoenixLeap(runtime), new Comet(runtime), new InfernoSun(runtime));
    }

    private static void burn(Cast cast, LivingHandle target, String key) {
        target.ignite(cast.scaledSeconds(key));
    }

    /** Explosion mit Blitz, Rauchring und Glutregen. */
    private static void burst(EffectTimeline.Builder timeline, int start, double size) {
        timeline.during(start, 6, Easing.EASE_OUT, (c, p, f) -> {
            if (f == 0) {
                c.particle(ParticleSpec.flash(GOLD).visibleFromAfar(), Power.up(1));
                c.particle(Power.p("explosion", (int) (3 * size), 0.5 * size, 0).visibleFromAfar(), Power.up(0.8));
                c.particle(Power.p("lava", (int) (12 * size), 0.6 * size, 0), Power.up(0.5));
                c.particle(Power.p("flame", (int) (40 * size), 0.4 * size, 0.18), Power.up(0.6));
            }
            c.particles(ParticleSpec.transition(WHITE_HOT, EMBER, 1.8f),
                    Shapes.sphere(0.4 + 1.6 * size * p, (int) (30 * size)));
            c.particles(Power.p("campfire_cosy_smoke").speed(0.01),
                    Shapes.offset(Shapes.ring(0.5 + 1.2 * size * p, 6, f), Power.up(0.4)));
        });
    }

    // ------------------------------------------------------------------ Primär

    /** Sprung mit Feuerschwingen; die Landung löst einen Feuerring aus. Nachsetzen = Sturzflug. */
    private static final class PhoenixLeap extends Power {
        private static final int MAX_AIR_TICKS = 100;

        PhoenixLeap(PowerRuntime runtime) {
            super(runtime, "fire.flame_burst", 1);
        }

        @Override
        String problem(Cast cast) {
            return runtime.isRooted(cast.self) ? ROOTED : null;
        }

        @Override
        void cast(Cast cast) {
            boolean[] diving = {false};
            boolean[] airborne = {false};
            EffectHandle[] flight = new EffectHandle[1];
            cast.self.setVelocity(cast.heading().scale(0.75).add(0, 1.05, 0));
            runtime.preventFall(cast.player.uuid(), MAX_AIR_TICKS + 60);

            EffectTimeline.Builder launch = timeline().sound(0, snd("entity.blaze.shoot", 1.2, 0.7,
                    "item.firecharge.use", 1, 0.8, "entity.ender_dragon.flap", 1, 1.3, "entity.phantom.flap@4", 1, 0.9));
            wave(launch, 0, 8, cast, cast.origin, 2.6, 0, (c, r) -> {
                c.particlesAt(p("flame").speed(0.02), cast.ground.drape(cast.origin, Shapes.ring(r, around(r, 0.35), r)));
                c.particlesAt(ParticleSpec.transition(GOLD, EMBER, 1.4f),
                        cast.ground.drape(cast.origin, Shapes.ring(r * 0.8, around(r, 0.5), -r)));
            }, t -> { });
            cast.play(launch.build(), cast.origin);

            flight[0] = cast.play(timeline().during(0, MAX_AIR_TICKS, (c, p, f) -> {
                Vec3 back = cast.heading();
                if (diving[0]) {
                    // Sturzflug: angelegte Flügel und ein Feuerkegel
                    c.particles(p("flame").speed(0.01), Shapes.orient(Shapes.offset(
                            Shapes.wings(1.1, 1, 6), up(1.2)), back));
                    c.particles(p("soul_fire_flame"), Shapes.offset(
                            Shapes.funnel(0.2, 1.1, 1.8, 2, 14, f * 0.8), up(0.2)));
                    cast.self.setVelocity(cast.heading().scale(0.65).add(0, -1.7, 0));
                } else if (f % 2 == 0) {
                    double flap = Math.sin(f * 0.55);
                    c.particles(ParticleSpec.transition(WHITE_HOT, EMBER, 1.1f), Shapes.orient(Shapes.offset(
                            Shapes.wings(2.1, flap, 9), up(1.35)), back));
                    c.particles(p("small_flame"), Shapes.orient(Shapes.offset(
                            Shapes.wings(1.5, flap, 5), up(1.3)), back));
                }
                c.particle(p("flame", 3, 0.15, 0.02), up(0.1));
                if (f == 14) {
                    c.sound(snd("entity.phantom.flap", 0.8, 0.8));
                }
                // Bei Lag meldet der Client den Absprung verspätet: erst landen, wenn er wirklich in der Luft war.
                airborne[0] |= !cast.self.isOnGround() || f > 20;
                if (f > 4 && airborne[0] && (cast.self.isOnGround() || cast.self.isInWater())) {
                    flight[0].cancel();
                    land(cast, diving[0]);
                }
            }).build(), cast.player::position);

            cast.recast(MAX_AIR_TICKS, 1, () -> {
                diving[0] = true;
                cast.play(timeline().sound(0, snd("entity.phantom.swoop", 1.3, 0.6, "entity.blaze.shoot", 1, 1.4))
                        .at(0, c -> c.particles(p("lava"), Shapes.orbit(1, 10, 0, 1.2, 0))).build(), cast.player.position());
                return true;
            });
        }

        private void land(Cast cast, boolean dive) {
            runtime.closeRecast(cast.player.uuid(), cast.id);
            if (cast.self.isInWater()) {
                cast.play(timeline().sound(0, snd("block.fire.extinguish", 1, 0.8))
                        .at(0, c -> c.particle(p("cloud", 25, 0.6, 0.05), up(0.5))).build(), cast.player.position());
                return;
            }
            Vec3 center = cast.player.position();
            GroundMap ground = new GroundMap(cast.host, cast.world, center.y(), 4, 4);
            double radius = cast.radius("radius") * (dive ? 1.25 : 1);
            double damage = cast.number("damageHearts") + (dive ? cast.number("diveBonusHearts") : 0);
            EffectTimeline.Builder t = timeline().sound(0, snd("entity.generic.explode", 0.9, dive ? 0.7 : 1,
                    "entity.blaze.shoot", 1.2, 0.5, "item.totem.use", 0.35, 1.6, "block.fire.ambient@6", 1.4, 0.8));
            burst(t, 0, dive ? 1.3 : 1);
            t.at(0, c -> Sigils.draw(c, ground, cast.crystal, center, radius, 0, 1));
            wave(t, 0, 9, cast, center, radius, 2.5, (c, r) -> {
                c.particlesAt(p("flame", 1, 0.05, 0.03), ground.drape(center, Shapes.ring(r, around(r, 0.3), r * 0.4)));
                c.particlesAt(ParticleSpec.transition(WHITE_HOT, EMBER, 1.6f), ground.drape(center,
                        Shapes.offset(Shapes.ring(r, around(r, 0.5), 0), up(0.45))));
                c.particlesAt(p("smoke", 1, 0.1, 0.01), ground.drape(center, Shapes.ring(r * 0.85, around(r, 0.8), 0)));
            }, target -> {
                if (cast.hurt(target, damage)) {
                    burn(cast, target, "burnSeconds");
                }
                Cast.knock(target, center, 0.5, 0.35);
            });
            t.during(9, 30, (c, p, f) -> {
                if (f % 3 == 0) {
                    c.particlesAt(p("small_flame", 1, 0.1, 0.005), ground.drape(center,
                            Shapes.ring(radius * (1 - 0.15 * p), (int) (24 * (1 - p)) + 4, f * 0.1)));
                }
            });
            cast.play(t.build(), center);
        }
    }

    // ------------------------------------------------------------------ Sekundär

    /** Angekündigter Einschlag; der Kern bleibt liegen und lässt sich als Bumerang zurückrufen. */
    private static final class Comet extends Power {
        private static final int FALL_TICKS = 30;

        Comet(PowerRuntime runtime) {
            super(runtime, "fire.meteor", 2);
        }

        @Override
        String problem(Cast cast) {
            return cast.isProtected(cast.aimGround(cast.number("range"))) ? PROTECTED : null;
        }

        @Override
        void cast(Cast cast) {
            Vec3 target = cast.aimGround(cast.number("range"));
            GroundMap ground = new GroundMap(cast.host, cast.world, target.y(), 4, 6);
            double radius = cast.radius("radius");
            Vec3 start = target.add(cast.heading().scale(-12)).add(0, 26, 0);
            DisplayHandle[] rocks = new DisplayHandle[4];

            cast.play(timeline().sound(0, snd("entity.evoker.prepare_attack", 0.8, 1.4, "item.firecharge.use", 1, 0.6))
                    .during(0, 10, (c, p, f) -> c.particle(ParticleSpec.trail(GOLD, start, 14).count(2).spread(0.2), up(1.9)))
                    .build(), cast.player::position);

            EffectTimeline.Builder t = timeline()
                    .sound(0, snd("block.beacon.power_select", 1, 0.5, "entity.ghast.shoot@6", 2, 0.5,
                            "entity.phantom.swoop@16", 2, 0.5, "block.note_block.bass@20", 1, 0.6));
            t.during(0, FALL_TICKS, (c, p, f) -> {
                if (f % 3 == 0) {
                    Sigils.draw(c, ground, cast.crystal, target, radius, f * 0.04, Math.min(1, p * 1.8));
                }
                // Der innere Ring schrumpft und zeigt, wann es einschlägt.
                c.particlesAt(ParticleSpec.dust(WHITE_HOT, 1.2f), ground.drape(target,
                        Shapes.ring(radius * (1 - p) + 0.2, around(radius * (1 - p), 0.6), 0)));
                if (f == 0) {
                    rocks[0] = c.displayAt(DisplaySpec.block("minecraft:magma_block").scale(2.1).fullBright().glow(EMBER), start);
                    rocks[1] = c.displayAt(DisplaySpec.block("minecraft:blackstone").transform(
                            DisplayTransform.scaled(1.7).withRotation(35, 40, 10)), start);
                    rocks[2] = c.displayAt(DisplaySpec.block("minecraft:shroomlight").transform(
                            DisplayTransform.scaled(1.6).withRotation(70, 15, 45)).fullBright(), start);
                }
                Vec3 at = start.lerp(target.add(0, 0.8, 0), p * p);
                for (int i = 0; i < 3; i++) {
                    if (f > 0) {
                        rocks[i].moveTo(at, 1);
                    }
                }
                if (f % 2 == 1) {
                    rocks[0].transform(DisplayTransform.scaled(2.1).withRotation(f * 25, f * 18, 0), 2);
                }
                c.particleAt(p("flame", 12, 0.5, 0.04).visibleFromAfar(), at.add(0, 0.8, 0));
                c.particleAt(p("large_smoke", 4, 0.4, 0.02).visibleFromAfar(), at.add(0, 1.6, 0));
                c.particleAt(ParticleSpec.transition(WHITE_HOT, EMBER, 3f).count(5).spread(0.6).visibleFromAfar(), at);
            });
            t.at(FALL_TICKS, c -> {
                for (int i = 0; i < 3; i++) {
                    rocks[i].remove();
                }
                impact(cast, target, ground, radius);
            });
            cast.play(t.build(), target);
        }

        private void impact(Cast cast, Vec3 center, GroundMap ground, double radius) {
            String block = groundBlock(cast, center);
            EffectTimeline.Builder t = timeline().sound(0, snd("entity.generic.explode", 1.8, 0.6,
                    "entity.dragon_fireball.explode", 1.2, 0.7, "block.anvil.land", 0.5, 0.5, "block.lava.extinguish@5", 0.8, 0.6));
            burst(t, 0, 1.8);
            t.at(0, c -> c.particle(crumbs(block, 70, 1.1, 0.3), up(0.4)));
            wave(t, 0, 5, cast, center, radius, 3, (c, r) -> {
                c.particlesAt(ParticleSpec.block("minecraft:dust_pillar", block).count(2).spread(0.1),
                        ground.drape(center, Shapes.ring(r, around(r, 0.8), 0)));
                c.particlesAt(p("flame", 1, 0.1, 0.05), ground.drape(center, Shapes.ring(r, around(r, 0.4), 0)));
            }, target -> {
                double near = horizontal(target, center) <= 1.5 ? cast.number("centerDamageHearts") : cast.number("edgeDamageHearts");
                if (cast.hurt(target, near)) {
                    burn(cast, target, "burnSeconds");
                }
                Cast.knock(target, center, 0.6, 0.45);
            });
            cast.play(t.build(), center);

            int coreTicks = cast.scaledSeconds("coreSeconds");
            double pool = radius * 0.6;
            runtime.addZone(EMBER_ZONE, cast.world, center, radius + 1, coreTicks);
            EffectHandle[] core = new EffectHandle[1];
            core[0] = cast.play(timeline().during(0, Math.max(1, coreTicks), (c, p, f) -> {
                if (f == 0) {
                    c.display(DisplaySpec.block("minecraft:magma_block").transform(
                            DisplayTransform.scaled(0.9).withRotation(30, 20, 0)).fullBright().glow(GOLD), up(0.35));
                }
                if (f % 4 == 0) {
                    c.particlesAt(p("flame", 1, 0.15, 0.01), ground.drape(center, Shapes.ring(pool, around(pool, 0.6), f * 0.05)));
                    c.particlesAt(ParticleSpec.dust(EMBER, 1f), ground.drape(center, Shapes.galaxy(pool, 4, 0.4, 7, -f * 0.05)));
                    c.particle(p("lava"), up(0.7));
                }
                if (f % 10 == 5) {
                    cast.foesInCircle(center, pool, 1.5).forEach(foe -> foe.ignite(20));
                }
                if (f % 30 == 10) {
                    c.sound(snd("block.campfire.crackle", 1.5, 0.7, "block.lava.pop", 0.8, 0.8));
                }
            }).build(), center);
            cast.recast(coreTicks, 1, () -> {
                core[0].cancel();
                recall(cast, center.add(0, 0.6, 0));
                return true;
            });
        }

        /** Der Kern fliegt zum Anwender und trifft unterwegs jeden Gegner einmal. */
        private void recall(Cast cast, Vec3 from) {
            Vec3[] at = {from};
            Set<UUID> hit = new HashSet<>();
            DisplayHandle[] core = new DisplayHandle[1];
            EffectHandle[] flight = new EffectHandle[1];
            SoundStack arrive = snd("item.trident.return", 1.2, 0.8, "item.firecharge.use", 0.8, 1.4);
            flight[0] = cast.play(timeline().sound(0, snd("item.trident.riptide_1", 1.3, 0.6, "entity.blaze.shoot", 1, 0.6))
                    .during(0, 60, (c, p, f) -> {
                        Vec3 to = cast.self.center().subtract(at[0]);
                        double speed = Math.min(to.length(), 0.5 + f * 0.09);
                        at[0] = at[0].add(to.normalize().scale(speed));
                        if (f == 0) {
                            core[0] = c.displayAt(DisplaySpec.block("minecraft:magma_block").scale(0.9).fullBright().glow(GOLD), at[0]);
                        } else {
                            core[0].moveTo(at[0], 1);
                        }
                        c.particleAt(p("flame", 8, 0.25, 0.02), at[0]);
                        for (Vec3 v : Shapes.orbit(0.9, 8, f * 0.7, 1.1, f * 0.3)) {
                            c.particleAt(ParticleSpec.transition(WHITE_HOT, EMBER, 1.2f), at[0].add(v));
                        }
                        for (LivingHandle target : cast.foes(at[0], 1.6)) {
                            if (hit.add(target.uuid()) && cast.hurt(target, cast.number("returnDamageHearts"))) {
                                target.ignite(20);
                            }
                        }
                        if (to.length() < 1.2) {
                            flight[0].cancel();
                            cast.self.addEffect("minecraft:speed", 80, 1, false);
                            cast.play(timeline().sound(0, arrive).during(0, 8, Easing.EASE_OUT, (k, q, g) ->
                                    k.particles(p("small_flame"), Shapes.offset(Shapes.ring(1.4 - q, 16, g * 0.3), up(0.2 + 1.6 * q))))
                                    .build(), cast.player::position);
                        }
                    }).build(), from);
        }
    }

    // ------------------------------------------------------------------ Ultimate

    /** Kleines Sonnensystem über dem Schlachtfeld: Strahlen, dann Kollaps und Supernova. */
    private static final class InfernoSun extends Power {
        private static final int CHARGE = 40;
        private static final int BEAM_EVERY = 12;
        private static final int COLLAPSE = 16;

        InfernoSun(PowerRuntime runtime) {
            super(runtime, "fire.inferno_sun", 3);
        }

        @Override
        void cast(Cast cast) {
            var ceiling = cast.host.raycast(cast.world, cast.origin.add(0, 2, 0), Vec3.UP, 7.5);
            Vec3 sun = ceiling.hit() ? ceiling.point().add(0, -1.6, 0) : ceiling.point();
            double radius = cast.radius("radius");
            int beams = (int) cast.number("beams");
            int burning = CHARGE + beams * BEAM_EVERY;
            Map<UUID, Integer> hits = new HashMap<>();
            DisplayHandle[] bodies = new DisplayHandle[5];
            cast.interruptibleFor(CHARGE);
            runtime.addZone(EMBER_ZONE, cast.world, cast.origin, radius, burning + 60);

            EffectTimeline.Builder t = timeline()
                    .sound(0, snd("block.beacon.activate", 2, 0.5, "block.portal.trigger", 0.5, 1.6, "entity.blaze.ambient@12", 2, 0.5))
                    .sound(CHARGE, snd("entity.wither.spawn", 0.5, 1.6, "block.beacon.power_select", 2, 0.7));
            t.during(0, burning, (c, p, f) -> {
                double grow = Math.min(1, (f + 1.0) / CHARGE);
                double size = 2.6 * Easing.BACK_OUT.apply(grow);
                if (f == 0) {
                    bodies[0] = c.displayAt(DisplaySpec.block("minecraft:shroomlight").scale(0.05).fullBright().glow(GOLD), sun);
                    bodies[1] = c.displayAt(DisplaySpec.block("minecraft:magma_block").scale(0.05).fullBright(), sun);
                    bodies[2] = c.displayAt(DisplaySpec.block("minecraft:magma_block").scale(0.7).fullBright(), sun);
                    bodies[3] = c.displayAt(DisplaySpec.block("minecraft:gilded_blackstone").scale(0.55).fullBright(), sun);
                    bodies[4] = c.displayAt(DisplaySpec.block("minecraft:crying_obsidian").scale(0.4).fullBright(), sun);
                }
                if (f % 2 == 1) {
                    bodies[0].transform(DisplayTransform.scaled(size * 0.86).withRotation(f * 6, f * 4, 0), 2);
                    bodies[1].transform(DisplayTransform.scaled(size * 0.84).withRotation(-f * 5, 45 + f * 3, 30), 2);
                    for (int i = 0; i < 3; i++) {
                        bodies[2 + i].moveTo(sun.add(planet(i, f + 2, grow)), 2);
                    }
                }
                // Umlaufbahnen und Korona
                for (int i = 0; i < 3; i++) {
                    c.particleAt(ParticleSpec.transition(GOLD, EMBER, 1.1f).visibleFromAfar(), sun.add(planet(i, f, grow)));
                }
                if (f % 3 == 0) {
                    for (Vec3 v : Shapes.sphere(size * 0.95, 26)) {
                        c.particleAt(p("flame").speed(0.01).visibleFromAfar(), sun.add(v.rotateY(f * 0.1)));
                    }
                    for (Vec3 v : Shapes.orbit(size * 1.5, 26, f * 0.08, 0.5, f * 0.02)) {
                        c.particleAt(ParticleSpec.transition(WHITE_HOT, EMBER, 1.5f).visibleFromAfar(), sun.add(v));
                    }
                }
                if (f % 4 == 0) {
                    Sigils.draw(c, cast.ground, cast.crystal, cast.origin, radius, f * 0.015, grow);
                }
                if (f < CHARGE) {
                    // Glut wird aus dem Kreis in die Sonne gesogen.
                    for (Vec3 v : Shapes.ring(radius * (0.4 + 0.6 * c.random().nextDouble()), 3, f * 0.6)) {
                        c.particleAt(ParticleSpec.trail(GOLD, sun, 16), cast.ground.snap(cast.origin.add(v)));
                    }
                    if (f % 8 == 0) {
                        c.sound(snd("block.note_block.basedrum", 1.5, 0.6 + 0.8 * grow));
                    }
                }
            });
            for (int i = 0; i < beams; i++) {
                t.at(CHARGE + 4 + i * BEAM_EVERY, c -> beam(cast, sun, radius, hits));
            }
            t.during(burning, COLLAPSE, Easing.EASE_IN, (c, p, f) -> {
                if (f == 0) {
                    c.sound(snd("block.beacon.deactivate", 2, 0.6, "entity.warden.sonic_charge", 1.2, 1.3));
                    for (int i = 0; i < 2; i++) {
                        bodies[i].transform(DisplayTransform.scaled(0.15).withRotation(180, 180, 0), COLLAPSE);
                    }
                    for (int i = 2; i < 5; i++) {
                        bodies[i].moveTo(sun, COLLAPSE - 2);
                    }
                }
                for (Vec3 v : Shapes.sphere(4.5 * (1 - p) + 0.3, 30)) {
                    c.particleAt(ParticleSpec.transition(EMBER, WHITE_HOT, 1.4f).visibleFromAfar(), sun.add(v));
                }
            });
            t.at(burning + COLLAPSE, c -> {
                for (DisplayHandle body : bodies) {
                    body.remove();
                }
                nova(cast, sun);
            });
            cast.play(t.build(), cast.origin);
        }

        private static Vec3 planet(int index, int frame, double grow) {
            double distance = (2.6 + index * 1.1) * grow;
            return Shapes.orbitPoint(distance, frame * (0.16 - index * 0.035) + index * 2, 0.35 - index * 0.3, index);
        }

        private void beam(Cast cast, Vec3 sun, double radius, Map<UUID, Integer> hits) {
            int limit = (int) cast.number("maxBeamsPerTarget");
            LivingHandle target = cast.foesInCircle(cast.origin, radius, 12).stream()
                    .filter(foe -> hits.getOrDefault(foe.uuid(), 0) < limit)
                    .filter(foe -> cast.host.clearPath(cast.world, sun.add(foe.center().subtract(sun).normalize().scale(1.8)), foe.center()))
                    .min(Comparator.comparingInt(foe -> hits.getOrDefault(foe.uuid(), 0))).orElse(null);
            Vec3 end;
            if (target != null) {
                hits.merge(target.uuid(), 1, Integer::sum);
                end = target.center();
                if (cast.hurt(target, cast.number("beamDamageHearts"))) {
                    burn(cast, target, "beamBurnSeconds");
                }
            } else {
                double angle = runtime.now() * 2.4;
                double r = radius * (0.35 + 0.6 * Math.abs(Math.sin(runtime.now() * 1.7)));
                end = cast.ground.snap(cast.origin.add(Math.cos(angle) * r, 0, Math.sin(angle) * r));
            }
            cast.play(timeline().sound(0, snd("entity.blaze.shoot", 1.4, 1.3, "entity.guardian.attack", 0.6, 2,
                    "entity.generic.explode@2", 0.5, 1.6)).during(0, 5, (c, p, f) -> {
                        List<Vec3> line = new ArrayList<>(Shapes.line(sun, end, (int) (end.subtract(sun).length() * 3)));
                        c.particlesAt(ParticleSpec.transition(WHITE_HOT, EMBER, (float) (2.2 - 1.6 * p)).visibleFromAfar(), line);
                        if (f == 0) {
                            c.particlesAt(p("flame").speed(0.01), line);
                            c.particleAt(p("lava", 6, 0.2, 0), end);
                            c.particleAt(p("flame", 20, 0.15, 0.12), end);
                        }
                    }).build(), end);
        }

        private void nova(Cast cast, Vec3 sun) {
            double radius = cast.radius("collapseRadius");
            EffectTimeline.Builder t = timeline().sound(0, snd("entity.generic.explode", 3, 0.5,
                    "entity.lightning_bolt.thunder", 1, 0.7, "entity.firework_rocket.large_blast@3", 2, 0.6,
                    "entity.dragon_fireball.explode", 2, 0.5));
            t.during(0, 14, Easing.EASE_OUT, (c, p, f) -> {
                if (f == 0) {
                    c.particleAt(ParticleSpec.flash(WHITE_HOT).count(3).spread(1).visibleFromAfar(), sun);
                    c.particleAt(p("explosion_emitter").visibleFromAfar(), sun);
                    c.particleAt(p("lava", 40, 2, 0), sun);
                }
                for (Vec3 v : Shapes.sphere(0.5 + 8 * p, 90)) {
                    c.particleAt(ParticleSpec.transition(WHITE_HOT, EMBER, (float) (3 - 1.8 * p)).visibleFromAfar(), sun.add(v));
                }
                for (Vec3 v : Shapes.orbit(1 + 11 * p, 60, 0, 0.35, 0.6)) {
                    c.particleAt(p("flame").speed(0.03).visibleFromAfar(), sun.add(v));
                }
            });
            wave(t, 1, 10, cast, cast.origin, radius, 5, (c, r) -> {
                c.particlesAt(p("flame", 2, 0.1, 0.05), cast.ground.drape(cast.origin, Shapes.ring(r, around(r, 0.35), 0)));
                c.particlesAt(p("campfire_cosy_smoke").speed(0.03), cast.ground.drape(cast.origin, Shapes.ring(r, around(r, 1.4), 0)));
            }, target -> {
                cast.hurt(target, cast.number("collapseDamageHearts"));
                burn(cast, target, "beamBurnSeconds");
                Cast.knock(target, cast.origin, 0.9, 0.5);
            });
            t.during(12, 50, (c, p, f) -> c.particleAt(p("ash", 6, 4, 0.01), sun.add(0, -2, 0)));
            cast.play(t.build(), cast.origin);
        }
    }
}
