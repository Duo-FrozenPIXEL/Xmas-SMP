package de.xmassmp.power;

import de.xmassmp.effect.DisplaySpec;
import de.xmassmp.effect.DisplayTransform;
import de.xmassmp.effect.Easing;
import de.xmassmp.effect.EffectCanvas;
import de.xmassmp.effect.EffectHandle;
import de.xmassmp.effect.ParticleSpec;
import de.xmassmp.effect.Shapes;
import de.xmassmp.platform.CombatHost;
import de.xmassmp.platform.LivingHandle;
import de.xmassmp.util.Rgb;
import de.xmassmp.util.Vec3;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Natur: Heranziehen, Gift, Lebensraub. */
final class NaturePowers {

    private static final Rgb LEAF = Rgb.hex("#3FD45A");
    private static final Rgb MOSS = Rgb.hex("#1F7A3A");
    private static final Rgb PETAL = Rgb.hex("#FF9FD6");
    private static final Rgb POLLEN = Rgb.hex("#FFF2A8");
    private static final ParticleSpec THORN = ParticleSpec.transition(LEAF, MOSS, 1.3f);

    private NaturePowers() {
    }

    static List<Power> create(PowerRuntime runtime) {
        return List.of(new VineWhip(runtime), new ThornBlade(runtime), new ForestGuardian(runtime));
    }

    /** Gewundene Ranke mit Blättern zwischen zwei Punkten. */
    private static void vine(EffectCanvas c, Vec3 from, Vec3 to, double phase) {
        int points = Math.max(8, (int) (to.subtract(from).length() * 4));
        c.particlesAt(ParticleSpec.transition(LEAF, MOSS, 1f), Shapes.wave(from, to, 0.18, 3, points, phase));
        c.particlesAt(ParticleSpec.dust(MOSS, 0.8f), Shapes.wave(from, to, -0.18, 3, points, phase));
        c.particlesAt(Power.p("happy_villager"), Shapes.line(from, to, Math.max(2, points / 8)));
    }

    /** Ranken wachsen am Ziel hoch, solange es gefesselt ist. */
    private static void bind(Cast cast, LivingHandle target, int ticks) {
        if (ticks <= 0) {
            return;
        }
        cast.runtime.root(target, ticks);
        cast.play(Power.timeline().sound(0, Power.snd("block.vine.place", 1.4, 0.6, "block.azalea.place", 1.2, 0.7,
                "block.sweet_berry_bush.place@3", 1, 0.6)).during(0, ticks, (c, p, f) -> {
                    double height = target.height() * Math.min(1, (f + 1) / 6.0);
                    if (f % 2 == 0) {
                        c.particles(ParticleSpec.dust(LEAF, 0.9f), Shapes.spiral(0.55, height, 2, 14, 0));
                        c.particles(ParticleSpec.dust(MOSS, 0.9f), Shapes.spiral(0.55, height, 2, 14, Math.PI));
                    }
                    if (f % 6 == 0) {
                        c.particles(ParticleSpec.dust(PETAL, 1f), Shapes.offset(Shapes.flower(0.8, 5, 18, f * 0.05), Power.up(0.1)));
                    }
                }).build(), target::position);
    }

    /** Dornen platzen aus dem Ziel. */
    private static void thorns(Cast cast, LivingHandle target, double size) {
        cast.play(Power.timeline().sound(0, Power.snd("block.sweet_berry_bush.pick_berries", 1.6, 0.6, "entity.evoker_fangs.attack", 0.8, 1.3))
                .during(0, 5, Easing.EASE_OUT, (c, p, f) -> {
                    if (f == 0) {
                        c.particle(Power.crumbs("minecraft:azalea_leaves", (int) (25 * size), 0.4, 0.15), Vec3.ZERO);
                        c.particle(Power.p("crit", (int) (14 * size), 0.2, 0.4), Vec3.ZERO);
                    }
                    c.particles(THORN, Shapes.sphere(0.3 + 1.3 * size * p, (int) (24 * size)));
                }).build(), target::center);
    }

    // ------------------------------------------------------------------ Primär

    /** Rankenpeitsche reißt Gegner heran (oder dich zum Block); der Abschluss fesselt und durchbohrt. */
    private static final class VineWhip extends Power {
        private static final int REACH_TICKS = 4;
        private static final int SWING_TICKS = 22;

        VineWhip(PowerRuntime runtime) {
            super(runtime, "nature.vine_snare", 1);
        }

        @Override
        String problem(Cast cast) {
            if (cast.prey(cast.number("range")) != null) {
                return null;
            }
            if (!anchor(cast).hit()) {
                return "§7Kein Gegner und kein Block in Reichweite.";
            }
            return runtime.isRooted(cast.self) ? ROOTED : null;
        }

        private static CombatHost.BlockHit anchor(Cast cast) {
            return cast.host.raycast(cast.world, cast.player.eyePosition(), cast.player.lookDirection(), cast.number("swingRange"));
        }

        @Override
        void cast(Cast cast) {
            LivingHandle target = cast.prey(cast.number("range"));
            if (target == null) {
                swing(cast, anchor(cast).point());
                return;
            }
            Hunt.mark(cast, target, 20, ParticleSpec.dust(LEAF, 0.9f));
            cast.play(timeline().sound(0, snd("entity.fishing_bobber.throw", 1, 0.6, "block.cave_vines.place", 1.4, 0.8,
                    "item.trident.throw", 0.7, 1.5)).during(0, 12, (c, p, f) -> {
                        Vec3 hand = cast.player.position().add(0, 1.1, 0);
                        vine(c, hand, hand.lerp(target.center(), Math.min(1, (f + 1.0) / REACH_TICKS)), f * 0.8);
                    }).at(REACH_TICKS, c -> {
                        if (cast.reachable(target)) {
                            lash(cast, target);
                        }
                    }).build(), cast.origin);
        }

        private void lash(Cast cast, LivingHandle target) {
            cast.hurt(target, cast.comboDamage());
            Vec3 to = cast.self.center().subtract(target.center());
            if (to.length() > 2.2) {
                target.setVelocity(to.normalize().scale(Math.min(1.3, 0.3 + to.length() * 0.13)).add(0, 0.25, 0));
            }
            thorns(cast, target, cast.isFinisher() ? 1.3 : 0.7);
            if (cast.isFinisher()) {
                target.addEffect("minecraft:poison", cast.scaledSeconds("poisonSeconds"), 1, true);
                // Erst heranfliegen lassen, dann festhalten.
                cast.play(timeline().at(8, c -> bind(cast, target, cast.control(target, cast.scaledSeconds("rootSeconds"))))
                        .build(), cast.origin);
            }
        }

        private void swing(Cast cast, Vec3 hook) {
            runtime.preventFall(cast.player.uuid(), 80);
            EffectHandle[] rope = new EffectHandle[1];
            rope[0] = cast.play(timeline().sound(0, snd("entity.fishing_bobber.throw", 1.2, 0.5, "block.vine.step@3", 2, 0.7))
                    .during(0, SWING_TICKS, (c, p, f) -> {
                        Vec3 hand = cast.self.center();
                        Vec3 to = hook.subtract(hand);
                        vine(c, hand, hand.lerp(hook, Math.min(1, (f + 1) / 3.0)), f * 0.6);
                        if (f < 2) {
                            return;
                        }
                        if (to.length() < 2 || f == SWING_TICKS - 1) {
                            rope[0].cancel();
                            cast.self.setVelocity(to.normalize().scale(0.4).add(0, 0.55, 0));
                            c.particleAt(crumbs("minecraft:azalea_leaves", 20, 0.4, 0.08), hand);
                        } else {
                            cast.self.setVelocity(to.normalize().scale(Math.min(1.35, 0.55 + f * 0.14)).add(0, 0.06, 0));
                            cast.self.resetFall();
                        }
                    }).build(), cast.origin);
        }
    }

    // ------------------------------------------------------------------ Sekundär

    /** Treffer vergiften, heilen dich und pflanzen Blutsamen; nochmal drücken lässt alle Samen platzen. */
    private static final class ThornBlade extends Power {
        ThornBlade(PowerRuntime runtime) {
            super(runtime, "nature.blossom_heal", 2);
        }

        @Override
        void cast(Cast cast) {
            int duration = Math.max(40, cast.scaledSeconds("durationSeconds"));
            int most = (int) cast.number("maxSeeds");
            Map<UUID, LivingHandle> hosts = new LinkedHashMap<>();
            Map<UUID, Integer> seeds = new HashMap<>();
            EffectHandle[] glow = new EffectHandle[1];
            cast.self.heal(cast.number("healHearts") * 2);
            runtime.arm(cast, new PowerRuntime.Weapon(cast.number("bonusHearts"), (foe, count) -> {
                hosts.put(foe.uuid(), foe);
                seeds.merge(foe.uuid(), 1, (a, b) -> Math.min(most, a + b));
                cast.self.heal(cast.number("lifestealHearts") * 2);
                foe.addEffect("minecraft:poison", cast.scaledSeconds("poisonSeconds"), 0, true);
                Hunt.slash(cast, foe.center(), cast.player.lookDirection(), 1.4, count % 2 == 0 ? 0.7 : -0.7, THORN);
                cast.play(timeline().sound(0, snd("block.sweet_berry_bush.place", 1.2, 0.8)).at(0, c ->
                        c.particle(ParticleSpec.trail(PETAL, cast.self.center(), 9).count(5).spread(0.3), Vec3.ZERO)).build(), foe.center());
            }));
            glow[0] = cast.play(timeline().sound(0, snd("block.azalea_leaves.place", 1.5, 0.6, "block.amethyst_block.chime", 1.5, 0.8,
                    "block.spore_blossom.place@4", 1.4, 0.8)).during(0, duration, (c, p, f) -> {
                        if (f < 8) {
                            c.particles(ParticleSpec.dust(PETAL, 1.1f), Shapes.offset(Shapes.flower(2 - 0.2 * f, 6, 30, f * 0.15), up(0.1 + 0.2 * f)));
                        }
                        if (f % 3 == 0) {
                            Hunt.blade(cast, c, THORN, p("cherry_leaves"), f);
                            c.particle(ParticleSpec.dust(POLLEN, 0.8f), Shapes.orbitPoint(0.9, f * 0.2, 0.4, 0).add(0, 1, 0));
                        }
                        if (f % 2 == 0) {
                            // Samen kreisen sichtbar um ihren Wirt.
                            hosts.values().forEach(foe -> {
                                int n = seeds.getOrDefault(foe.uuid(), 0);
                                for (int i = 0; i < n && cast.reachable(foe); i++) {
                                    c.particleAt(ParticleSpec.dust(PETAL, 1f), foe.position().add(
                                            Shapes.orbitPoint(0.75, f * 0.18 + i * 2 * Math.PI / n, 0.2, 0)).add(0, 1.2, 0));
                                }
                            });
                        }
                        if (f == duration - 1) {
                            burst(cast, hosts, seeds);
                        }
                    }).build(), cast.player::position);
            cast.recast(duration, 1, () -> {
                if (hosts.isEmpty()) {
                    runtime.hud.flash(cast.player, "§7Noch keine Blutsamen – triff erst einen Gegner.");
                    return false;
                }
                glow[0].cancel();
                runtime.disarm(cast);
                burst(cast, hosts, seeds);
                return true;
            });
        }

        private void burst(Cast cast, Map<UUID, LivingHandle> hosts, Map<UUID, Integer> seeds) {
            for (LivingHandle foe : hosts.values()) {
                int n = seeds.getOrDefault(foe.uuid(), 0);
                if (n > 0 && cast.reachable(foe) && foe.position().subtract(cast.player.position()).length() < 32) {
                    cast.hurt(foe, n * cast.number("seedDamageHearts"));
                    cast.self.heal(n * cast.number("lifestealHearts"));
                    thorns(cast, foe, 0.7 + 0.2 * n);
                    cast.play(timeline().sound(0, snd("entity.firework_rocket.twinkle", 1.2, 0.8, "entity.generic.explode", 0.5, 1.5)).at(0, c -> {
                        c.particle(p("cherry_leaves", 10 * n, 0.6, 0), up(0.5));
                        c.particle(ParticleSpec.trail(LEAF, cast.self.center(), 12).count(4 * n).spread(0.4), Vec3.ZERO);
                    }).build(), foe.center());
                }
            }
            seeds.clear();
        }
    }

    // ------------------------------------------------------------------ Ultimate

    /** Waldwächter: gewachsen, heilt sich, Wurzeln jagen das Opfer und Treffer schlagen Dornenwellen. */
    private static final class ForestGuardian extends FormPower {
        private static final String SCALE = "minecraft:scale";
        private static final String GROW = "nature_growth";

        ForestGuardian(PowerRuntime runtime) {
            super(runtime, "nature.world_tree");
        }

        @Override
        void gather(Cast cast, EffectCanvas c, double p, int f) {
            if (f == 0) {
                c.sound(snd("block.wood.break", 2, 0.5, "block.azalea_leaves.place", 2, 0.6, "block.beacon.activate@4", 1.2, 0.8));
            }
            c.particles(THORN, Shapes.offset(Shapes.spiral(1.2, 2.4 * p + 0.2, 2, 20, f * 0.3), up(0)));
            c.particles(ParticleSpec.dust(PETAL, 1.1f), Shapes.offset(Shapes.flower(2.2 * p + 0.3, 6, 30, f * 0.08), up(0.1)));
        }

        @Override
        void transform(Body body) {
            Cast cast = body.cast;
            cast.onEnd(() -> cast.self.unmodify(SCALE, GROW));
            cast.play(timeline().sound(0, snd("entity.ravager.roar", 1, 0.8, "item.totem.use", 0.6, 1.1)).during(0, 9, Easing.EASE_OUT, (c, p, f) -> {
                if (f == 0) {
                    c.particle(crumbs("minecraft:azalea_leaves", 60, 0.8, 0.2), up(1.2));
                    c.particle(p("totem_of_undying", 40, 0.5, 0.4), up(1.2));
                }
                c.particles(ParticleSpec.transition(PETAL, LEAF, 1.8f).visibleFromAfar(), Shapes.offset(Shapes.sphere(0.4 + 3.5 * p, 50), up(1)));
            }).build(), cast.player.position());
        }

        @Override
        List<Boost> boosts() {
            return List.of(new Boost("minecraft:attack_damage", 0.25, true), new Boost("minecraft:movement_speed", 0.2, true),
                    new Boost("minecraft:knockback_resistance", 0.6, false), new Boost("minecraft:step_height", 0.6, false),
                    new Boost("minecraft:entity_interaction_range", 0.5, false));
        }

        @Override
        void live(Body body, EffectCanvas c, int f) {
            Cast cast = body.cast;
            if (f % 5 == 0) {
                boolean room = cast.host.clearPath(cast.world, cast.player.position().add(0, 0.6, 0), cast.player.position().add(0, 2.7, 0));
                if (room) {
                    cast.self.modify(SCALE, GROW, cast.number("growth"), true);
                } else {
                    cast.self.unmodify(SCALE, GROW);
                }
            }
            // Geweih und blühende Schultern
            for (int i = 0; i < 4; i++) {
                int side = i % 2 == 0 ? 1 : -1;
                Vec3 at = i < 2 ? beside(cast, 0.45 * side, -0.05, 2.75) : beside(cast, 0.7 * side, -0.15, 1.85);
                if (f == 0) {
                    DisplaySpec spec = i < 2 ? DisplaySpec.block("minecraft:oak_log").transform(DisplayTransform.IDENTITY
                            .withScale(new Vec3(0.14, 0.75, 0.14)).withRotation(0, 0, -28 * side))
                            : DisplaySpec.block("minecraft:flowering_azalea_leaves").scale(0.5);
                    body.parts.add(c.displayAt(spec, at));
                } else {
                    body.parts.get(i).moveTo(at, 1);
                }
            }
            if (f % 4 == 0) {
                c.particle(p("cherry_leaves", 2, 0.6, 0), up(2.2));
                c.particles(ParticleSpec.dust(LEAF, 0.9f), Shapes.offset(Shapes.flower(0.9, 5, 14, f * 0.05), up(0.1)));
                Hunt.blade(cast, c, THORN, p("happy_villager"), f);
            }
            if (f % 20 == 10) {
                cast.self.heal(cast.number("healHeartsPerSecond") * 2);
            }
            int every = Math.max(10, cast.seconds("rootEverySeconds"));
            if (f % every == every / 2) {
                LivingHandle target = cast.prey(cast.number("rootRange"));
                if (target != null) {
                    seeker(cast, target);
                }
            }
        }

        /** Wurzel läuft unterirdisch dem Ziel nach und schnellt unter ihm hervor. */
        private void seeker(Cast cast, LivingHandle target) {
            Vec3[] at = {cast.player.position()};
            EffectHandle[] run = new EffectHandle[1];
            run[0] = cast.play(timeline().sound(0, snd("block.rooted_dirt.break", 1.6, 0.6)).during(0, 24, (c, p, f) -> {
                if (!cast.reachable(target)) {
                    run[0].cancel();
                    return;
                }
                Vec3 to = target.position().subtract(at[0]);
                Vec3 flat = new Vec3(to.x(), 0, to.z());
                Vec3 next = flat.length() < 0.8 ? target.position() : at[0].add(flat.normalize().scale(0.9));
                double y = cast.host.groundY(cast.world, next, 2, 5);
                at[0] = new Vec3(next.x(), Double.isNaN(y) ? next.y() : y, next.z());
                c.particleAt(crumbs("minecraft:rooted_dirt", 8, 0.2, 0.05), at[0].add(0, 0.1, 0));
                c.particleAt(ParticleSpec.dust(MOSS, 1.4f).count(3).spread(0.15), at[0].add(0, 0.15, 0));
                if (flat.length() < 0.8 && Math.abs(to.y()) < 3) {
                    run[0].cancel();
                    cast.hurt(target, cast.number("rootDamageHearts"));
                    cast.slow(target, 30, 2);
                    thorns(cast, target, 0.8);
                    vine(c, at[0], target.center().add(0, 0.8, 0), f);
                }
            }).build(), cast.origin);
        }

        @Override
        void strike(Body body, LivingHandle target, int count) {
            Cast cast = body.cast;
            target.addEffect("minecraft:poison", 40, 0, true);
            Hunt.slash(cast, target.center(), cast.player.lookDirection(), 2, count % 2 == 0 ? 0.5 : -0.5, THORN);
            splash(cast, target.center(), 3, cast.number("splashDamageHearts"), target, foe -> thorns(cast, foe, 0.6));
            if (count % 3 == 0) {
                bind(cast, target, cast.control(target, 16));
            }
        }

        @Override
        void finale(Body body) {
            Cast cast = body.cast;
            cast.self.heal(cast.number("finaleHealHearts") * 2);
            for (LivingHandle foe : cast.foes(cast.self.center(), cast.radius("finaleRadius"))) {
                cast.hurt(foe, cast.number("finaleDamageHearts"));
                thorns(cast, foe, 1.4);
                Cast.knock(foe, cast.player.position(), 0.5, 0.4);
            }
            cast.play(timeline().sound(0, snd("entity.firework_rocket.large_blast", 1.6, 0.9, "block.azalea_leaves.break", 2, 0.6))
                    .during(0, 10, Easing.EASE_OUT, (c, p, f) -> {
                        c.particles(p("cherry_leaves", 1, 0.3, 0), Shapes.offset(Shapes.ring(1 + 5 * p, 24, f), up(1.5)));
                        c.particles(ParticleSpec.transition(PETAL, LEAF, 1.7f), Shapes.offset(Shapes.flower(1 + 5 * p, 6, 50, 0), up(0.3)));
                    }).build(), cast.player::position);
        }
    }
}
