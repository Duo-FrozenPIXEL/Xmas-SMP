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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Wind: Mobilität und das Spiel mit der Position der Gegner. */
final class WindPowers {

    private static final Rgb SNOW = Rgb.hex("#F2F7FF");
    private static final Rgb SKY = Rgb.hex("#9FD8FF");
    private static final Rgb STORM = Rgb.hex("#5A6B8C");
    private static final Rgb FLAME = Rgb.hex("#FF6A1F");

    private WindPowers() {
    }

    static List<Power> create(PowerRuntime runtime) {
        return List.of(new EchoGust(runtime), new SteeredTornado(runtime), new StormEye(runtime));
    }

    /** Blitz als Partikel, ohne Feuer und ohne Schaden. */
    private static void lightning(EffectCanvas c, Vec3 from, Vec3 to) {
        List<Vec3> bolt = Shapes.bolt(from, to, 7, 7, 1.1, c.random());
        c.particlesAt(ParticleSpec.dust(SNOW, 1.6f).visibleFromAfar(), bolt);
        c.particlesAt(Power.p("electric_spark", 1, 0.05, 0.02).visibleFromAfar(), bolt);
        c.particleAt(ParticleSpec.flash(SKY).visibleFromAfar(), to);
    }

    // ------------------------------------------------------------------ Primär

    /** Sturmsprung mit Druckwelle; am Start bleibt ein Windecho, zu dem man zurückkehren kann. */
    private static final class EchoGust extends Power {
        EchoGust(PowerRuntime runtime) {
            super(runtime, "wind.gust", 1);
        }

        @Override
        String problem(Cast cast) {
            return runtime.isRooted(cast.self) ? ROOTED : null;
        }

        @Override
        void cast(Cast cast) {
            Vec3 dir = cast.heading();
            double lift = Math.max(0.3, Math.min(0.75, 0.35 + cast.player.lookDirection().y() * 0.6));
            cast.self.setVelocity(dir.scale(1.55).add(0, lift, 0));
            runtime.preventFall(cast.player.uuid(), 80);
            blast(cast, cast.origin, dir, 1);

            int echoTicks = cast.seconds("echoSeconds");
            EffectHandle[] echo = new EffectHandle[1];
            echo[0] = cast.play(timeline().during(0, echoTicks, (c, p, f) -> {
                if (f % 3 == 0) {
                    c.particles(ParticleSpec.transition(SNOW, SKY, 0.7f), Shapes.orient(Shapes.silhouette(), dir));
                    c.particles(p("cloud"), Shapes.ring(0.7, 4, f * 0.2));
                }
                // Der Ring läuft wie eine Uhr ab.
                c.particles(ParticleSpec.dust(SKY, 0.9f), Shapes.offset(Shapes.arc(0.9, 0, 2 * Math.PI * (1 - p) + 0.1,
                        (int) (18 * (1 - p)) + 2), up(0.1)));
            }).build(), cast.origin);

            // Schweif am Anwender
            cast.play(timeline().during(0, 14, (c, p, f) -> {
                c.particle(p("cloud", 3, 0.2, 0.02), up(0.9));
                c.particles(ParticleSpec.dust(SKY, 0.9f), Shapes.offset(Shapes.orbit(0.8, 8, f * 0.8, 1.2, f * 0.4), up(1)));
            }).build(), cast.player::position);

            cast.recast(echoTicks, 1, () -> {
                if (runtime.isRooted(cast.self) || !cast.host.canStand(cast.world, cast.origin)
                        || !cast.player.world().equals(cast.world)) {
                    return false;
                }
                echo[0].cancel();
                Vec3 from = cast.player.position();
                cast.self.teleport(cast.origin, null);
                cast.self.resetFall();
                cast.play(timeline().sound(0, snd("entity.breeze.jump", 1.2, 1.3, "entity.enderman.teleport", 0.5, 1.8))
                        .during(0, 6, Easing.EASE_OUT, (c, p, f) -> {
                            if (f == 0) {
                                Vec3 a = from.add(0, 1, 0);
                                Vec3 b = cast.origin.add(0, 1, 0);
                                c.particlesAt(p("cloud"), Shapes.line(a, b, 20));
                                for (Vec3 v : Shapes.spiral(0.8, 1.8, 2, 20, 0)) {
                                    c.particleAt(ParticleSpec.trail(SKY, cast.origin.add(v), 8), from.add(v));
                                }
                            }
                            c.particles(ParticleSpec.dust(SNOW, 1f), Shapes.offset(Shapes.ring(0.4 + 1.6 * p, 20, 0), up(0.3 + p)));
                        }).build(), cast.origin);
                blast(cast, cast.origin, cast.heading(), 0.6);
                return true;
            });
        }

        /** Kegel aus Windringen; trifft jeden Gegner darin einmal. */
        private void blast(Cast cast, Vec3 from, Vec3 dir, double power) {
            double range = cast.radius("range") * (power < 1 ? 0.8 : 1);
            Vec3 chest = from.add(0, 1, 0);
            Vec3 side = dir.cross(Vec3.UP);
            Set<UUID> hit = new HashSet<>();
            cast.play(timeline().sound(0, snd("entity.breeze.wind_burst", 1.4, 0.9, "entity.breeze.shoot", 1, 0.8,
                    "item.trident.riptide_2@2", 0.6, 1.5)).during(0, 8, Easing.EASE_OUT, (c, p, f) -> {
                        double distance = Math.max(0.5, range * p);
                        double width = 0.5 + distance * 0.45;
                        Vec3 center = chest.add(dir.scale(distance));
                        if (f == 0) {
                            c.particleAt(p("gust_emitter_small"), chest.add(dir));
                        }
                        for (Vec3 v : Shapes.ring(width, around(width, 0.4), f * 0.5)) {
                            Vec3 at = center.add(side.scale(v.x())).add(0, v.z(), 0);
                            c.particleAt(ParticleSpec.transition(SNOW, SKY, 1.2f), at);
                            if (c.random().nextInt(3) == 0) {
                                c.particleAt(p("cloud").speed(0.01), at);
                            }
                        }
                        c.particleAt(p("small_gust", 2, width * 0.5, 0), center);
                        for (LivingHandle target : cast.foes(chest, distance + 1)) {
                            Vec3 to = target.center().subtract(chest);
                            boolean inside = to.length() < 1.5 || to.normalize().dot(dir) > 0.75;
                            if (inside && cast.host.clearPath(cast.world, chest, target.center()) && hit.add(target.uuid())) {
                                cast.hurt(target, cast.number("damageHearts") * power);
                                double push = cast.number("knockback") * power;
                                target.push(dir.scale(push).add(0, 0.4, 0));
                            }
                        }
                    }).build(), from);
        }
    }

    // ------------------------------------------------------------------ Sekundär

    /** Tornado, der dem Blick folgt. In einer Glutfläche wird er zum Feuertornado. */
    private static final class SteeredTornado extends Power {
        private static final double SPEED = 0.36;
        private static final double HEIGHT = 7;

        SteeredTornado(PowerRuntime runtime) {
            super(runtime, "wind.tornado", 2);
        }

        @Override
        void cast(Cast cast) {
            double pull = cast.radius("pullRadius");
            int duration = Math.max(20, cast.scaledSeconds("durationSeconds"));
            Vec3[] at = {cast.origin.add(cast.heading().scale(2.5))};
            boolean[] fire = {false};
            Map<UUID, Integer> held = new HashMap<>();
            DisplayHandle[] debris = new DisplayHandle[5];
            String block = groundBlock(cast, cast.origin);
            String[] pieces = {block, "minecraft:oak_leaves", "minecraft:cobblestone", "minecraft:spruce_planks", block};

            EffectTimeline.Builder t = timeline().sound(0, snd("entity.breeze.inhale", 1.6, 0.6, "item.elytra.flying", 0.5, 1.4,
                    "entity.breeze.wind_burst@6", 1.4, 0.6));
            t.during(0, duration, (c, p, f) -> {
                steer(cast, at);
                Vec3 base = at[0];
                boolean burning = runtime.inZone(FirePowers.EMBER_ZONE, cast.world, base);
                if (burning && !fire[0]) {
                    fire[0] = true;
                    c.soundAt(snd("entity.blaze.shoot", 2, 0.5, "item.firecharge.use", 1.5, 0.6), base);
                    c.particleAt(ParticleSpec.flash(FLAME).visibleFromAfar(), base.add(0, 2, 0));
                }
                double grow = Math.min(1, (f + 3) / 14.0) * Math.min(1, (duration - f) / 10.0);
                double height = HEIGHT * grow;
                ParticleSpec main = fire[0] ? ParticleSpec.transition(FLAME, Rgb.hex("#FFD070"), 1.7f)
                        : ParticleSpec.transition(SNOW, STORM, 1.7f);
                for (Vec3 v : Shapes.funnel(0.35, 2.4 * grow, height, 2.5, 46, f * -0.55)) {
                    double sway = Math.sin(f * 0.15 + v.y() * 0.5) * 0.07 * v.y();
                    c.particleAt(main, base.add(v).add(sway, 0, sway));
                }
                for (Vec3 v : Shapes.funnel(0.5, 2.8 * grow, height, 1.5, 9, f * -0.4)) {
                    c.particleAt(p(fire[0] ? "flame" : "cloud").speed(0.01), base.add(v));
                }
                c.particleAt(p("poof", 3, 0.6, 0.04), base.add(0, 0.2, 0));
                if (f % 3 == 0) {
                    GroundMap ground = new GroundMap(cast.host, cast.world, base.y(), 2, 3);
                    c.particlesAt(ParticleSpec.dust(fire[0] ? FLAME : SKY, 1f),
                            ground.drape(base, Shapes.galaxy(pull, 4, 0.35, 9, f * -0.12)));
                }
                for (int i = 0; i < debris.length; i++) {
                    double h = height * (i + 1) / (debris.length + 1);
                    double r = 0.7 + h * 0.33;
                    double a = -f * 0.4 + i * 2.5;
                    Vec3 pos = base.add(Math.cos(a) * r, h, Math.sin(a) * r);
                    if (f == 0) {
                        debris[i] = c.displayAt(DisplaySpec.block(pieces[i]).scale(0.38), pos);
                    } else {
                        debris[i].moveTo(pos, 2);
                        if (f % 4 == 0) {
                            debris[i].transform(DisplayTransform.scaled(0.38).withRotation(f * 23, f * 17, f * 11), 4);
                        }
                    }
                }
                if (f % 16 == 0) {
                    c.soundAt(snd("entity.breeze.idle_air", 1.4, 0.6, "entity.phantom.flap", 0.8, 0.5), base);
                }
                drag(cast, base, pull, duration, f, fire[0], held);
            });
            t.at(duration, c -> {
                c.soundAt(snd("entity.breeze.wind_burst", 1.6, 0.7), at[0]);
                c.particleAt(p("gust_emitter_small"), at[0].add(0, 1.5, 0));
                for (LivingHandle target : cast.foesInCircle(at[0], pull, HEIGHT)) {
                    Cast.knock(target, at[0], 0.8, 0.4);
                }
            });
            cast.play(t.build(), cast.origin);
        }

        private void steer(Cast cast, Vec3[] at) {
            Vec3 aim = cast.aimGround(28);
            Vec3 d = aim.subtract(at[0]);
            Vec3 flat = new Vec3(d.x(), 0, d.z());
            Vec3 next = at[0].add(flat.length() < SPEED ? flat : flat.normalize().scale(SPEED));
            double y = cast.host.groundY(cast.world, next, 2, 4);
            if (Double.isNaN(y)) {
                // Über Abgründen sinkt er, vor hohen Wänden bleibt er stehen.
                boolean blocked = cast.host.raycast(cast.world, at[0].add(0, 1, 0), next.subtract(at[0]).normalize(), 0.8).hit();
                at[0] = blocked ? at[0] : next.add(0, -0.25, 0);
            } else {
                at[0] = new Vec3(next.x(), at[0].y() + Math.max(-0.5, Math.min(0.5, y - at[0].y())), next.z());
            }
        }

        private void drag(Cast cast, Vec3 base, double pull, int duration, int frame, boolean fire, Map<UUID, Integer> held) {
            for (LivingHandle target : cast.foesInCircle(base, pull, HEIGHT)) {
                // Sog ist Kontrolle: mehrfach gefangene Ziele kommen schneller frei.
                int left = held.computeIfAbsent(target.uuid(), id -> cast.control(target, duration));
                if (left > 0) {
                    held.put(target.uuid(), left - 1);
                    Vec3 in = base.subtract(target.position());
                    Vec3 flat = new Vec3(in.x(), 0, in.z());
                    double height = target.position().y() - base.y();
                    if (flat.length() < 1.5) {
                        Vec3 around = flat.length() < 0.1 ? new Vec3(1, 0, 0) : flat.normalize().cross(Vec3.UP);
                        target.setVelocity(around.scale(0.38).add(flat.scale(0.25)).add(0, height < 3.2 ? 0.28 : 0.02, 0));
                    } else {
                        target.push(flat.normalize().scale(0.07));
                    }
                    target.resetFall();
                }
                if (frame % 20 == 10) {
                    cast.hurt(target, cast.number("damageHeartsPerSecond"));
                    if (fire) {
                        target.ignite(50);
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ Ultimate

    /** Reißt alle Gegner unter freiem Himmel hoch, hält sie in der Schwebe und schmettert sie herab. */
    private static final class StormEye extends Power {
        private static final int CHARGE = 34;
        private static final int LIFT = 12;
        private static final int SLAM = 10;
        private static final double CLOUDS = 12;

        StormEye(PowerRuntime runtime) {
            super(runtime, "wind.storm_eye", 3);
        }

        @Override
        void cast(Cast cast) {
            double radius = cast.radius("radius");
            int hold = cast.seconds("holdSeconds");
            Vec3 center = cast.origin;
            Map<LivingHandle, Integer> caught = new HashMap<>();
            int slamAt = CHARGE + LIFT + hold;
            cast.interruptibleFor(CHARGE);

            EffectTimeline.Builder t = timeline()
                    .sound(0, snd("entity.breeze.inhale", 2, 0.5, "item.elytra.flying", 0.6, 0.8, "weather.rain.above", 1, 0.6,
                            "entity.lightning_bolt.thunder@14", 0.8, 0.6))
                    .sound(CHARGE, snd("entity.breeze.wind_burst", 2.5, 0.5, "item.trident.riptide_3", 1.5, 0.6))
                    .sound(slamAt, snd("entity.breeze.wind_burst", 2.5, 0.7, "entity.phantom.swoop", 2, 0.5));
            t.during(0, slamAt + SLAM, (c, p, f) -> {
                double grow = Math.min(1, (f + 1.0) / CHARGE);
                // Wolkenwirbel mit freiem Auge
                if (f % 2 == 0) {
                    for (Vec3 v : Shapes.galaxy(radius * grow, 5, 0.6, 12, f * 0.07)) {
                        if (Math.hypot(v.x(), v.z()) > 2) {
                            c.particle(ParticleSpec.transition(STORM, SNOW, 3.4f).visibleFromAfar(), v.add(0, CLOUDS, 0));
                        }
                    }
                    c.particles(p("cloud").speed(0.01).visibleFromAfar(), Shapes.offset(Shapes.ring(radius * grow, 14, f * 0.09), up(CLOUDS)));
                }
                if (f % 4 == 0) {
                    Sigils.draw(c, cast.ground, cast.crystal, center, radius, f * 0.03, grow);
                }
                // Wand des Auges
                for (Vec3 v : Shapes.spiral(radius, CLOUDS, 1.5, 20, f * 0.12)) {
                    c.particle(ParticleSpec.dust(SKY, 1.2f).visibleFromAfar(), v);
                }
                if (f % 9 == 8) {
                    double a = c.random().nextDouble() * 2 * Math.PI;
                    Vec3 foot = cast.ground.snap(center.add(Math.cos(a) * radius, 0, Math.sin(a) * radius));
                    lightning(c, foot.add(0, CLOUDS, 0), foot);
                    c.soundAt(snd("entity.lightning_bolt.impact", 0.7, 1.5), foot);
                }
            });
            t.at(CHARGE, c -> {
                for (LivingHandle target : cast.foesInCircle(center, radius, 8)) {
                    Vec3 head = target.position().add(0, target.height() + 0.1, 0);
                    int allowed = cast.host.clearPath(cast.world, head, head.add(0, 7, 0)) ? cast.control(target, LIFT + hold) : 0;
                    if (allowed > 0) {
                        caught.put(target, allowed);
                    } else {
                        c.particleAt(p("small_gust", 3, 0.4, 0), target.center());
                    }
                }
            });
            t.during(CHARGE, LIFT + hold, (c, p, f) -> {
                for (Map.Entry<LivingHandle, Integer> entry : caught.entrySet()) {
                    LivingHandle target = entry.getKey();
                    if (!target.isAlive() || f >= entry.getValue()) {
                        continue;
                    }
                    double height = target.position().y() - center.y();
                    Vec3 in = center.subtract(target.position());
                    Vec3 swirl = new Vec3(in.x(), 0, in.z()).cross(Vec3.UP).scale(0.035);
                    target.setVelocity(new Vec3(swirl.x(), f < LIFT ? 0.55 : (height < 5.5 ? 0.09 : 0.02), swirl.z()));
                    target.resetFall();
                    c.particlesAt(ParticleSpec.dust(SNOW, 0.9f), Shapes.offset(Shapes.orbit(0.9, 9, f * 0.5, 0.4, f * 0.2), target.center()));
                    c.particleAt(p("cloud", 1, 0.3, 0.01), target.position());
                }
            });
            t.at(slamAt, c -> caught.keySet().forEach(target -> {
                if (target.isAlive()) {
                    target.setVelocity(new Vec3(0, -2.4, 0));
                }
            }));
            Set<UUID> landed = new HashSet<>();
            t.during(slamAt + 1, SLAM, (c, p, f) -> {
                for (LivingHandle target : new ArrayList<>(caught.keySet())) {
                    if (!target.isAlive() || landed.contains(target.uuid())) {
                        continue;
                    }
                    target.resetFall();
                    if (target.isOnGround() || target.isInWater() || f == SLAM - 1) {
                        landed.add(target.uuid());
                        slam(cast, c, target);
                    } else {
                        target.setVelocity(new Vec3(0, -2.4, 0));
                        c.particleAt(p("cloud", 3, 0.2, 0.02), target.center());
                    }
                }
            });
            t.at(slamAt + SLAM + 2, c -> c.particle(p("gust_emitter_large"), up(1)));
            cast.play(t.build(), center);
        }

        private void slam(Cast cast, EffectCanvas c, LivingHandle target) {
            Vec3 at = target.position();
            cast.hurt(target, cast.number("slamDamageHearts"));
            // Das Hochreißen hat die Kontrolle schon gezählt.
            target.addEffect("minecraft:slowness", cast.scaledSeconds("slownessSeconds"), 1, true);
            lightning(c, at.add(0, CLOUDS, 0), at);
            c.soundAt(snd("entity.lightning_bolt.impact", 1.5, 0.8, "entity.generic.explode", 0.8, 0.8), at);
            c.particleAt(crumbs(groundBlock(cast, at), 40, 0.6, 0.2), at.add(0, 0.2, 0));
            GroundMap ground = new GroundMap(cast.host, cast.world, at.y(), 2, 3);
            cast.play(timeline().during(0, 7, Easing.EASE_OUT, (k, p, f) -> k.particlesAt(ParticleSpec.transition(SNOW, SKY, 1.4f),
                    ground.drape(at, Shapes.ring(0.4 + 2.2 * p, 26, 0)))).build(), at);
        }
    }
}
