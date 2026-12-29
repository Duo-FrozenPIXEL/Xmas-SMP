package de.xmassmp.power;

import de.xmassmp.effect.DisplayHandle;
import de.xmassmp.effect.DisplaySpec;
import de.xmassmp.effect.DisplayTransform;
import de.xmassmp.effect.Easing;
import de.xmassmp.effect.EffectHandle;
import de.xmassmp.effect.EffectTimeline;
import de.xmassmp.effect.ParticleSpec;
import de.xmassmp.effect.Shapes;
import de.xmassmp.platform.LivingHandle;
import de.xmassmp.util.Rgb;
import de.xmassmp.util.Vec3;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/** Erde: Kontrolle und Schutz. */
final class EarthPowers {

    private static final Rgb AMBER = Rgb.hex("#E07A1F");
    private static final Rgb SOIL = Rgb.hex("#6B4423");

    private EarthPowers() {
    }

    static List<Power> create(PowerRuntime runtime) {
        return List.of(new ChainQuake(runtime), new RockOrbit(runtime), new TitanFist(runtime));
    }

    /** Aufgeworfene Erde an der Wellenfront. */
    private static Power.WaveFront debris(GroundMap ground, Vec3 center, String block) {
        return (c, r) -> {
            c.particlesAt(ParticleSpec.block("minecraft:dust_pillar", block).count(2).spread(0.12),
                    ground.drape(center, Shapes.ring(r, Power.around(r, 0.7), r * 0.3)));
            c.particlesAt(ParticleSpec.transition(AMBER, SOIL, 1.5f),
                    ground.drape(center, Shapes.ring(r, Power.around(r, 0.45), 0)));
        };
    }

    // ------------------------------------------------------------------ Primär

    /** Schockwelle am Boden; wer getroffen wird, löst selbst ein Nachbeben aus. Springen weicht aus. */
    private static final class ChainQuake extends Power {
        private static final int AFTERSHOCK_DELAY = 12;

        ChainQuake(PowerRuntime runtime) {
            super(runtime, "earth.quake", 1);
        }

        @Override
        void cast(Cast cast) {
            double radius = cast.radius("radius");
            Vec3 center = cast.origin;
            String block = groundBlock(cast, center);
            Set<Object> shocked = new HashSet<>();
            // Kurzes Ausholen: hochgerissene Splitter, dann der Stampfer.
            EffectTimeline.Builder t = timeline()
                    .sound(0, snd("block.gravel.break", 1.2, 0.5, "entity.iron_golem.attack", 1, 0.6))
                    .sound(6, snd("entity.generic.explode", 0.8, 0.5, "block.deepslate.break", 2, 0.5,
                            "entity.warden.attack_impact", 1.2, 0.6, "block.rooted_dirt.break@4", 2, 0.6));
            t.during(0, 6, Easing.EASE_IN, (c, p, f) -> {
                c.particles(crumbs(block, 1, 0.05, 0), Shapes.offset(Shapes.ring(1.4 - 0.8 * p, 12, f * 0.5), up(0.2 + 1.8 * p)));
                Sigils.draw(c, cast.ground, cast.crystal, center, radius, f * 0.05, p);
            });
            wave(t, 6, 12, cast, center, radius, 2, debris(cast.ground, center, block), target -> {
                if (!target.isOnGround()) {
                    return;
                }
                shake(cast, target, cast.number("damageHearts"));
                shocked.add(target.uuid());
                aftershock(cast, target, shocked);
            });
            t.during(18, 24, (c, p, f) -> {
                if (f % 4 == 0) {
                    c.particlesAt(crumbs(block, 1, 0.1, 0), cast.ground.drape(center, Shapes.star(radius * 0.9, 7, 3, 4, f)));
                }
            });
            cast.play(t.build(), center);
        }

        private static void shake(Cast cast, LivingHandle target, double hearts) {
            cast.hurt(target, hearts);
            target.push(new Vec3(0, 0.38, 0));
            cast.slow(target, cast.scaledSeconds("slownessSeconds"), 2);
        }

        private void aftershock(Cast cast, LivingHandle source, Set<Object> shocked) {
            double radius = cast.radius("aftershockRadius");
            Vec3 center = source.position();
            GroundMap ground = new GroundMap(cast.host, cast.world, center.y(), 3, 4);
            String block = groundBlock(cast, center);
            EffectTimeline.Builder t = timeline()
                    .sound(AFTERSHOCK_DELAY, snd("entity.generic.explode", 0.5, 0.9, "block.deepslate.break", 1.4, 0.7));
            t.during(0, AFTERSHOCK_DELAY, (c, p, f) -> c.particlesAt(ParticleSpec.dust(AMBER, 1.1f), ground.drape(center,
                    Shapes.star(radius * p + 0.3, 4, 1, 5, f * 0.12))));
            wave(t, AFTERSHOCK_DELAY, 6, cast, center, radius, 2, debris(ground, center, block), target -> {
                // Jeder nimmt höchstens einmal Nachbeben-Schaden, die Kette endet also von selbst.
                if (!target.uuid().equals(source.uuid()) && target.isOnGround() && shocked.add("n" + target.uuid())) {
                    shake(cast, target, cast.number("aftershockDamageHearts"));
                }
            });
            cast.play(t.build(), center);
        }
    }

    // ------------------------------------------------------------------ Sekundär

    /** Drei kreisende Felsen: jeder schluckt einen Treffer oder wird geworfen. */
    private static final class RockOrbit extends Power {
        private static final int ROCKS = 3;
        private static final int BLOCK_LOCK_TICKS = 20;
        private static final int THROW_DELAY = 8;
        private static final double ORBIT = 1.9;
        private static final String[] BLOCKS = {"minecraft:cobbled_deepslate", "minecraft:mossy_cobblestone", "minecraft:raw_copper_block"};

        RockOrbit(PowerRuntime runtime) {
            super(runtime, "earth.boulder", 2);
        }

        @Override
        void cast(Cast cast) {
            int duration = Math.max(20, cast.scaledSeconds("durationSeconds"));
            DisplayHandle[] rocks = new DisplayHandle[ROCKS];
            boolean[] alive = {true, true, true};
            long[] times = {runtime.now() - BLOCK_LOCK_TICKS, runtime.now()};
            int[] frame = {0};
            EffectHandle[] orbit = new EffectHandle[1];

            Predicate<LivingHandle> shield = attacker -> {
                if (runtime.now() - times[0] < BLOCK_LOCK_TICKS) {
                    return false;
                }
                int rock = next(alive);
                if (rock < 0) {
                    return false;
                }
                times[0] = runtime.now();
                Vec3 at = position(cast, rock, frame[0]);
                spend(cast, rocks, alive, rock, orbit);
                cast.play(timeline().sound(0, snd("item.shield.block", 1.2, 0.6, "block.stone.break", 1.4, 0.7,
                                "entity.item.break", 0.8, 0.7))
                        .at(0, c -> {
                            c.particle(crumbs(BLOCKS[rock], 30, 0.3, 0.15), Vec3.ZERO);
                            c.particles(ParticleSpec.dust(AMBER, 1.2f), Shapes.sphere(0.7, 18));
                            c.particle(p("crit", 14, 0.2, 0.4), Vec3.ZERO);
                        }).build(), at);
                return true;
            };
            runtime.shield(cast.player.uuid(), shield);
            cast.onEnd(() -> runtime.unshield(cast.player.uuid(), shield));

            orbit[0] = cast.play(timeline()
                    .sound(0, snd("block.stone.place", 1.5, 0.5, "entity.iron_golem.repair", 1, 0.6, "block.gravel.break@4", 1.2, 0.6))
                    .during(0, duration, (c, p, f) -> {
                        frame[0] = f;
                        for (int i = 0; i < ROCKS; i++) {
                            if (!alive[i]) {
                                continue;
                            }
                            Vec3 at = position(cast, i, f);
                            if (f == 0) {
                                rocks[i] = c.displayAt(DisplaySpec.block(BLOCKS[i]).scale(0.05).glow(AMBER), at.add(0, -1.2, 0));
                            } else {
                                rocks[i].moveTo(at, 2);
                                if (f % 4 == 1) {
                                    rocks[i].transform(DisplayTransform.scaled(0.75).withRotation(f * 9 + i * 40, f * 5, i * 30), 4);
                                }
                            }
                            c.particleAt(crumbs(BLOCKS[i], 1, 0.1, 0), at.add(0, -0.3, 0));
                        }
                        if (f % 3 == 0) {
                            c.particles(ParticleSpec.transition(AMBER, SOIL, 0.8f),
                                    Shapes.offset(Shapes.ring(ORBIT, 20, f * 0.12), up(0.15)));
                        }
                        if (f == duration - 1) {
                            c.sound(snd("block.gravel.break", 1, 0.6));
                            c.particles(crumbs("minecraft:cobblestone", 3, 0.2, 0.05), Shapes.offset(Shapes.ring(ORBIT, 9, 0), up(1)));
                        }
                    }).build(), cast.player::position);

            cast.recast(duration, ROCKS, () -> {
                if (runtime.now() - times[1] < THROW_DELAY) {
                    return false;
                }
                int rock = next(alive);
                if (rock < 0) {
                    return false;
                }
                times[1] = runtime.now();
                Vec3 from = position(cast, rock, frame[0]);
                spend(cast, rocks, alive, rock, orbit);
                hurl(cast, BLOCKS[rock], from);
                return true;
            });
        }

        private void spend(Cast cast, DisplayHandle[] rocks, boolean[] alive, int rock, EffectHandle[] orbit) {
            alive[rock] = false;
            if (rocks[rock] != null) {
                rocks[rock].remove();
            }
            if (next(alive) < 0) {
                orbit[0].cancel();
                runtime.closeRecast(cast.player.uuid(), cast.id);
            }
        }

        private static int next(boolean[] alive) {
            for (int i = 0; i < alive.length; i++) {
                if (alive[i]) {
                    return i;
                }
            }
            return -1;
        }

        private static Vec3 position(Cast cast, int index, int frame) {
            double angle = frame * 0.13 + index * 2 * Math.PI / ROCKS;
            return cast.player.position().add(Math.cos(angle) * ORBIT, 1.1 + Math.sin(frame * 0.09 + index * 2) * 0.35,
                    Math.sin(angle) * ORBIT);
        }

        private void hurl(Cast cast, String block, Vec3 from) {
            // Auf den Punkt unter dem Fadenkreuz zielen, nicht parallel zum Blick.
            Vec3 aim = cast.host.raycast(cast.world, cast.player.eyePosition(), cast.player.lookDirection(), 30).point();
            Vec3[] state = {from, aim.subtract(from).normalize().scale(1.35)};
            DisplayHandle[] rock = new DisplayHandle[1];
            EffectHandle[] flight = new EffectHandle[1];
            flight[0] = cast.play(timeline().sound(0, snd("entity.snowball.throw", 1.2, 0.5, "entity.iron_golem.attack", 1, 0.8))
                    .during(0, 45, (c, p, f) -> {
                        if (f == 0) {
                            rock[0] = c.displayAt(DisplaySpec.block(block).scale(0.85).glow(AMBER), state[0]);
                            return;
                        }
                        var wall = cast.host.raycast(cast.world, state[0], state[1].normalize(), state[1].length());
                        state[0] = wall.point();
                        state[1] = state[1].add(0, -0.03, 0);
                        rock[0].moveTo(state[0], 1);
                        if (f % 2 == 0) {
                            rock[0].transform(DisplayTransform.scaled(0.85).withRotation(f * 40, f * 35, 0), 2);
                        }
                        c.particleAt(crumbs(block, 4, 0.2, 0.02), state[0]);
                        c.particleAt(ParticleSpec.transition(AMBER, SOIL, 1.4f).count(3).spread(0.2), state[0]);
                        LivingHandle direct = cast.foes(state[0], 1.3).stream()
                                .min(Comparator.comparingDouble(foe -> foe.center().subtract(state[0]).length())).orElse(null);
                        if (direct != null || wall.hit()) {
                            flight[0].cancel();
                            shatter(cast, block, state[0], direct);
                        }
                    }).build(), from);
        }

        private void shatter(Cast cast, String block, Vec3 at, LivingHandle direct) {
            double radius = cast.radius("splashRadius");
            if (direct != null) {
                cast.hurt(direct, cast.number("directDamageHearts"));
                cast.slow(direct, cast.scaledSeconds("slownessSeconds"), 2);
                Cast.knock(direct, cast.player.position(), 0.45, 0.25);
            }
            for (LivingHandle foe : cast.foes(at, radius)) {
                if (direct == null || !foe.uuid().equals(direct.uuid())) {
                    cast.hurt(foe, cast.number("splashDamageHearts"));
                }
            }
            cast.play(timeline().sound(0, snd("entity.generic.explode", 0.6, 1.2, "block.stone.break", 2, 0.6))
                    .during(0, 5, Easing.EASE_OUT, (c, p, f) -> {
                        if (f == 0) {
                            c.particle(crumbs(block, 45, 0.4, 0.25), Vec3.ZERO);
                            c.particle(p("explosion"), Vec3.ZERO);
                        }
                        c.particles(ParticleSpec.transition(AMBER, SOIL, 1.4f), Shapes.sphere(0.3 + radius * p, 34));
                    }).build(), at);
        }
    }

    // ------------------------------------------------------------------ Ultimate

    /** Steinfaust aus dem Himmel, drei Schockwellen und Tropfstein-Säulen unter den Gegnern. */
    private static final class TitanFist extends Power {
        private static final int CHARGE = 36;
        private static final int STRIKE = 5;
        private static final double HOVER = 11;
        /** Faust aus Blöcken: x = Schlagrichtung quer, Blockgröße. */
        private static final double[][] FIST = {
                {0, 0, 0, 2.6}, {-1.25, -0.9, 1.1, 1.05}, {-0.42, -1, 1.15, 1.1}, {0.42, -1, 1.15, 1.1}, {1.25, -0.9, 1.1, 1.05},
                {-1.5, -0.3, 0.2, 1.1}, {0, 1.7, -0.1, 1.9}, {0, 3.2, -0.1, 1.6}, {0, 4.6, -0.1, 1.4}};
        private static final String[] SKIN = {"minecraft:deepslate_bricks", "minecraft:polished_deepslate", "minecraft:tuff_bricks",
                "minecraft:polished_deepslate", "minecraft:tuff_bricks", "minecraft:polished_deepslate", "minecraft:cobbled_deepslate",
                "minecraft:raw_gold_block", "minecraft:cobbled_deepslate"};

        TitanFist(PowerRuntime runtime) {
            super(runtime, "earth.titan_slam", 3);
        }

        private static Vec3 impactPoint(Cast cast) {
            Vec3 ahead = cast.origin.add(cast.heading().scale(4));
            double y = cast.host.groundY(cast.world, ahead, 4, 8);
            return Double.isNaN(y) ? cast.origin : new Vec3(ahead.x(), y, ahead.z());
        }

        @Override
        String problem(Cast cast) {
            return cast.isProtected(impactPoint(cast)) ? PROTECTED : null;
        }

        @Override
        void cast(Cast cast) {
            Vec3 center = impactPoint(cast);
            GroundMap ground = new GroundMap(cast.host, cast.world, center.y(), 5, 8);
            String block = groundBlock(cast, center);
            double radius = cast.radius("radius");
            float yaw = (float) -Math.toDegrees(Math.atan2(cast.heading().x(), cast.heading().z()));
            Vec3 side = cast.heading().cross(Vec3.UP);
            DisplayHandle[] parts = new DisplayHandle[FIST.length];
            cast.interruptibleFor(CHARGE);
            runtime.preventFall(cast.player.uuid(), CHARGE + 60);

            EffectTimeline.Builder t = timeline()
                    .sound(0, snd("entity.warden.emerge", 1.6, 0.8, "block.beacon.activate", 1.5, 0.5, "block.deepslate.place@10", 2, 0.5,
                            "block.deepslate.place@18", 2, 0.6, "block.deepslate.place@26", 2, 0.7))
                    .sound(CHARGE - 4, snd("entity.ravager.roar", 1.5, 0.6))
                    .sound(CHARGE + STRIKE, snd("entity.generic.explode", 3, 0.5, "entity.lightning_bolt.impact", 2, 0.5,
                            "entity.warden.sonic_boom", 1.2, 0.6, "block.deepslate.break@3", 3, 0.5));
            t.during(0, CHARGE + STRIKE, (c, p, f) -> {
                double y = HOVER;
                if (f >= CHARGE) {
                    double fall = (f - CHARGE + 1.0) / STRIKE;
                    y = HOVER * (1 - fall * fall) + 1.2 * fall;
                } else if (f > CHARGE - 8) {
                    y = HOVER + (f - CHARGE + 8) * 0.18; // Ausholen
                }
                for (int i = 0; i < FIST.length; i++) {
                    double[] part = FIST[i];
                    Vec3 offset = side.scale(part[0]).add(cast.heading().scale(part[2])).add(0, y + part[1], 0);
                    // Die Teile fliegen nacheinander aus dem Boden zusammen.
                    double join = Easing.EASE_OUT.apply(Math.min(1, Math.max(0, (f - i * 2.2) / 14)));
                    double scatter = i * 2.4;
                    Vec3 origin = new Vec3(Math.cos(scatter) * radius * 0.7, 0, Math.sin(scatter) * radius * 0.7);
                    Vec3 at = origin.lerp(offset, join);
                    if (f == 0) {
                        DisplaySpec spec = DisplaySpec.block(SKIN[i]).transform(DisplayTransform.scaled(part[3]).withRotation(yaw, 0, 0));
                        parts[i] = c.display(i == 0 || i == 7 ? spec.glow(AMBER) : spec, at);
                    } else {
                        parts[i].moveTo(center.add(at), 1);
                    }
                    if (join > 0 && join < 1) {
                        c.particle(crumbs(SKIN[i], 2, 0.3, 0), at);
                    }
                }
                if (f % 4 == 0) {
                    Sigils.draw(c, ground, cast.crystal, center, radius, f * 0.02, Math.min(1, p * 1.6));
                }
                if (f < CHARGE) {
                    // Der Anwender wird auf einer Erdsäule angehoben.
                    double lift = cast.player.position().y() - cast.origin.y();
                    cast.self.setVelocity(new Vec3(0, lift < 3.5 ? 0.3 : 0.04, 0));
                    c.particleAt(crumbs(block, 6, 0.4, 0.02), cast.player.position().add(0, -0.3, 0));
                    c.particlesAt(ParticleSpec.transition(AMBER, SOIL, 1.2f), Shapes.offset(
                            Shapes.spiral(0.9, 1.8, 1, 10, f * 0.4), cast.player.position()));
                } else {
                    c.particle(p("cloud", 8, 1, 0.02).visibleFromAfar(), up(y + 3));
                    if (f == CHARGE) {
                        cast.self.setVelocity(new Vec3(0, -1.2, 0));
                    }
                }
            });
            int impact = CHARGE + STRIKE;
            double[] bands = {radius / 3, radius * 2 / 3, radius};
            String[] damage = {"innerDamageHearts", "middleDamageHearts", "outerDamageHearts"};
            Set<UUID> hit = new HashSet<>();
            for (int i = 0; i < 3; i++) {
                double hearts = cast.number(damage[i]);
                wave(t, impact + i * 4, 9, cast, center, bands[i], 4, debris(ground, center, block), target -> {
                    if (hit.add(target.uuid())) {
                        cast.hurt(target, hearts);
                        cast.slow(target, cast.scaledSeconds("slownessSeconds"), 3);
                        Cast.knock(target, center, 0.35, 0.7);
                    }
                });
            }
            t.at(impact, c -> {
                c.particle(ParticleSpec.flash(AMBER).visibleFromAfar(), up(1));
                c.particle(p("explosion_emitter").visibleFromAfar(), up(1));
                c.particle(crumbs(block, 160, 2, 0.4).visibleFromAfar(), up(0.5));
                c.particles(p("campfire_cosy_smoke").speed(0.02), Shapes.offset(Shapes.ring(2.5, 24, 0), up(0.5)));
                pillars(cast, center, radius);
            });
            // Die Faust steckt noch kurz im Boden und zerfällt dann.
            t.during(impact, 34, (c, p, f) -> {
                if (f == 26) {
                    c.sound(snd("block.deepslate.break", 2, 0.6));
                    for (int i = 0; i < parts.length; i++) {
                        parts[i].transform(DisplayTransform.scaled(0.02).withRotation(yaw, 90, 0), 8);
                        c.particle(crumbs(SKIN[i], 14, 0.6, 0.05), up(1.2 + FIST[i][1]));
                    }
                }
            });
            cast.play(t.build(), center);
        }

        private void pillars(Cast cast, Vec3 center, double radius) {
            cast.foesInCircle(center, radius + 2, 6).stream().limit((long) cast.number("pillarTargets")).forEach(target -> {
                Vec3[] spot = {null};
                Set<UUID> pierced = new HashSet<>();
                DisplayHandle[] stone = new DisplayHandle[3];
                cast.play(timeline()
                        .at(14, c -> spot[0] = target.position())
                        .during(14, 12, (c, p, f) -> {
                            Vec3 floor = new GroundMap(cast.host, cast.world, spot[0].y(), 2, 6).snap(spot[0]);
                            for (Vec3 v : Shapes.star(1.1, 3, 1, 5, f * 0.2)) {
                                c.particleAt(ParticleSpec.dust(AMBER, 1f), floor.add(v));
                            }
                            spot[0] = floor;
                        })
                        .during(26, 34, (c, p, f) -> {
                            if (f == 0) {
                                c.soundAt(snd("block.pointed_dripstone.land", 2, 0.6, "entity.evoker_fangs.attack", 1.2, 0.6), spot[0]);
                                c.particleAt(crumbs("minecraft:dripstone_block", 40, 0.4, 0.2), spot[0]);
                                double[] size = {1.1, 0.85, 0.8};
                                for (int i = 0; i < 3; i++) {
                                    stone[i] = c.displayAt(DisplaySpec.block(i == 2 ? "minecraft:pointed_dripstone" : "minecraft:dripstone_block")
                                            .scale(size[i]), spot[0].add(0, -2.4 + i * 0.9, 0));
                                }
                                for (LivingHandle foe : cast.foesInCircle(spot[0], 1.2, 3)) {
                                    if (pierced.add(foe.uuid())) {
                                        cast.hurt(foe, cast.number("pillarDamageHearts"));
                                        foe.push(new Vec3(0, 0.55, 0));
                                    }
                                }
                            } else if (f == 1 || f == 26) {
                                for (int i = 0; i < 3; i++) {
                                    stone[i].moveTo(spot[0].add(0, (f == 1 ? 0.4 : -2.4) + i * 0.9, 0), f == 1 ? 3 : 7);
                                }
                            }
                        }).build(), center);
            });
        }
    }
}
