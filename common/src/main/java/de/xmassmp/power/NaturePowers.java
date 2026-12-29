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

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Natur: Heilung, Schutz und Fesseln. */
final class NaturePowers {

    private static final Rgb LEAF = Rgb.hex("#3FD45A");
    private static final Rgb MOSS = Rgb.hex("#1F7A3A");
    private static final Rgb PETAL = Rgb.hex("#FF9FD6");
    private static final Rgb POLLEN = Rgb.hex("#FFF2A8");

    private NaturePowers() {
    }

    static List<Power> create(PowerRuntime runtime) {
        return List.of(new VineThrow(runtime), new LotusGarden(runtime), new WorldTree(runtime));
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

    // ------------------------------------------------------------------ Primär

    /** Ranke: fesselt Gegner oder zieht den Anwender zum angepeilten Block. */
    private static final class VineThrow extends Power {
        private static final int SWING_TICKS = 26;

        VineThrow(PowerRuntime runtime) {
            super(runtime, "nature.vine_snare", 1);
        }

        @Override
        String problem(Cast cast) {
            if (cast.lookTarget(cast.number("range")) != null) {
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
            LivingHandle target = cast.lookTarget(cast.number("range"));
            if (target != null) {
                snare(cast, target);
            } else {
                swing(cast, anchor(cast).point());
            }
        }

        private void snare(Cast cast, LivingHandle target) {
            cast.play(timeline().sound(0, snd("entity.fishing_bobber.throw", 1, 0.6, "block.cave_vines.place", 1.4, 0.8))
                    .during(0, 6, Easing.EASE_OUT, (c, p, f) -> {
                        Vec3 hand = cast.player.eyePosition().add(0, -0.4, 0);
                        vine(c, hand, hand.lerp(target.center(), Math.max(0.1, p)), f * 0.8);
                    })
                    .at(6, c -> {
                        if (!target.isAlive()) {
                            return;
                        }
                        cast.hurt(target, cast.number("damageHearts"));
                        bind(cast, target, cast.control(target, cast.scaledSeconds("rootSeconds")));
                        c.particleAt(crumbs("minecraft:azalea_leaves", 24, 0.4, 0.1), target.center());
                    }).build(), cast.origin);
        }

        private void swing(Cast cast, Vec3 hook) {
            runtime.preventFall(cast.player.uuid(), 80);
            runtime.scaleCooldown(cast.context.data(), cast.id, cast.number("swingCooldownFactor"));
            EffectHandle[] rope = new EffectHandle[1];
            rope[0] = cast.play(timeline().sound(0, snd("entity.fishing_bobber.throw", 1.2, 0.5, "block.vine.step@3", 2, 0.7,
                    "item.crossbow.loading_middle@3", 0.8, 0.8)).during(0, SWING_TICKS, (c, p, f) -> {
                        Vec3 hand = cast.self.center();
                        Vec3 to = hook.subtract(hand);
                        double grown = Math.min(1, (f + 1) / 4.0);
                        vine(c, hand, hand.lerp(hook, grown), f * 0.6);
                        if (f % 3 == 0) {
                            c.particleAt(p("cherry_leaves", 3, 0.3, 0), hand);
                            c.particlesAt(ParticleSpec.dust(PETAL, 1f), Shapes.offset(Shapes.flower(0.6, 5, 20, f * 0.1), hook));
                        }
                        if (f < 3) {
                            return;
                        }
                        if (to.length() < 2 || f == SWING_TICKS - 1) {
                            rope[0].cancel();
                            // Kleiner Schwung über die Kante
                            cast.self.setVelocity(to.normalize().scale(0.35).add(0, 0.55, 0));
                            c.soundAt(snd("block.azalea_leaves.break", 1.4, 0.9), hand);
                            c.particleAt(crumbs("minecraft:azalea_leaves", 20, 0.4, 0.08), hand);
                        } else {
                            cast.self.setVelocity(to.normalize().scale(Math.min(1.25, 0.45 + f * 0.12)).add(0, 0.06, 0));
                            cast.self.resetFall();
                        }
                    }).build(), cast.origin);
        }
    }

    // ------------------------------------------------------------------ Sekundär

    /** Riesiger Lotus: heilt Verbündete im Kreis und stößt beim Verblühen Gegner fort. */
    private static final class LotusGarden extends Power {
        private static final int PETALS = 8;

        LotusGarden(PowerRuntime runtime) {
            super(runtime, "nature.blossom_heal", 2);
        }

        @Override
        void cast(Cast cast) {
            double radius = cast.radius("radius");
            int duration = Math.max(20, cast.scaledSeconds("durationSeconds"));
            Vec3 center = cast.origin;
            DisplayHandle[] petals = new DisplayHandle[PETALS * 2];

            EffectTimeline.Builder t = timeline().sound(0, snd("block.azalea_leaves.place", 1.5, 0.6, "block.amethyst_block.chime", 1.5, 0.8,
                    "block.beacon.ambient", 1, 1.6, "block.spore_blossom.place@6", 1.4, 0.8));
            t.during(0, duration, (c, p, f) -> {
                if (f == 0) {
                    for (int i = 0; i < petals.length; i++) {
                        petals[i] = c.display(DisplaySpec.block(i < PETALS ? "minecraft:cherry_leaves" : "minecraft:flowering_azalea_leaves")
                                .transform(petal(i, 0.05, 80)), petalSpot(i, 0.3));
                    }
                }
                if (f == 1) {
                    for (int i = 0; i < petals.length; i++) {
                        petals[i].transform(petal(i, 1, i < PETALS ? 20 : 55), 12);
                        petals[i].moveTo(center.add(petalSpot(i, 1)), 12);
                    }
                }
                if (f % 4 == 0) {
                    Sigils.draw(c, cast.ground, cast.crystal, center, radius, f * 0.02, Math.min(1, (f + 4) / 10.0));
                    c.particle(p("cherry_leaves", 4, radius * 0.35, 0), up(3));
                }
                // Pollen steigen in einer Doppelhelix auf
                for (int s = 0; s < 2; s++) {
                    double h = (f * 0.09 + s * 0.5) % 1 * 2.8;
                    double a = f * 0.3 + s * Math.PI;
                    c.particle(ParticleSpec.dust(s == 0 ? POLLEN : PETAL, 1f), new Vec3(Math.cos(a) * 0.8, 0.4 + h, Math.sin(a) * 0.8));
                }
                if (f % 10 == 5) {
                    for (LivingHandle ally : cast.host.allies(cast.player, cast.world, center, radius)) {
                        ally.heal(cast.number("healHeartsPerSecond") * cast.context.strength());
                        ally.removeEffect("minecraft:poison");
                        ally.removeEffect("minecraft:wither");
                        c.particleAt(p("heart"), ally.position().add(0, ally.height() + 0.3, 0));
                        c.particleAt(ParticleSpec.trail(LEAF, ally.center(), 10).count(3).spread(0.3), center.add(0, 1, 0));
                    }
                }
                if (f % 20 == 5) {
                    c.sound(snd("block.amethyst_block.resonate", 1, 1 + (float) p * 0.6));
                }
            });
            wave(t.sound(duration, snd("entity.firework_rocket.twinkle", 1.4, 0.9, "block.azalea_leaves.break", 2, 0.6,
                    "entity.breeze.wind_burst", 0.8, 1.2)), duration, 8, cast, center, radius + 1, 3, (c, r) -> {
                c.particlesAt(p("cherry_leaves", 1, 0.2, 0), cast.ground.drape(center, Shapes.offset(Shapes.ring(r, around(r, 0.6), r), up(0.8))));
                c.particlesAt(ParticleSpec.transition(PETAL, LEAF, 1.6f), cast.ground.drape(center, Shapes.flower(r, 6, around(r, 0.3), 0)));
            }, target -> Cast.knock(target, center, cast.number("bloomKnockback"), 0.35));
            cast.play(t.build(), center);
        }

        private static Vec3 petalSpot(int i, double open) {
            double a = 2 * Math.PI * i / PETALS + (i >= PETALS ? Math.PI / PETALS : 0);
            double r = (i < PETALS ? 1.35 : 0.75) * open;
            return new Vec3(Math.cos(a) * r, i < PETALS ? 0.25 : 0.5, Math.sin(a) * r);
        }

        private static DisplayTransform petal(int i, double size, float tilt) {
            double a = 360.0 * i / PETALS + (i >= PETALS ? 180.0 / PETALS : 0);
            return DisplayTransform.IDENTITY.withScale(new Vec3(0.75 * size, 0.1, 1.2 * size)).withRotation((float) (90 - a), -tilt, 0);
        }
    }

    // ------------------------------------------------------------------ Ultimate

    /** Weltenbaum: Heilzone und Wurzelschläge; Gegner können den Stamm fällen. */
    private static final class WorldTree extends Power {
        private static final int CHARGE = 30;
        private static final int STRIKE_EVERY = 30;
        /** Krone: Versatz und Größe der Blattblöcke. */
        private static final double[][] CROWN = {{0, 7.6, 0, 2.8}, {1.9, 6.7, 0.4, 2.1}, {-1.8, 6.6, 0.8, 2.2}, {0.4, 6.5, -1.9, 2.1},
                {-0.5, 6.8, 1.9, 2}, {1.4, 7.9, -1.2, 1.7}, {-1.3, 8, -0.9, 1.7}, {0, 9.1, 0.2, 1.8}};

        WorldTree(PowerRuntime runtime) {
            super(runtime, "nature.world_tree", 3);
        }

        private static Vec3 spot(Cast cast) {
            Vec3 ahead = cast.origin.add(cast.heading().scale(2.5));
            double y = cast.host.groundY(cast.world, ahead, 2, 4);
            return Double.isNaN(y) ? cast.origin : new Vec3(ahead.x(), y, ahead.z());
        }

        @Override
        void cast(Cast cast) {
            Vec3 center = spot(cast);
            GroundMap ground = new GroundMap(cast.host, cast.world, center.y(), 5, 8);
            double radius = cast.radius("radius");
            int duration = Math.max(60, cast.scaledSeconds("durationSeconds"));
            int[] hits = {0};
            Map<UUID, Integer> strikes = new HashMap<>();
            List<DisplayHandle> tree = new ArrayList<>();
            EffectHandle[] life = new EffectHandle[1];
            cast.interruptibleFor(CHARGE);

            EffectTimeline.Builder t = timeline().sound(0, snd("block.wood.break", 2, 0.5, "block.beacon.activate", 1.6, 0.8,
                    "block.azalea_leaves.place@8", 2, 0.6, "block.wood.place@14", 2, 0.5, "block.azalea_leaves.place@20", 2, 0.7,
                    "ui.toast.challenge_complete@28", 0.6, 1.3));
            t.during(0, CHARGE + duration, (c, p, f) -> {
                double grow = Math.min(1, (f + 1.0) / CHARGE);
                grow(c, tree, grow, f, center);
                if (f % 4 == 0) {
                    Sigils.draw(c, ground, cast.crystal, center, radius, f * 0.012, Math.min(1, grow * 1.4));
                    c.particle(p("cherry_leaves", 5, 2.2, 0).visibleFromAfar(), up(6.5 * grow));
                    c.particle(p("spore_blossom_air", 3, 2, 0), up(4));
                }
                if (f < CHARGE) {
                    c.particles(ParticleSpec.transition(LEAF, MOSS, 1.6f).visibleFromAfar(), Shapes.spiral(1.5 - grow * 0.5, 8 * grow, 3, 26, f * 0.3));
                    return;
                }
                if (f == CHARGE) {
                    c.hitboxAt(center, 1.6, 5.5, attacker -> chop(cast, c, attacker, center, hits, life[0]));
                }
                int age = f - CHARGE;
                if (age % 10 == 5) {
                    for (LivingHandle ally : cast.host.allies(cast.player, cast.world, center, radius)) {
                        ally.heal(cast.number("healHeartsPerSecond") * cast.context.strength());
                        c.particleAt(p("heart"), ally.position().add(0, ally.height() + 0.3, 0));
                        c.particleAt(ParticleSpec.trail(PETAL, ally.center(), 14).count(3).spread(0.8), center.add(0, 6, 0));
                    }
                }
                if (age % STRIKE_EVERY == 10 && age < duration - 15) {
                    int limit = (int) cast.number("maxRootsPerTarget");
                    cast.foesInCircle(center, radius, 5).stream()
                            .filter(foe -> strikes.getOrDefault(foe.uuid(), 0) < limit)
                            .sorted(Comparator.comparingDouble(foe -> horizontal(foe, center))).limit(4)
                            .forEach(foe -> {
                                strikes.merge(foe.uuid(), 1, Integer::sum);
                                rootStrike(cast, center, foe);
                            });
                }
            });
            t.at(CHARGE + duration, c -> bloom(cast, c, center, radius));
            life[0] = cast.play(t.build(), center);
        }

        private static void grow(EffectCanvas c, List<DisplayHandle> tree, double grow, int f, Vec3 center) {
            if (f == 0) {
                for (int i = 0; i < 4; i++) {
                    tree.add(c.display(DisplaySpec.block(i == 0 ? "minecraft:oak_wood" : "minecraft:cherry_wood").scale(0.05), up(0.2)));
                }
                for (int i = 0; i < CROWN.length; i++) {
                    DisplaySpec leaf = DisplaySpec.block(i % 3 == 1 ? "minecraft:flowering_azalea_leaves" : "minecraft:cherry_leaves").scale(0.05);
                    tree.add(c.display(i == 0 ? leaf.glow(PETAL) : leaf, up(0.5)));
                }
                // Drei Laternen hängen in der Krone.
                for (int i = 0; i < 3; i++) {
                    tree.add(c.display(DisplaySpec.block("minecraft:shroomlight").scale(0.05).fullBright(), up(0.5)));
                }
            }
            if (f == 1) {
                for (int i = 0; i < 4; i++) {
                    double width = 1.5 - i * 0.2;
                    tree.get(i).moveTo(center.add(0, 0.8 + i * 1.6, 0), 16 + i * 3);
                    tree.get(i).transform(DisplayTransform.IDENTITY.withScale(new Vec3(width, 1.65, width)).withRotation(i * 20, 0, 0), 16 + i * 3);
                }
            }
            if (f == 12) {
                for (int i = 0; i < CROWN.length; i++) {
                    tree.get(4 + i).moveTo(center.add(CROWN[i][0], CROWN[i][1], CROWN[i][2]), 16);
                    tree.get(4 + i).transform(DisplayTransform.scaled(CROWN[i][3]).withRotation(i * 35, i * 8, 0), 16);
                }
                for (int i = 0; i < 3; i++) {
                    double a = i * 2.1;
                    tree.get(12 + i).moveTo(center.add(Math.cos(a) * 1.7, 5, Math.sin(a) * 1.7), 16);
                    tree.get(12 + i).transform(DisplayTransform.scaled(0.35), 16);
                }
            }
            if (f > 30 && f % 20 == 0) {
                // Die Krone atmet.
                for (int i = 0; i < CROWN.length; i++) {
                    double breath = 1 + 0.05 * (f / 20 % 2 == 0 ? 1 : -1);
                    tree.get(4 + i).transform(DisplayTransform.scaled(CROWN[i][3] * breath).withRotation(i * 35, i * 8, 0), 20);
                }
            }
        }

        private void rootStrike(Cast cast, Vec3 center, LivingHandle foe) {
            Vec3 at = foe.position();
            GroundMap ground = new GroundMap(cast.host, cast.world, at.y(), 3, 5);
            cast.play(timeline().during(0, 12, (c, p, f) -> {
                        // Die Wurzel kriecht sichtbar auf ihr Ziel zu.
                        Vec3 head = ground.snap(center.lerp(at, p));
                        c.particleAt(crumbs("minecraft:rooted_dirt", 6, 0.2, 0.02), head);
                        c.particleAt(ParticleSpec.dust(MOSS, 1.4f).count(3).spread(0.15), head);
                        c.particlesAt(ParticleSpec.dust(LEAF, 1f), ground.drape(at, Shapes.ring(1.3, 14, f * 0.2)));
                    })
                    .at(12, c -> {
                        c.soundAt(snd("block.rooted_dirt.break", 2, 0.5, "entity.evoker_fangs.attack", 1.2, 0.7), at);
                        c.particleAt(crumbs("minecraft:mangrove_roots", 30, 0.4, 0.15), at.add(0, 0.5, 0));
                        c.particlesAt(ParticleSpec.transition(LEAF, MOSS, 1.5f), Shapes.offset(Shapes.spiral(0.9, 2.4, 2, 30, 0), at));
                        for (LivingHandle hit : cast.foesInCircle(at, 1.3, 2.5)) {
                            cast.hurt(hit, cast.number("rootDamageHearts"));
                            bind(cast, hit, cast.control(hit, cast.scaledSeconds("rootSeconds")));
                        }
                    }).build(), at);
        }

        private void chop(Cast cast, EffectCanvas c, UUID attacker, Vec3 center, int[] hits, EffectHandle life) {
            boolean ally = cast.host.allies(cast.player, cast.world, center, 64).stream().anyMatch(a -> a.uuid().equals(attacker));
            int needed = (int) cast.number("hitsToFell");
            if (ally || life.isDone() || hits[0] >= needed) {
                return;
            }
            hits[0]++;
            c.soundAt(snd("block.wood.break", 1.6, 0.6 + 0.08 * hits[0]), center);
            c.particleAt(crumbs("minecraft:oak_wood", 24, 0.5, 0.1), center.add(0, 1.3, 0));
            runtime.platform.player(attacker).ifPresent(p -> runtime.hud.flash(p, "§aWeltenbaum: §f" + hits[0] + "/" + needed + " Schläge"));
            if (hits[0] >= needed) {
                life.cancel();
                runtime.hud.flash(cast.player, "§cDein Weltenbaum wurde gefällt!");
                cast.play(timeline().sound(0, snd("block.wood.break", 3, 0.5, "entity.zombie.break_wooden_door", 1.4, 0.6,
                        "block.azalea_leaves.break@6", 2.5, 0.6)).during(0, 14, Easing.EASE_IN, (k, p, f) -> {
                            k.particle(crumbs("minecraft:cherry_wood", 14, 0.5, 0.05), up(6 * (1 - p)));
                            k.particle(crumbs("minecraft:cherry_leaves", 26, 1.8, 0.05), up(7 * (1 - p)));
                        }).build(), center);
            }
        }

        private void bloom(Cast cast, EffectCanvas canvas, Vec3 center, double radius) {
            for (LivingHandle ally : cast.host.allies(cast.player, cast.world, center, radius)) {
                ally.addEffect("minecraft:absorption", cast.scaledSeconds("absorptionSeconds"), 0, true);
                canvas.particlesAt(ParticleSpec.dust(POLLEN, 1.1f), Shapes.offset(Shapes.spiral(0.8, 2, 2, 24, 0), ally.position()));
            }
            cast.play(timeline().sound(0, snd("item.totem.use", 0.8, 1.2, "entity.firework_rocket.large_blast", 1.6, 1.1,
                    "block.amethyst_block.chime@4", 2, 1.2)).during(0, 12, Easing.EASE_OUT, (c, p, f) -> {
                        if (f == 0) {
                            c.particle(ParticleSpec.flash(PETAL).visibleFromAfar(), up(7));
                            c.particle(p("totem_of_undying", 70, 1.2, 0.5).visibleFromAfar(), up(6.5));
                        }
                        c.particles(ParticleSpec.transition(PETAL, LEAF, 1.8f).visibleFromAfar(), Shapes.offset(Shapes.sphere(1 + 5 * p, 70), up(6.5)));
                        c.particles(p("cherry_leaves", 1, 0.3, 0), Shapes.offset(Shapes.ring(1 + radius * p, 24, f), up(5)));
                    }).build(), center);
        }
    }
}
