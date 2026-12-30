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
import de.xmassmp.platform.LivingHandle;
import de.xmassmp.util.Rgb;
import de.xmassmp.util.Vec3;

import java.util.List;
import java.util.function.Predicate;

/** Erde: Wucht, Rüstung und Beben, die ihr Opfer verfolgen. */
final class EarthPowers {

    private static final Rgb AMBER = Rgb.hex("#E07A1F");
    private static final Rgb SOIL = Rgb.hex("#6B4423");
    private static final ParticleSpec DUST = ParticleSpec.transition(AMBER, SOIL, 1.4f);

    private EarthPowers() {
    }

    static List<Power> create(PowerRuntime runtime) {
        return List.of(new HuntingFissure(runtime), new RockOrbit(runtime), new TitanForm(runtime));
    }

    /** Aufgeworfene Erde an der Wellenfront. */
    private static Power.WaveFront debris(GroundMap ground, Vec3 center, String block) {
        return (c, r) -> {
            c.particlesAt(ParticleSpec.block("minecraft:dust_pillar", block).count(2).spread(0.12),
                    ground.drape(center, Shapes.ring(r, Power.around(r, 0.7), r * 0.3)));
            c.particlesAt(DUST, ground.drape(center, Shapes.ring(r, Power.around(r, 0.45), 0)));
        };
    }

    /** Steinzacken brechen unter {@code at} hervor und sinken wieder ein. */
    private static void spikes(Cast cast, Vec3 at, double size) {
        String block = Power.groundBlock(cast, at);
        DisplayHandle[] stone = new DisplayHandle[4];
        cast.play(Power.timeline().sound(0, Power.snd("block.pointed_dripstone.land", 1.6, 0.6, "entity.evoker_fangs.attack", 1, 0.7,
                "block.deepslate.break", 1.6, 0.6)).during(0, 16, (c, p, f) -> {
                    if (f == 0) {
                        c.particle(Power.crumbs(block, (int) (30 * size), 0.4 * size, 0.2), Power.up(0.2));
                    }
                    for (int i = 0; i < stone.length; i++) {
                        double angle = i * Math.PI / 2 + 0.6;
                        double out = i == 0 ? 0 : 0.65 * size;
                        Vec3 base = at.add(Math.cos(angle) * out, 0, Math.sin(angle) * out);
                        double tall = (i == 0 ? 2.1 : 1.3) * size;
                        if (f == 0) {
                            stone[i] = c.displayAt(DisplaySpec.block(i == 0 ? "minecraft:pointed_dripstone" : "minecraft:dripstone_block")
                                    .transform(DisplayTransform.IDENTITY.withScale(new Vec3(0.5 * size, tall, 0.5 * size))
                                            .withRotation(i * 50, i == 0 ? 0 : 18, 0)), base.add(0, -tall, 0));
                        } else if (f == 1) {
                            stone[i].moveTo(base.add(0, tall * 0.42, 0), 2);
                        } else if (f == 11) {
                            stone[i].moveTo(base.add(0, -tall, 0), 4);
                        }
                    }
                }).build(), at);
    }

    // ------------------------------------------------------------------ Primär

    /** Spalte, die dem Gegner nachläuft; der Abschluss schleudert ihn hoch und ein Fels schlägt ihn herunter. */
    private static final class HuntingFissure extends Power {
        HuntingFissure(PowerRuntime runtime) {
            super(runtime, "earth.quake", 1);
        }

        @Override
        void cast(Cast cast) {
            LivingHandle target = cast.prey(cast.number("range"));
            if (target != null) {
                Hunt.mark(cast, target, 30, ParticleSpec.dust(AMBER, 1f));
            }
            cast.self.addEffect("minecraft:speed", 40, 1, false);
            if (!runtime.isRooted(cast.self)) {
                cast.self.push(cast.heading().scale(0.45));
            }
            double reach = cast.number("range");
            Vec3[] at = {cast.origin};
            Vec3[] dir = {cast.heading()};
            double[] run = {0};
            EffectHandle[] crack = new EffectHandle[1];
            crack[0] = cast.play(timeline().sound(0, snd("entity.iron_golem.attack", 1.2, 0.6, "block.gravel.break", 1.4, 0.5,
                    "entity.generic.explode", 0.5, 0.6)).during(0, 34, (c, p, f) -> {
                        for (int i = 0; i < 2; i++) {
                            if (cast.reachable(target)) {
                                Vec3 to = target.position().subtract(at[0]);
                                Vec3 flat = new Vec3(to.x(), 0, to.z());
                                if (flat.length() > 0.1) {
                                    dir[0] = flat.normalize();
                                }
                            }
                            Vec3 next = at[0].add(dir[0].scale(0.5));
                            double y = cast.host.groundY(cast.world, next, 2, 4);
                            at[0] = new Vec3(next.x(), Double.isNaN(y) ? next.y() : y, next.z());
                            run[0] += 0.5;
                            Vec3 zig = dir[0].cross(Vec3.UP).scale((f * 2 + i) % 2 == 0 ? 0.25 : -0.25);
                            String block = groundBlock(cast, at[0]);
                            c.particleAt(ParticleSpec.block("minecraft:dust_pillar", block).count(5).spread(0.15), at[0].add(zig));
                            c.particleAt(crumbs(block, 6, 0.2, 0.1), at[0].add(zig).add(0, 0.2, 0));
                            c.particleAt(DUST, at[0].add(zig).add(0, 0.15, 0));
                        }
                        if (f % 3 == 0) {
                            c.soundAt(snd("block.deepslate.break", 1.4, 0.6 + 0.02 * f), at[0]);
                        }
                        LivingHandle caught = cast.foesInCircle(at[0], 1.1, 3).stream().findFirst().orElse(null);
                        if (caught != null || run[0] >= reach * 1.6) {
                            crack[0].cancel();
                            erupt(cast, caught, at[0]);
                        }
                    }).build(), cast.origin);
        }

        private void erupt(Cast cast, LivingHandle caught, Vec3 at) {
            spikes(cast, at, cast.isFinisher() ? 1.4 : 1);
            if (!cast.isFinisher()) {
                FormPower.splash(cast, at.add(0, 0.9, 0), 1.8, cast.comboDamage(), null, foe -> {
                    foe.push(new Vec3(0, 0.42, 0));
                    cast.slow(foe, cast.scaledSeconds("slownessSeconds"), 2);
                });
                return;
            }
            if (caught == null) {
                return;
            }
            cast.hurt(caught, cast.comboDamage() * 0.4);
            caught.push(new Vec3(0, cast.control(caught, 20) > 0 ? 0.95 : 0.4, 0));
            boulder(cast, caught);
        }

        /** Der Fels hängt über dem Gegner, egal wohin er flieht, und kracht dann herunter. */
        private void boulder(Cast cast, LivingHandle target) {
            DisplayHandle[] rock = new DisplayHandle[2];
            EffectHandle[] fall = new EffectHandle[1];
            double[] height = {5.5};
            fall[0] = cast.play(timeline().sound(0, snd("block.stone.place", 2, 0.5)).sound(8, snd("entity.phantom.swoop", 1.2, 0.5))
                    .during(0, 26, (c, p, f) -> {
                        if (f > 8) {
                            height[0] -= 0.25 + (f - 8) * 0.12;
                        }
                        Vec3 at = target.center().add(0, Math.max(0.3, height[0]), 0);
                        if (f == 0) {
                            rock[0] = c.displayAt(DisplaySpec.block("minecraft:cobbled_deepslate").scale(0.1).glow(AMBER), at);
                            rock[1] = c.displayAt(DisplaySpec.block("minecraft:raw_copper_block").scale(0.1), at);
                        } else {
                            rock[0].moveTo(at, 1);
                            rock[1].moveTo(at, 1);
                            if (f == 1) {
                                rock[0].transform(DisplayTransform.scaled(1.8).withRotation(40, 30, 0), 7);
                                rock[1].transform(DisplayTransform.scaled(1.45).withRotation(10, 60, 40), 7);
                            }
                        }
                        c.particleAt(crumbs("minecraft:cobbled_deepslate", 5, 0.7, 0.02), at);
                        c.particlesAt(DUST, Shapes.offset(Shapes.ring(1.1, 10, f * 0.3), target.position().add(0, 0.1, 0)));
                        if (height[0] <= 0.3 || f == 25) {
                            fall[0].cancel();
                            Vec3 center = target.position();
                            GroundMap ground = new GroundMap(cast.host, cast.world, center.y(), 2, 6);
                            cast.hurt(target, cast.comboDamage() * 0.6);
                            target.setVelocity(new Vec3(0, -1.1, 0));
                            cast.slow(target, cast.scaledSeconds("slownessSeconds"), 3);
                            EffectTimeline.Builder t = timeline().sound(0, snd("entity.generic.explode", 1, 0.6,
                                    "entity.warden.attack_impact", 1.6, 0.6, "block.anvil.land", 0.4, 0.5));
                            t.at(0, k -> k.particle(crumbs("minecraft:cobbled_deepslate", 70, 0.8, 0.35), up(0.8)));
                            wave(t, 0, 5, cast, center, 3, 3, debris(ground, center, groundBlock(cast, center)), foe -> {
                                if (!foe.uuid().equals(target.uuid())) {
                                    cast.hurt(foe, cast.comboDamage() * 0.4);
                                    Cast.knock(foe, center, 0.4, 0.35);
                                }
                            });
                            cast.play(t.build(), center);
                        }
                    }).build(), cast.origin);
        }
    }

    // ------------------------------------------------------------------ Sekundär

    /** Drei kreisende Felsen: blocken je einen Schlag oder jagen als Geschoss den Gegner; Treffer wuchten schwer. */
    private static final class RockOrbit extends Power {
        private static final int ROCKS = 3;
        private static final int BLOCK_LOCK_TICKS = 20;
        private static final int THROW_DELAY = 6;
        private static final double ORBIT = 1.7;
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
                int rock = next(alive);
                if (rock < 0 || runtime.now() - times[0] < BLOCK_LOCK_TICKS) {
                    return false;
                }
                times[0] = runtime.now();
                Vec3 at = position(cast, rock, frame[0]);
                spend(cast, rocks, alive, rock);
                cast.play(timeline().sound(0, snd("item.shield.block", 1.2, 0.6, "block.stone.break", 1.4, 0.7))
                        .at(0, c -> {
                            c.particle(crumbs(BLOCKS[rock], 30, 0.3, 0.15), Vec3.ZERO);
                            c.particles(ParticleSpec.dust(AMBER, 1.2f), Shapes.sphere(0.7, 18));
                        }).build(), at);
                return true;
            };
            runtime.shield(cast.player.uuid(), shield);
            cast.onEnd(() -> runtime.unshield(cast.player.uuid(), shield));
            runtime.arm(cast, new PowerRuntime.Weapon(cast.number("bonusHearts"), (foe, count) -> {
                Cast.knock(foe, cast.player.position(), 0.25, 0.1);
                Hunt.slash(cast, foe.center(), cast.player.lookDirection(), 1.4, count % 2 == 0 ? 0.5 : -0.5, DUST);
                cast.play(timeline().sound(0, snd("block.deepslate.break", 1.2, 0.6))
                        .at(0, c -> c.particle(crumbs("minecraft:cobbled_deepslate", 18, 0.3, 0.2), Vec3.ZERO)).build(), foe.center());
            }));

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
                                    rocks[i].transform(DisplayTransform.scaled(0.7).withRotation(f * 9 + i * 40, f * 5, i * 30), 4);
                                }
                            }
                            c.particleAt(crumbs(BLOCKS[i], 1, 0.1, 0), at.add(0, -0.3, 0));
                        }
                        if (f % 3 == 0) {
                            c.particles(ParticleSpec.transition(AMBER, SOIL, 0.8f),
                                    Shapes.offset(Shapes.ring(ORBIT, 18, f * 0.12), up(0.15)));
                            Hunt.blade(cast, c, ParticleSpec.dust(AMBER, 0.8f), p("crit"), f);
                        }
                    }).build(), cast.player::position);

            cast.recast(duration, ROCKS, () -> {
                int rock = next(alive);
                if (rock < 0 || runtime.now() - times[1] < THROW_DELAY) {
                    return false;
                }
                times[1] = runtime.now();
                Vec3 from = position(cast, rock, frame[0]);
                spend(cast, rocks, alive, rock);
                hurl(cast, BLOCKS[rock], from);
                return true;
            });
        }

        private void spend(Cast cast, DisplayHandle[] rocks, boolean[] alive, int rock) {
            alive[rock] = false;
            if (rocks[rock] != null) {
                rocks[rock].remove();
            }
            if (next(alive) < 0) {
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
            double angle = frame * 0.16 + index * 2 * Math.PI / ROCKS;
            return cast.player.position().add(Math.cos(angle) * ORBIT, 1.1 + Math.sin(frame * 0.09 + index * 2) * 0.35,
                    Math.sin(angle) * ORBIT);
        }

        private void hurl(Cast cast, String block, Vec3 from) {
            LivingHandle target = cast.prey(cast.number("range"));
            Vec3 aim = target != null ? target.center()
                    : cast.host.raycast(cast.world, cast.player.eyePosition(), cast.player.lookDirection(), 30).point();
            DisplayHandle[] rock = new DisplayHandle[1];
            cast.play(timeline().sound(0, snd("entity.snowball.throw", 1.2, 0.5, "entity.iron_golem.attack", 1, 0.8)).build(), from);
            Hunt.homing(cast, from, aim.subtract(from), target, 1.25, 0.25, 40, (c, at, dir, f) -> {
                if (f == 0) {
                    rock[0] = c.displayAt(DisplaySpec.block(block).scale(0.75).glow(AMBER), at);
                } else {
                    rock[0].moveTo(at, 1);
                    if (f % 2 == 0) {
                        rock[0].transform(DisplayTransform.scaled(0.75).withRotation(f * 40, f * 30, 0), 2);
                    }
                }
                c.particleAt(crumbs(block, 4, 0.2, 0.02), at);
                c.particlesAt(DUST, Shapes.line(at, at.subtract(dir.scale(1.4)), 5));
            }, (at, foe) -> {
                if (rock[0] != null) {
                    rock[0].remove();
                }
                if (foe != null) {
                    cast.hurt(foe, cast.number("throwDamageHearts"));
                    Cast.knock(foe, cast.player.position(), 0.35, 0.25);
                    cast.slow(foe, cast.scaledSeconds("slownessSeconds"), 2);
                }
                FormPower.splash(cast, at, 2.2, cast.number("throwDamageHearts") * 0.5, foe, other -> { });
                cast.play(timeline().sound(0, snd("entity.generic.explode", 0.6, 1, "block.stone.break", 2, 0.6)).at(0, c -> {
                    c.particle(crumbs(block, 45, 0.4, 0.25), Vec3.ZERO);
                    c.particles(DUST, Shapes.sphere(1, 26));
                }).build(), at);
            });
        }
    }

    // ------------------------------------------------------------------ Ultimate

    /** Titan: Der Anwender wächst, jeder Schlag bebt und jede Landung ist ein Stampfer. */
    private static final class TitanForm extends FormPower {
        private static final String SCALE = "minecraft:scale";
        private static final String GROW = "earth_growth";
        private static final String[] ARMOR = {"minecraft:cobbled_deepslate", "minecraft:raw_copper_block", "minecraft:mossy_cobblestone",
                "minecraft:magma_block"};

        TitanForm(PowerRuntime runtime) {
            super(runtime, "earth.titan_slam");
        }

        @Override
        void gather(Cast cast, EffectCanvas c, double p, int f) {
            if (f == 0) {
                c.sound(snd("block.gravel.break", 2, 0.5, "entity.iron_golem.repair", 1.4, 0.5, "entity.warden.heartbeat@8", 2, 0.6));
            }
            String block = groundBlock(cast, cast.player.position());
            c.particles(crumbs(block, 2, 0.1, 0.02), Shapes.offset(Shapes.ring(2 - 1.4 * p, 10, f * 0.4), up(0.1 + 1.9 * p)));
            c.particles(DUST, Shapes.offset(Shapes.star(1.8, 4, 1, 4, f * 0.1), up(0.1)));
        }

        @Override
        void transform(Body body) {
            Cast cast = body.cast;
            cast.onEnd(() -> cast.self.unmodify(SCALE, GROW));
            stomp(cast, cast.number("finaleRadius"), 0);
            cast.play(timeline().sound(0, snd("entity.warden.roar", 1.4, 0.7, "block.anvil.land", 0.6, 0.5)).build(), cast.player::position);
        }

        @Override
        List<Boost> boosts() {
            return List.of(new Boost("minecraft:attack_damage", 0.3, true), new Boost("minecraft:knockback_resistance", 1, false),
                    new Boost("minecraft:armor", 6, false), new Boost("minecraft:step_height", 0.9, false),
                    new Boost("minecraft:entity_interaction_range", 0.75, false), new Boost("minecraft:movement_speed", 0.12, true));
        }

        @Override
        void live(Body body, EffectCanvas c, int f) {
            Cast cast = body.cast;
            if (f % 5 == 0) {
                // In niedrigen Gängen bleibt er klein, sonst steckt er in der Decke.
                boolean room = cast.host.clearPath(cast.world, cast.player.position().add(0, 0.6, 0), cast.player.position().add(0, 3, 0));
                if (room) {
                    cast.self.modify(SCALE, GROW, cast.number("growth"), true);
                } else {
                    cast.self.unmodify(SCALE, GROW);
                }
            }
            for (int i = 0; i < ARMOR.length; i++) {
                int side = i % 2 == 0 ? 1 : -1;
                Vec3 at = i < 2 ? beside(cast, 0.85 * side, -0.1, 2.1) : beside(cast, 0.95 * side, 0.35, 1.1);
                if (f == 0) {
                    body.parts.add(c.displayAt(DisplaySpec.block(ARMOR[i]).scale(i < 2 ? 0.55 : 0.45).glow(AMBER), at));
                } else {
                    body.parts.get(i).moveTo(at, 1);
                }
            }
            if (f % 4 == 0) {
                c.particle(crumbs("minecraft:cobbled_deepslate", 3, 0.5, 0), up(1.4));
                c.particles(DUST, Shapes.offset(Shapes.ring(0.9, 8, f * 0.1), up(0.1)));
            }
            boolean grounded = cast.self.isOnGround();
            if (grounded && body.flag && runtime.now() >= body.timer) {
                body.timer = runtime.now() + cast.seconds("stompPauseSeconds");
                stomp(cast, cast.radius("stompRadius"), cast.number("stompDamageHearts"));
            }
            body.flag = !grounded;
        }

        private void stomp(Cast cast, double radius, double hearts) {
            Vec3 center = cast.player.position();
            GroundMap ground = new GroundMap(cast.host, cast.world, center.y(), 3, 4);
            EffectTimeline.Builder t = timeline().sound(0, snd("entity.generic.explode", 0.7, 0.6, "entity.ravager.step", 2, 0.5,
                    "block.deepslate.break", 2, 0.5));
            wave(t, 0, 6, cast, center, radius, 2.5, debris(ground, center, groundBlock(cast, center)), foe -> {
                cast.hurt(foe, hearts);
                foe.push(new Vec3(0, 0.4, 0));
            });
            cast.play(t.build(), center);
        }

        @Override
        void strike(Body body, LivingHandle target, int count) {
            Cast cast = body.cast;
            Hunt.slash(cast, target.center(), cast.player.lookDirection(), 2.2, count % 2 == 0 ? 0.4 : -0.4, DUST);
            splash(cast, target.center(), 3, cast.number("splashDamageHearts"), target, foe -> foe.push(new Vec3(0, 0.3, 0)));
            cast.play(timeline().sound(0, snd("entity.warden.attack_impact", 1.4, 0.7)).during(0, 4, Easing.EASE_OUT, (c, p, f) -> {
                if (f == 0) {
                    c.particle(crumbs("minecraft:cobbled_deepslate", 30, 0.4, 0.3), Vec3.ZERO);
                }
                c.particles(DUST, Shapes.ring(0.5 + 2.5 * p, 24, 0));
            }).build(), target.center());
            if (count % 3 == 0) {
                target.push(new Vec3(0, cast.control(target, 20) > 0 ? 0.75 : 0.2, 0));
                spikes(cast, target.position(), 0.9);
            }
        }

        @Override
        void finale(Body body) {
            Cast cast = body.cast;
            stomp(cast, cast.radius("finaleRadius"), cast.number("finaleDamageHearts"));
            for (LivingHandle foe : cast.foes(cast.self.center(), cast.radius("finaleRadius"))) {
                spikes(cast, foe.position(), 1);
            }
        }
    }
}
