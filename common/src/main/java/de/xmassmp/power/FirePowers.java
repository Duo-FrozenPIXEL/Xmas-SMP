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

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Feuer: Tempo und Explosionen. */
final class FirePowers {

    /** Element-Name glühender Flächen; ein Tornado darin wird zum Feuertornado. */
    static final String EMBER_ZONE = "ember";

    private static final Rgb WHITE_HOT = Rgb.hex("#FFF3B0");
    private static final Rgb GOLD = Rgb.hex("#FFB400");
    private static final Rgb EMBER = Rgb.hex("#FF3B1F");
    private static final ParticleSpec HEAT = ParticleSpec.transition(WHITE_HOT, EMBER, 1.4f);

    private FirePowers() {
    }

    static List<Power> create(PowerRuntime runtime) {
        return List.of(new PhoenixRush(runtime), new SunBlade(runtime), new PhoenixForm(runtime));
    }

    /** Explosion mit Blitz, Rauchring und Glutregen. */
    private static void burst(EffectTimeline.Builder timeline, int start, double size) {
        timeline.during(start, 6, Easing.EASE_OUT, (c, p, f) -> {
            if (f == 0) {
                c.particle(ParticleSpec.flash(GOLD).visibleFromAfar(), Power.up(1));
                c.particle(Power.p("explosion", (int) Math.ceil(3 * size), 0.5 * size, 0).visibleFromAfar(), Power.up(0.8));
                c.particle(Power.p("lava", (int) (12 * size), 0.6 * size, 0), Power.up(0.5));
                c.particle(Power.p("flame", (int) (40 * size), 0.4 * size, 0.18), Power.up(0.6));
            }
            c.particles(ParticleSpec.transition(WHITE_HOT, EMBER, 1.8f),
                    Shapes.sphere(0.4 + 1.6 * size * p, (int) (30 * size)));
            c.particles(Power.p("campfire_cosy_smoke").speed(0.01),
                    Shapes.offset(Shapes.ring(0.5 + 1.2 * size * p, 6, f), Power.up(0.4)));
        });
    }

    /** Kleiner Feuerknall am Ziel. */
    private static void spark(Cast cast, Vec3 at, double size) {
        EffectTimeline.Builder t = Power.timeline().sound(0, Power.snd("entity.generic.explode", 0.6, 1.5, "entity.blaze.hurt", 0.6, 1.4));
        burst(t, 0, size);
        cast.play(t.build(), at.add(0, -0.9, 0));
    }

    private static void wings(Cast cast, EffectCanvas c, double span, double flap) {
        Vec3 heading = cast.heading();
        c.particles(HEAT, Shapes.orient(Shapes.offset(Shapes.wings(span, flap, 9), Power.up(1.35)), heading));
        c.particles(Power.p("small_flame"), Shapes.orient(Shapes.offset(Shapes.wings(span * 0.7, flap, 5), Power.up(1.3)), heading));
    }

    // ------------------------------------------------------------------ Primär

    /** Zwei Flammenstürme auf den Gegner, dann hoch in die Luft und als Phönix auf ihn herab. */
    private static final class PhoenixRush extends Power {
        private static final int RISE = 8;

        PhoenixRush(PowerRuntime runtime) {
            super(runtime, "fire.flame_burst", 1);
        }

        @Override
        String problem(Cast cast) {
            return runtime.isRooted(cast.self) ? ROOTED : null;
        }

        @Override
        void cast(Cast cast) {
            LivingHandle target = cast.prey(cast.number("range"));
            if (target != null) {
                Hunt.mark(cast, target, 24, ParticleSpec.dust(GOLD, 0.9f));
            }
            if (cast.isFinisher()) {
                dive(cast, target);
                return;
            }
            cast.play(timeline().sound(0, snd("entity.blaze.shoot", 1.1, 0.9 + 0.2 * cast.context.step(), "item.firecharge.use", 1, 1.1,
                    "entity.ender_dragon.flap", 0.7, 1.5)).at(0, c -> {
                        c.particles(p("flame").speed(0.05), Shapes.offset(Shapes.ring(0.9, 18, 0), up(0.2)));
                        c.particle(p("lava", 6, 0.3, 0), up(0.3));
                    }).build(), cast.origin);
            Hunt.dash(cast, target, 1.45, 9, false, (c, at, dir, f) -> {
                wings(cast, c, 1.3, Math.sin(f * 0.9));
                c.particleAt(p("flame", 8, 0.3, 0.03), at);
                c.particlesAt(HEAT, Shapes.offset(Shapes.orbit(0.8, 8, f * 0.8, 1.3, f * 0.5), at));
            }, foe -> {
                cast.hurt(foe, cast.comboDamage());
                foe.ignite(cast.scaledSeconds("burnSeconds"));
                foe.push(new Vec3(0, 0.22, 0));
                spark(cast, foe.center(), 0.5);
                Hunt.slash(cast, foe.center(), cast.player.lookDirection(), 1.5, cast.context.step() % 2 == 0 ? 0.6 : -0.6, HEAT);
            });
        }

        private void dive(Cast cast, LivingHandle target) {
            EffectHandle[] flight = new EffectHandle[1];
            runtime.preventFall(cast.player.uuid(), 140);
            cast.play(timeline().sound(0, snd("entity.phantom.swoop", 1.3, 0.7, "entity.ender_dragon.flap", 1.2, 1.1,
                    "entity.blaze.shoot@8", 1.4, 0.5)).build(), cast.player::position);
            flight[0] = cast.play(timeline().during(0, 50, (c, p, f) -> {
                if (f < RISE) {
                    cast.self.setVelocity(cast.heading().scale(0.35).add(0, 0.95 - f * 0.05, 0));
                    wings(cast, c, 2.4, 1 - f * 0.25);
                    return;
                }
                Vec3 here = cast.self.center();
                Vec3 to = cast.reachable(target) ? target.center().subtract(here) : cast.heading().scale(0.8).add(0, -1, 0);
                Vec3 dir = to.length() < 0.2 ? new Vec3(0, -1, 0) : to.normalize();
                cast.self.setVelocity(dir.scale(1.7));
                wings(cast, c, 1.2, -1);
                for (Vec3 v : Shapes.funnel(0.2, 1.2, 1.8, 2, 16, f * 0.8)) {
                    c.particle(p("flame").speed(0.01), v.add(0, 0.2, 0));
                }
                c.particle(p("lava", 2, 0.3, 0), up(0.6));
                boolean contact = cast.reachable(target) && to.length() < 2;
                if (contact || f > RISE + 3 && (cast.self.isOnGround() || cast.self.isInWater()) || f == 49) {
                    flight[0].cancel();
                    impact(cast);
                }
            }).build(), cast.player::position);
        }

        private void impact(Cast cast) {
            Vec3 center = cast.player.position();
            GroundMap ground = new GroundMap(cast.host, cast.world, center.y(), 3, 5);
            double radius = cast.radius("radius");
            cast.self.setVelocity(new Vec3(0, 0.35, 0));
            runtime.addZone(EMBER_ZONE, cast.world, center, radius, 80);
            EffectTimeline.Builder t = timeline().sound(0, snd("entity.generic.explode", 1.2, 0.8, "entity.blaze.shoot", 1.3, 0.5,
                    "item.totem.use", 0.35, 1.6));
            burst(t, 0, 1.4);
            t.at(0, c -> Sigils.draw(c, ground, cast.crystal, center, radius, 0, 1));
            wave(t, 0, 5, cast, center, radius, 3, (c, r) -> {
                c.particlesAt(p("flame", 1, 0.05, 0.04), ground.drape(center, Shapes.ring(r, around(r, 0.3), r * 0.4)));
                c.particlesAt(HEAT, ground.drape(center, Shapes.offset(Shapes.ring(r, around(r, 0.5), 0), up(0.45))));
            }, foe -> {
                cast.hurt(foe, cast.comboDamage());
                foe.ignite(cast.scaledSeconds("burnSeconds"));
                Cast.knock(foe, center, 0.35, 0.45);
            });
            cast.play(t.build(), center);
        }
    }

    // ------------------------------------------------------------------ Sekundär

    /** Glühende Waffe: jeder dritte Treffer explodiert. Nochmal drücken wirft sie als verfolgende Sonnenlanze. */
    private static final class SunBlade extends Power {
        SunBlade(PowerRuntime runtime) {
            super(runtime, "fire.meteor", 2);
        }

        @Override
        void cast(Cast cast) {
            int duration = Math.max(40, cast.scaledSeconds("durationSeconds"));
            EffectHandle[] glow = new EffectHandle[1];
            int[] heat = {0};
            runtime.arm(cast, new PowerRuntime.Weapon(cast.number("bonusHearts"), (foe, count) -> {
                heat[0] = count % 3;
                Hunt.slash(cast, foe.center(), cast.player.lookDirection(), 1.3, count % 2 == 0 ? 0.7 : -0.7, HEAT);
                if (heat[0] == 0) {
                    spark(cast, foe.center(), 0.9);
                    cast.hurt(foe, cast.number("explosionDamageHearts"));
                    FormPower.splash(cast, foe.center(), cast.radius("explosionRadius"), cast.number("explosionDamageHearts"), foe,
                            other -> other.ignite(40));
                }
            }));
            cast.self.addEffect("minecraft:speed", duration, 0, false);
            glow[0] = cast.play(timeline().sound(0, snd("item.firecharge.use", 1.2, 0.6, "block.beacon.power_select", 1, 1.4,
                    "entity.blaze.ambient", 1, 0.7)).during(0, duration, (c, p, f) -> {
                        Hunt.blade(cast, c, ParticleSpec.transition(WHITE_HOT, EMBER, 0.9f), p("flame"), f);
                        // Aufgeladene Hitze kreist als Funken um den Anwender
                        for (int i = 0; i < heat[0]; i++) {
                            c.particle(p("small_flame"), Shapes.orbitPoint(0.9, f * 0.3 + i * Math.PI, 0.3, 0).add(0, 1, 0));
                        }
                        if (f < 6) {
                            c.particles(HEAT, Shapes.offset(Shapes.ring(1.6 - 0.2 * f, 20, f * 0.4), up(0.3 + 0.25 * f)));
                        }
                    }).build(), cast.player::position);
            cast.recast(duration, 1, () -> {
                glow[0].cancel();
                runtime.disarm(cast);
                lance(cast);
                return true;
            });
        }

        private void lance(Cast cast) {
            LivingHandle target = cast.prey(cast.number("range"));
            if (target != null) {
                Hunt.mark(cast, target, 30, ParticleSpec.dust(EMBER, 1f));
            }
            Vec3 from = cast.player.eyePosition().add(cast.player.lookDirection().scale(0.8));
            DisplayHandle[] orb = new DisplayHandle[1];
            cast.play(timeline().sound(0, snd("item.trident.throw", 1.3, 0.6, "entity.ghast.shoot", 1, 0.8)).build(), from);
            Hunt.homing(cast, from, cast.player.lookDirection(), target, 1.15, 0.3, 45, (c, at, dir, f) -> {
                if (f == 0) {
                    orb[0] = c.displayAt(DisplaySpec.block("minecraft:shroomlight").scale(0.55).fullBright().glow(GOLD), at);
                } else {
                    orb[0].moveTo(at, 1);
                    if (f % 2 == 0) {
                        orb[0].transform(DisplayTransform.scaled(0.55).withRotation(f * 40, f * 25, 0), 2);
                    }
                }
                c.particleAt(p("flame", 10, 0.2, 0.02), at);
                c.particlesAt(HEAT, Shapes.line(at, at.subtract(dir.scale(1.6)), 8));
                c.particlesAt(ParticleSpec.dust(GOLD, 0.9f), Shapes.offset(Shapes.orbit(0.8, 8, f * 0.8, 1.1, f * 0.4), at));
            }, (at, foe) -> {
                if (orb[0] != null) {
                    orb[0].remove();
                }
                spark(cast, at, 1.4);
                runtime.addZone(EMBER_ZONE, cast.world, at, 4, 80);
                if (foe != null) {
                    cast.hurt(foe, cast.number("lanceDamageHearts"));
                    foe.ignite(60);
                }
                FormPower.splash(cast, at, cast.radius("explosionRadius"), cast.number("lanceDamageHearts") * 0.5, foe, other -> other.ignite(40));
            });
        }
    }

    // ------------------------------------------------------------------ Ultimate

    /** Phönixgestalt: Flügelschläge in der Luft, explodierende Treffer, jagende Glutfedern. */
    private static final class PhoenixForm extends FormPower {
        PhoenixForm(PowerRuntime runtime) {
            super(runtime, "fire.inferno_sun");
        }

        @Override
        void gather(Cast cast, EffectCanvas c, double p, int f) {
            if (f == 0) {
                c.sound(snd("entity.blaze.ambient", 2, 0.5, "block.beacon.activate", 1.6, 0.8, "entity.phantom.ambient@8", 1.5, 0.6));
            }
            c.particles(HEAT, Shapes.offset(Shapes.spiral(1.9 - 1.3 * p, 2.4, 2, 24, f * 0.5), up(0.1)));
            c.particle(p("flame", 6, 0.5, 0.03), up(0.4));
        }

        @Override
        void transform(Body body) {
            EffectTimeline.Builder t = timeline().sound(0, snd("entity.ender_dragon.growl", 0.7, 1.8, "entity.generic.explode", 1, 0.9,
                    "item.totem.use", 0.7, 1.2));
            burst(t, 0, 1.7);
            body.cast.play(t.build(), body.cast.player.position());
            body.cast.self.push(new Vec3(0, 0.55, 0));
        }

        @Override
        List<Boost> boosts() {
            return List.of(new Boost("minecraft:movement_speed", 0.25, true), new Boost("minecraft:attack_damage", 0.2, true),
                    new Boost("minecraft:gravity", -0.35, true));
        }

        @Override
        boolean flies() {
            return true;
        }

        @Override
        void onFlap(Body body) {
            body.cast.play(timeline().sound(0, snd("entity.ender_dragon.flap", 1, 1.3, "entity.blaze.shoot", 0.4, 1.6))
                    .during(0, 6, (c, p, f) -> {
                        wings(body.cast, c, 2.8, 1 - 2 * p);
                        c.particle(p("flame", 6, 0.4, 0.05), up(0.1));
                    }).build(), body.cast.player::position);
        }

        @Override
        void live(Body body, EffectCanvas c, int f) {
            Cast cast = body.cast;
            if (f % 2 == 0) {
                wings(cast, c, 2.2, Math.sin(f * 0.35));
                c.particle(p("flame", 2, 0.25, 0.01), up(0.2));
            }
            if (f % 5 == 0) {
                Hunt.blade(cast, c, HEAT, p("flame"), f);
            }
            int every = Math.max(10, cast.seconds("featherSeconds"));
            if (f % every == every / 2) {
                LivingHandle target = cast.prey(cast.number("featherRange"));
                if (target != null) {
                    feather(cast, target, f / every % 2 == 0 ? 1 : -1);
                }
            }
        }

        private void feather(Cast cast, LivingHandle target, int side) {
            Vec3 from = beside(cast, side * 1.2, -0.3, 1.9);
            cast.play(timeline().sound(0, snd("entity.blaze.shoot", 0.7, 1.7, "entity.phantom.flap", 0.8, 1.6)).build(), from);
            Hunt.homing(cast, from, cast.heading().scale(0.4).add(cast.heading().cross(Vec3.UP).scale(side)).add(0, 0.6, 0), target,
                    0.95, 0.12, 40, (c, at, dir, f) -> {
                        c.particlesAt(HEAT, Shapes.line(at, at.subtract(dir.scale(0.9)), 5));
                        c.particleAt(p("small_flame", 2, 0.05, 0.01), at);
                    }, (at, foe) -> {
                        if (foe != null) {
                            cast.hurt(foe, cast.number("featherDamageHearts"));
                            foe.ignite(30);
                        }
                        spark(cast, at, 0.35);
                    });
        }

        @Override
        void strike(Body body, LivingHandle target, int count) {
            Cast cast = body.cast;
            target.ignite(40);
            spark(cast, target.center(), 0.6);
            splash(cast, target.center(), 2.8, cast.number("splashDamageHearts"), target, other -> other.ignite(40));
        }

        @Override
        void finale(Body body) {
            Cast cast = body.cast;
            double radius = cast.radius("finaleRadius");
            Set<UUID> hit = new HashSet<>();
            EffectTimeline.Builder t = timeline().sound(0, snd("entity.generic.explode", 1.6, 0.6, "entity.phantom.death", 1.4, 0.6,
                    "entity.firework_rocket.large_blast", 1.6, 0.8));
            burst(t, 0, 2);
            // Die Supernova folgt dem Anwender.
            t.during(0, 8, Easing.EASE_OUT, (c, p, f) -> {
                double r = 0.6 + radius * p;
                c.particles(ParticleSpec.transition(WHITE_HOT, EMBER, 2.2f).visibleFromAfar(), Shapes.offset(Shapes.sphere(r, 70), up(1)));
                c.particles(p("flame").speed(0.02), Shapes.offset(Shapes.orbit(r, 30, f, 0.4, f), up(1)));
                for (LivingHandle foe : cast.foes(cast.self.center(), r)) {
                    if (hit.add(foe.uuid())) {
                        cast.hurt(foe, cast.number("finaleDamageHearts"));
                        foe.ignite(60);
                        Cast.knock(foe, cast.player.position(), 0.7, 0.45);
                    }
                }
            });
            cast.play(t.build(), cast.player::position);
        }
    }
}
