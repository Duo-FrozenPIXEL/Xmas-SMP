package de.xmassmp.power;

import de.xmassmp.effect.DisplayHandle;
import de.xmassmp.effect.DisplaySpec;
import de.xmassmp.effect.DisplayTransform;
import de.xmassmp.effect.Easing;
import de.xmassmp.effect.EffectCanvas;
import de.xmassmp.effect.EffectHandle;
import de.xmassmp.effect.ParticleSpec;
import de.xmassmp.effect.Shapes;
import de.xmassmp.platform.LivingHandle;
import de.xmassmp.util.Rgb;
import de.xmassmp.util.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Wind: Durchrasen, Hochschleudern, Blitze. */
final class WindPowers {

    private static final Rgb SNOW = Rgb.hex("#F2F7FF");
    private static final Rgb SKY = Rgb.hex("#9FD8FF");
    private static final Rgb STORM = Rgb.hex("#5A6B8C");
    private static final Rgb FLAME = Rgb.hex("#FF6A1F");
    private static final ParticleSpec AIR = ParticleSpec.transition(SNOW, SKY, 1.2f);

    private WindPowers() {
    }

    static List<Power> create(PowerRuntime runtime) {
        return List.of(new StormSlash(runtime), new HuntingTornado(runtime), new StormForm(runtime));
    }

    /** Blitz als Partikel, ohne Feuer und ohne Schaden. */
    private static void lightning(EffectCanvas c, Vec3 from, Vec3 to) {
        List<Vec3> bolt = Shapes.bolt(from, to, 7, 7, Math.min(1.1, to.subtract(from).length() * 0.15), c.random());
        c.particlesAt(ParticleSpec.dust(SNOW, 1.4f).visibleFromAfar(), bolt);
        c.particlesAt(Power.p("electric_spark", 1, 0.05, 0.02), bolt);
        c.particleAt(Power.p("electric_spark", 14, 0.3, 0.3), to);
    }

    /** Blitz springt von {@code source} auf die nächsten Gegner über. */
    private static void chain(Cast cast, LivingHandle source, double radius, int jumps, double hearts) {
        List<LivingHandle> next = new ArrayList<>();
        for (LivingHandle foe : cast.foes(source.center(), radius)) {
            if (!foe.uuid().equals(source.uuid()) && next.size() < jumps) {
                next.add(foe);
            }
        }
        if (next.isEmpty()) {
            return;
        }
        cast.play(Power.timeline().sound(0, Power.snd("entity.lightning_bolt.impact", 0.5, 1.8, "block.beacon.deactivate", 0.5, 2))
                .at(0, c -> next.forEach(foe -> lightning(c, source.center(), foe.center()))).build(), source.center());
        next.forEach(foe -> cast.hurt(foe, hearts));
    }

    // ------------------------------------------------------------------ Primär

    /** Zweimal durch den Gegner hindurch, dann reißt ihn der dritte Schnitt mit in die Luft und der Blitz trifft. */
    private static final class StormSlash extends Power {
        StormSlash(PowerRuntime runtime) {
            super(runtime, "wind.gust", 1);
        }

        @Override
        String problem(Cast cast) {
            return runtime.isRooted(cast.self) ? ROOTED : null;
        }

        @Override
        void cast(Cast cast) {
            LivingHandle target = cast.prey(cast.number("range"));
            if (target != null) {
                Hunt.mark(cast, target, 20, ParticleSpec.dust(SKY, 0.9f));
            }
            boolean finisher = cast.isFinisher();
            cast.play(timeline().sound(0, snd("entity.breeze.wind_burst", 1.2, 0.9 + 0.15 * cast.context.step(),
                    "item.trident.riptide_2", 0.6, 1.6)).at(0, c -> {
                        c.particle(p("gust_emitter_small"), up(0.8));
                        c.particles(p("cloud").speed(0.03), Shapes.offset(Shapes.ring(0.8, 14, 0), up(0.3)));
                    }).build(), cast.origin);
            Hunt.dash(cast, target, 1.75, finisher ? 9 : 8, !finisher, (c, at, dir, f) -> {
                c.particleAt(p("cloud", 3, 0.2, 0.02), at);
                Vec3 side = dir.cross(Vec3.UP);
                for (int s = -1; s <= 1; s += 2) {
                    double a = f * 1.1 + (s > 0 ? Math.PI : 0);
                    Vec3 swirl = side.scale(Math.cos(a) * 0.8).add(0, Math.sin(a) * 0.8, 0);
                    c.particlesAt(AIR, Shapes.line(at.add(swirl), at.add(swirl).subtract(dir.scale(1.6)), 7));
                }
            }, foe -> {
                cast.hurt(foe, cast.comboDamage() * (finisher ? 0.5 : 1));
                Hunt.slash(cast, foe.center(), cast.player.lookDirection(), 1.7, cast.context.step() % 2 == 0 ? 0.8 : -0.8, AIR);
                cast.play(timeline().sound(0, snd("entity.player.attack.sweep", 1.2, 1.3, "entity.breeze.hurt", 0.8, 1.4))
                        .at(0, c -> c.particle(p("small_gust", 3, 0.4, 0), Vec3.ZERO)).build(), foe.center());
                if (finisher) {
                    skyward(cast, foe);
                } else {
                    foe.push(new Vec3(0, 0.25, 0));
                }
            });
        }

        private void skyward(Cast cast, LivingHandle foe) {
            boolean free = cast.control(foe, 20) > 0;
            foe.setVelocity(new Vec3(0, free ? 0.95 : 0.4, 0));
            boolean[] joined = {false};
            cast.play(timeline().sound(0, snd("entity.breeze.jump", 1.4, 0.8, "item.trident.riptide_3", 0.7, 1.3))
                    .sound(11, snd("entity.lightning_bolt.thunder", 0.8, 1.5, "entity.lightning_bolt.impact", 1, 1.2))
                    .during(0, 11, (c, p, f) -> {
                        if (!joined[0]) {
                            // Nach dem Sturmangriff mit dem Gegner aufsteigen.
                            joined[0] = f >= 1;
                            cast.self.setVelocity(new Vec3(0, 0.9, 0));
                        }
                        c.particles(AIR, Shapes.offset(Shapes.funnel(0.4, 1.1, 2.4, 2, 20, -f * 0.7), up(-0.6)));
                        c.particle(p("cloud", 2, 0.3, 0.02), Vec3.ZERO);
                    })
                    .at(11, c -> {
                        if (cast.reachable(foe)) {
                            lightning(c, foe.center().add(0, 7, 0), foe.center());
                            c.particleAt(ParticleSpec.flash(SKY), foe.center());
                            cast.hurt(foe, cast.comboDamage() * 0.5);
                            foe.setVelocity(new Vec3(0, -0.9, 0));
                            chain(cast, foe, 4, 2, cast.comboDamage() * 0.3);
                        }
                    }).build(), foe::position);
        }
    }

    // ------------------------------------------------------------------ Sekundär

    /** Tornado, der seinem Opfer nachjagt, dazu Blitze auf der Waffe. In Glut wird er zum Feuertornado. */
    private static final class HuntingTornado extends Power {
        private static final double HEIGHT = 5.5;

        HuntingTornado(PowerRuntime runtime) {
            super(runtime, "wind.tornado", 2);
        }

        @Override
        void cast(Cast cast) {
            double pull = cast.radius("pullRadius");
            int duration = Math.max(20, cast.scaledSeconds("durationSeconds"));
            double speed = cast.number("speed");
            Vec3[] at = {cast.origin.add(cast.heading().scale(2))};
            LivingHandle[] target = {cast.prey(cast.number("range"))};
            boolean[] fire = {false};
            DisplayHandle[] debris = new DisplayHandle[4];
            String block = groundBlock(cast, cast.origin);
            String[] pieces = {block, "minecraft:oak_leaves", "minecraft:cobblestone", "minecraft:spruce_planks"};
            EffectHandle[] storm = new EffectHandle[1];

            runtime.arm(cast, new PowerRuntime.Weapon(cast.number("bonusHearts"), (foe, count) -> {
                target[0] = foe; // Wen du triffst, den jagt auch der Tornado.
                Hunt.slash(cast, foe.center(), cast.player.lookDirection(), 1.4, count % 2 == 0 ? 0.7 : -0.7, AIR);
                chain(cast, foe, 5, 2, cast.number("bonusHearts"));
            }));
            cast.self.addEffect("minecraft:speed", duration, 1, false);

            storm[0] = cast.play(timeline().sound(0, snd("entity.breeze.inhale", 1.6, 0.6, "item.elytra.flying", 0.4, 1.4,
                    "entity.breeze.wind_burst@6", 1.4, 0.6)).during(0, duration, (c, p, f) -> {
                        if (!cast.reachable(target[0])) {
                            target[0] = cast.prey(cast.number("range"));
                        }
                        chase(cast, at, target[0], speed);
                        Vec3 base = at[0];
                        if (!fire[0] && runtime.inZone(FirePowers.EMBER_ZONE, cast.world, base)) {
                            fire[0] = true;
                            c.soundAt(snd("entity.blaze.shoot", 2, 0.5, "item.firecharge.use", 1.5, 0.6), base);
                            c.particleAt(ParticleSpec.flash(FLAME).visibleFromAfar(), base.add(0, 2, 0));
                        }
                        draw(c, base, fire[0], f, Math.min(1, (f + 3) / 10.0) * Math.min(1, (duration - f) / 8.0), debris, pieces);
                        for (LivingHandle foe : cast.foesInCircle(base, pull, HEIGHT)) {
                            Vec3 in = base.subtract(foe.position());
                            Vec3 flat = new Vec3(in.x(), 0, in.z());
                            if (flat.length() > 0.8) {
                                foe.push(flat.normalize().scale(0.07));
                            }
                            if (f % 10 == 5 && flat.length() < pull * 0.75) {
                                cast.hurt(foe, cast.number("damageHeartsPerSecond") * 0.5);
                                foe.push(new Vec3(0, 0.18, 0));
                                if (fire[0]) {
                                    foe.ignite(30);
                                }
                            }
                        }
                        if (f % 4 == 0) {
                            Hunt.blade(cast, c, ParticleSpec.dust(SKY, 0.8f), p("electric_spark"), f);
                        }
                        if (f == duration - 1) {
                            explode(cast, base, pull, 0.6);
                        }
                    }).build(), cast.origin);

            cast.recast(duration, 1, () -> {
                storm[0].cancel();
                runtime.disarm(cast);
                for (DisplayHandle piece : debris) {
                    if (piece != null) {
                        piece.remove();
                    }
                }
                explode(cast, at[0], pull, 1);
                return true;
            });
        }

        private static void chase(Cast cast, Vec3[] at, LivingHandle target, double speed) {
            Vec3 goal = target != null ? target.position() : cast.player.position().add(cast.heading().scale(5));
            Vec3 to = goal.subtract(at[0]);
            Vec3 flat = new Vec3(to.x(), 0, to.z());
            Vec3 next = flat.length() < 0.3 ? at[0] : at[0].add(flat.normalize().scale(Math.min(speed, flat.length())));
            double y = cast.host.groundY(cast.world, next, 3, 5);
            at[0] = new Vec3(next.x(), Double.isNaN(y) ? next.y() : y, next.z());
        }

        private static void draw(EffectCanvas c, Vec3 base, boolean fire, int f, double grow, DisplayHandle[] debris, String[] pieces) {
            double height = HEIGHT * grow;
            ParticleSpec main = fire ? ParticleSpec.transition(FLAME, Rgb.hex("#FFD070"), 1.6f) : ParticleSpec.transition(SNOW, STORM, 1.6f);
            for (Vec3 v : Shapes.funnel(0.35, 2 * grow, height, 2.5, 36, f * -0.55)) {
                double sway = Math.sin(f * 0.15 + v.y() * 0.5) * 0.07 * v.y();
                c.particleAt(main, base.add(v).add(sway, 0, sway));
            }
            for (Vec3 v : Shapes.funnel(0.5, 2.4 * grow, height, 1.5, 7, f * -0.4)) {
                c.particleAt(p(fire ? "flame" : "cloud").speed(0.01), base.add(v));
            }
            c.particleAt(p("poof", 2, 0.5, 0.04), base.add(0, 0.2, 0));
            for (int i = 0; i < debris.length; i++) {
                double h = height * (i + 1) / (debris.length + 1);
                double r = 0.6 + h * 0.33;
                double a = -f * 0.4 + i * 2.5;
                Vec3 pos = base.add(Math.cos(a) * r, h, Math.sin(a) * r);
                if (f == 0) {
                    debris[i] = c.displayAt(DisplaySpec.block(pieces[i]).scale(0.36), pos);
                } else {
                    debris[i].moveTo(pos, 2);
                    if (f % 4 == 0) {
                        debris[i].transform(DisplayTransform.scaled(0.36).withRotation(f * 23, f * 17, f * 11), 4);
                    }
                }
            }
            if (f % 16 == 0) {
                c.soundAt(snd("entity.breeze.idle_air", 1.4, 0.6, "entity.phantom.flap", 0.8, 0.5), base);
            }
        }

        private void explode(Cast cast, Vec3 base, double radius, double power) {
            for (LivingHandle foe : cast.foesInCircle(base, radius, HEIGHT)) {
                cast.hurt(foe, cast.number("burstDamageHearts") * power);
                foe.push(new Vec3(0, cast.control(foe, 20) > 0 ? 0.85 * power : 0.3, 0));
            }
            cast.play(timeline().sound(0, snd("entity.breeze.wind_burst", 1.8, 0.6, "entity.generic.explode", 0.6, 1.4))
                    .during(0, 8, Easing.EASE_OUT, (c, p, f) -> {
                        if (f == 0) {
                            c.particle(p("gust_emitter_large"), up(1));
                        }
                        c.particles(ParticleSpec.transition(SNOW, STORM, 1.7f), Shapes.offset(Shapes.ring(0.5 + (radius + 1) * p, 34, f * 0.3), up(0.4 + 2 * p)));
                        c.particles(p("cloud").speed(0.02), Shapes.offset(Shapes.sphere(0.5 + radius * p, 20), up(1.5)));
                    }).build(), base);
        }
    }

    // ------------------------------------------------------------------ Ultimate

    /** Sturmgott: rasend schnell, springt in der Luft, Blitze jagen das Opfer und springen bei Treffern über. */
    private static final class StormForm extends FormPower {
        StormForm(PowerRuntime runtime) {
            super(runtime, "wind.storm_eye");
        }

        @Override
        void gather(Cast cast, EffectCanvas c, double p, int f) {
            if (f == 0) {
                c.sound(snd("entity.breeze.inhale", 2, 0.5, "weather.rain.above", 1, 0.6, "entity.breeze.charge@6", 1.5, 0.7));
            }
            c.particles(AIR, Shapes.offset(Shapes.funnel(2.2 - 1.6 * p, 0.5, 2.6, 2, 26, -f * 0.6), up(0)));
            c.particle(p("electric_spark", 4, 0.5, 0.2), up(1));
        }

        @Override
        void transform(Body body) {
            Vec3 at = body.cast.player.position();
            body.cast.play(timeline().sound(0, snd("entity.lightning_bolt.thunder", 1.4, 1.2, "entity.lightning_bolt.impact", 1.4, 0.9))
                    .during(0, 8, Easing.EASE_OUT, (c, p, f) -> {
                        if (f % 3 == 0) {
                            lightning(c, at.add(0, 9, 0), at.add(0, 0.5, 0));
                        }
                        if (f == 0) {
                            c.particle(ParticleSpec.flash(SKY).visibleFromAfar(), up(1));
                            c.particle(p("gust_emitter_large"), up(1));
                        }
                        c.particles(AIR, Shapes.offset(Shapes.ring(0.5 + 4 * p, 30, 0), up(0.3)));
                    }).build(), at);
        }

        @Override
        List<Boost> boosts() {
            return List.of(new Boost("minecraft:movement_speed", 0.4, true), new Boost("minecraft:attack_speed", 0.25, true),
                    new Boost("minecraft:attack_damage", 0.15, true), new Boost("minecraft:step_height", 0.6, false));
        }

        @Override
        boolean flies() {
            return true;
        }

        @Override
        void onFlap(Body body) {
            body.cast.play(timeline().sound(0, snd("entity.breeze.jump", 1.2, 1.2)).during(0, 6, Easing.EASE_OUT, (c, p, f) -> {
                if (f == 0) {
                    c.particle(p("gust"), Vec3.ZERO);
                }
                c.particles(AIR, Shapes.ring(0.4 + 1.5 * p, 18, 0));
            }).build(), body.cast.player.position());
        }

        @Override
        void live(Body body, EffectCanvas c, int f) {
            Cast cast = body.cast;
            Vec3 cloud = cast.player.position().add(0, 3.4, 0);
            if (f % 3 == 0) {
                c.particleAt(p("cloud", 5, 0.7, 0.01).spread(0.8, 0.15, 0.8), cloud);
                c.particlesAt(ParticleSpec.transition(SNOW, STORM, 1.5f), Shapes.offset(Shapes.ring(1.1, 10, f * 0.2), cloud));
                c.particles(AIR, Shapes.offset(Shapes.orbit(0.95, 8, f * 0.5, 0.9, f * 0.2), up(1)));
            }
            if (f % 5 == 0) {
                c.particle(p("electric_spark", 3, 0.4, 0.15), up(1));
                Hunt.blade(cast, c, ParticleSpec.dust(SNOW, 0.9f), p("electric_spark"), f);
            }
            int every = Math.max(10, cast.seconds("boltSeconds"));
            if (f % every == every / 2) {
                LivingHandle target = cast.prey(cast.number("boltRange"));
                if (target != null) {
                    bolt(cast, target);
                }
            }
        }

        /** Kurze Ansage am Ziel, dann schlägt der Blitz dort ein, wo es gerade ist. */
        private void bolt(Cast cast, LivingHandle target) {
            Hunt.mark(cast, target, 8, ParticleSpec.dust(SNOW, 1f));
            cast.play(timeline().sound(8, snd("entity.lightning_bolt.impact", 1, 1.4, "entity.lightning_bolt.thunder", 0.4, 1.8)).at(8, c -> {
                if (cast.reachable(target)) {
                    lightning(c, cast.player.position().add(0, 3.4, 0), target.center());
                    cast.hurt(target, cast.number("boltDamageHearts"));
                }
            }).build(), target::center);
        }

        @Override
        void strike(Body body, LivingHandle target, int count) {
            Cast cast = body.cast;
            Hunt.slash(cast, target.center(), cast.player.lookDirection(), 1.8, count % 2 == 0 ? 0.8 : -0.8, AIR);
            chain(cast, target, 6, 3, cast.number("splashDamageHearts"));
            if (count % 4 == 0) {
                target.push(new Vec3(0, cast.control(target, 20) > 0 ? 0.8 : 0.25, 0));
                cast.play(timeline().sound(0, snd("entity.breeze.wind_burst", 1.2, 1.1))
                        .at(0, c -> c.particle(p("gust_emitter_small"), Vec3.ZERO)).build(), target.center());
            }
        }

        @Override
        void finale(Body body) {
            Cast cast = body.cast;
            List<LivingHandle> foes = cast.foes(cast.self.center(), cast.radius("finaleRadius"));
            foes.forEach(foe -> foe.push(new Vec3(0, cast.control(foe, 20) > 0 ? 0.9 : 0.3, 0)));
            cast.play(timeline().sound(0, snd("entity.breeze.wind_burst", 2, 0.6))
                    .sound(12, snd("entity.lightning_bolt.thunder", 2, 0.9, "entity.lightning_bolt.impact", 2, 0.8))
                    .during(0, 12, (c, p, f) -> c.particles(AIR, Shapes.offset(Shapes.ring(1 + 5 * p, 30, f * 0.3), up(0.4 + p))))
                    .at(12, c -> foes.stream().filter(cast::reachable).forEach(foe -> {
                        lightning(c, foe.center().add(0, 8, 0), foe.center());
                        cast.hurt(foe, cast.number("finaleDamageHearts"));
                        foe.setVelocity(new Vec3(0, -1, 0));
                    })).build(), cast.player::position);
        }
    }
}
