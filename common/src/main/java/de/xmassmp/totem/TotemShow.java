package de.xmassmp.totem;

import de.xmassmp.effect.DisplayHandle;
import de.xmassmp.effect.DisplaySpec;
import de.xmassmp.effect.DisplayTransform;
import de.xmassmp.effect.Easing;
import de.xmassmp.effect.EffectCanvas;
import de.xmassmp.effect.EffectTimeline;
import de.xmassmp.effect.ParticleSpec;
import de.xmassmp.effect.Shapes;
import de.xmassmp.effect.SoundStack;
import de.xmassmp.item.CustomItem;
import de.xmassmp.power.GroundMap;
import de.xmassmp.util.Rgb;
import de.xmassmp.util.Vec3;

import java.util.List;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/** Alles Sichtbare und Hörbare am Repair-Totem: Grenzring, Game-Show-Countdown, Ende. */
final class TotemShow {

    /** Zustand des Rituals, bestimmt die Farbe des Grenzrings. */
    enum Mood {
        /** Beitrittsphase: Man darf noch rein. */
        OPEN(Rgb.hex("#7CFFB2"), Rgb.hex("#E8FFF1")),
        /** Danach: Wer rausgeht, scheidet aus. */
        LOCKED(Rgb.hex("#FF5FD7"), Rgb.hex("#7CFFB2")),
        /** Jemand baut das Totem ab. */
        ATTACKED(Rgb.hex("#FF2D55"), Rgb.hex("#FFB400"));

        final Rgb color;
        final Rgb accent;

        Mood(Rgb color, Rgb accent) {
            this.color = color;
            this.accent = accent;
        }
    }

    private static final Rgb GOLD = Rgb.hex("#FFD24A");
    private static final Rgb WHITE = Rgb.hex("#FFFFFF");
    private static final Rgb[] SPOTLIGHTS = {Rgb.hex("#FF3B5C"), Rgb.hex("#FFD24A"), Rgb.hex("#3BA7FF"), Rgb.hex("#49E37B")};
    private static final int MARKERS = 8;
    /** Ab diesem Abstand zur Grenze sieht man an der Stelle den Vorhang. */
    private static final double CURTAIN_DISTANCE = 4;

    private TotemShow() {
    }

    // ------------------------------------------------------------------ Aufstellen

    /** Lichtsäule und eine Welle, die bis zum Rand des Kreises läuft. */
    static EffectTimeline place(int radius) {
        ParticleSpec beam = ParticleSpec.of("minecraft:end_rod").count(2).spread(0.1, 0.4, 0.1).speed(0.01).visibleFromAfar();
        ParticleSpec wave = ParticleSpec.transition(Mood.OPEN.color, Mood.LOCKED.color, 1.6f).visibleFromAfar();
        return EffectTimeline.builder()
                .sound(0, SoundStack.builder()
                        .layer("minecraft:block.beacon.activate", 1.4f, 0.9f)
                        .layer("minecraft:block.vault.activate", 1.2f, 0.8f, 0.05f, 4)
                        .layer("minecraft:item.totem.use", 0.6f, 1.5f, 0.05f, 10)
                        .layer("minecraft:ui.toast.challenge_complete", 0.5f, 1.2f, 0f, 14)
                        .build())
                .phase(20, Easing.EASE_OUT, (c, p, f) -> {
                    for (int i = 0; i < 8; i++) {
                        c.particle(beam, new Vec3(0, 1.0 + i * 1.8 * p, 0));
                    }
                    c.particles(wave, Shapes.spiral(1.2, 6 * p + 0.5, 3, 24, f * 0.4));
                })
                .phase(24, Easing.EASE_OUT, (c, p, f) -> c.particles(wave, Shapes.offset(
                        Shapes.ring(1 + (radius - 1) * p, 30 + (int) (90 * p), f * 0.05), new Vec3(0, 0.3, 0))))
                .build();
    }

    // ------------------------------------------------------------------ Dauerhafte Kulisse

    /**
     * Läuft während des ganzen Rituals. Der Ring liegt genau auf der Grenze und folgt dem Gelände.
     *
     * @param viewers Positionen von Spielern in der Nähe; dicht am Rand erscheint für sie ein Vorhang
     */
    static EffectTimeline ambience(int radius, int ticks, GroundMap ground, Supplier<Mood> mood, Supplier<List<Vec3>> viewers) {
        DisplayHandle[] kit = new DisplayHandle[1];
        DisplayHandle[] markers = new DisplayHandle[MARKERS];
        int points = Math.max(24, (int) (2 * Math.PI * radius / 0.8));
        return EffectTimeline.builder().during(0, ticks, (c, p, f) -> {
            Mood now = mood.get();
            Vec3 center = c.origin();
            if (f % 100 == 0) {
                ground.refresh(); // Gelände kann sich ändern
            }
            if (f == 0) {
                kit[0] = c.display(DisplaySpec.item(CustomItem.REPAIR_KIT.itemId()).scale(0.9).fullBright()
                        .glow(Mood.OPEN.color), new Vec3(0, 2.0, 0));
                for (int i = 0; i < MARKERS; i++) {
                    markers[i] = c.displayAt(DisplaySpec.block("minecraft:amethyst_cluster").scale(0.8).fullBright()
                            .glow(Mood.LOCKED.color), marker(ground, center, radius, i, 0));
                }
            }
            if (f % 4 == 0) {
                kit[0].moveTo(center.add(0, 2.0 + Math.sin(f * 0.08) * 0.15, 0), 4);
                kit[0].transform(DisplayTransform.scaled(0.9).withRotation(f * 3f, 0, 0), 4);
            }
            if (f % 20 == 10) {
                for (int i = 0; i < MARKERS; i++) {
                    markers[i].moveTo(marker(ground, center, radius, i, f), 20);
                    markers[i].transform(DisplayTransform.scaled(0.8).withRotation(f * 4.5f, 0, 0), 20);
                }
            }
            border(c, ground, center, radius, points, now, f);
            if (f % 4 == 2) {
                for (Vec3 viewer : viewers.get()) {
                    curtain(c, ground, center, radius, now, viewer, f);
                }
            }
            if (f % 2 == 0) {
                c.particles(ParticleSpec.dust(now.color, 0.8f), Shapes.spiral(1.2, 2.2, 1, 6, f * 0.12));
                c.particles(ParticleSpec.dust(now.accent, 0.7f), Shapes.spiral(1.2, 2.2, 1, 4, Math.PI - f * 0.12));
            }
            if (f % 10 == 0) {
                c.particle(ParticleSpec.of("minecraft:glow").spread(0.3), new Vec3(0, 2.0, 0));
            }
            if (f % 80 == 0) {
                c.sound(SoundStack.builder().layer("minecraft:block.beacon.ambient", 0.8f, 1.2f).build());
            }
        }).build();
    }

    private static Vec3 marker(GroundMap ground, Vec3 center, int radius, int index, int frame) {
        double angle = 2 * Math.PI * index / MARKERS;
        return ground.snap(center.add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius))
                .add(0, 0.55 + Math.sin(frame * 0.05 + index) * 0.15, 0);
    }

    /** Grenzring: Grundlinie, atmender zweiter Ring und zwei gegenläufige Funken. */
    private static void border(EffectCanvas c, GroundMap ground, Vec3 center, int radius, int points, Mood mood, int f) {
        if (f % 5 == 0) {
            c.particlesAt(ParticleSpec.transition(mood.color, mood.accent, 1.4f).visibleFromAfar(),
                    ground.drape(center, Shapes.ring(radius, points, f * 0.012)));
        }
        if (f % 10 == 5) {
            double height = 0.7 + 0.35 * Math.sin(f * 0.06);
            c.particlesAt(ParticleSpec.dust(mood.color, 0.8f), ground.drape(center,
                    Shapes.offset(Shapes.ring(radius, points / 2, -f * 0.012), new Vec3(0, height, 0))));
        }
        for (int dir = -1; dir <= 1; dir += 2) {
            double angle = dir * f * 0.055;
            Vec3 spark = ground.snap(center.add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius));
            c.particleAt(ParticleSpec.of("minecraft:end_rod").speed(0.005), spark.add(0, 0.25, 0));
        }
        if (f % 20 == 0) {
            for (int i = 0; i < MARKERS; i++) {
                Vec3 foot = marker(ground, center, radius, i, f);
                c.particlesAt(ParticleSpec.dust(mood.accent, 0.9f), Shapes.line(foot, foot.add(0, 2.2, 0), 7));
            }
        }
    }

    /** Durchscheinende Wand genau an der Stelle, an der jemand den Kreis gleich verlassen würde. */
    private static void curtain(EffectCanvas c, GroundMap ground, Vec3 center, int radius, Mood mood, Vec3 viewer, int f) {
        Vec3 d = viewer.subtract(center);
        double gap = Math.abs(Math.hypot(d.x(), d.z()) - radius);
        if (gap > CURTAIN_DISTANCE) {
            return;
        }
        double closeness = 1 - gap / CURTAIN_DISTANCE;
        double angle = Math.atan2(d.z(), d.x());
        double half = (1.2 + 2.2 * closeness) / radius;
        int columns = 5 + (int) (6 * closeness);
        ParticleSpec dust = ParticleSpec.dust(closeness > 0.6 ? Mood.ATTACKED.color : mood.color, 0.9f);
        for (int row = 0; row < 4; row++) {
            double y = 0.4 + row * 0.6 + (f % 12) * 0.05;
            c.particlesAt(dust, ground.drape(center, Shapes.offset(
                    Shapes.arc(radius, angle - half, angle + half, columns), new Vec3(0, y, 0))));
        }
    }

    // ------------------------------------------------------------------ Countdown

    /**
     * Die Tresor-Show: schwebende Zahl, Scheinwerfer, blinkende Lämpchen und ein Trommelwirbel.
     *
     * @param elapsed Ticks seit Beginn des Abbauens
     */
    static EffectTimeline countdown(Countdown countdown, int maxTicks, LongSupplier elapsed) {
        DisplayHandle[] number = new DisplayHandle[1];
        int[] shown = {-1};
        return EffectTimeline.builder().during(0, maxTicks, (c, p, f) -> {
            long at = elapsed.getAsLong();
            int current = countdown.number(at);
            double progress = countdown.progress(at);
            double tension = countdown.numberProgress(at);
            Rgb color = color(progress);
            if (number[0] == null) {
                number[0] = c.display(DisplaySpec.text(label(current)).scale(0.1), new Vec3(0, 3.3, 0));
            }
            if (current != shown[0]) {
                shown[0] = current;
                reveal(c, number[0], current, color);
            } else if (countdown.sinceChange(at) == 5) {
                // Nach dem Aufpoppen langsam weiterwachsen, bis die nächste Zahl kommt
                number[0].transform(DisplayTransform.scaled(current <= 3 ? 7.5 : 5), current <= 3 ? 40 : 20);
            }
            spotlights(c, progress, f);
            bulbs(c, f, current);
            c.particles(ParticleSpec.transition(color, Mood.ATTACKED.accent, 1f),
                    Shapes.spiral(2.3 - 1.6 * progress, 2.4, 1.5, 12, f * (0.2 + 0.4 * progress)));
            drums(c, current, tension, f);
        }).build();
    }

    static String label(int number) {
        return number <= 0 ? "§6§l★" : (number <= 3 ? "§c§l" : number <= 6 ? "§e§l" : "§a§l") + number;
    }

    private static Rgb color(double progress) {
        return progress < 0.5 ? SPOTLIGHTS[3].lerp(GOLD, progress * 2) : GOLD.lerp(SPOTLIGHTS[0], progress * 2 - 1);
    }

    /** Neue Zahl: groß aufpoppen, Ringblitz, Gong. */
    private static void reveal(EffectCanvas c, DisplayHandle display, int number, Rgb color) {
        display.text(label(number));
        display.transform(DisplayTransform.scaled(number <= 3 ? 6 : 4), 4);
        Vec3 at = new Vec3(0, 3.6, 0);
        c.particles(ParticleSpec.dust(color, 1.5f), Shapes.offset(Shapes.ring(1.4, 26, 0), at));
        c.particles(ParticleSpec.of("minecraft:firework").speed(0.02), Shapes.offset(Shapes.star(1.1, 5, 2, 4, 0), at));
        float pitch = (float) Math.min(2, 0.7 + (10 - Math.min(10, number)) * 0.11);
        SoundStack.Builder gong = SoundStack.builder()
                .layer("minecraft:block.note_block.bell", 1.6f, pitch)
                .layer("minecraft:block.note_block.pling", 1.2f, pitch)
                .layer("minecraft:block.note_block.basedrum", 1.5f, 0.7f);
        if (number <= 3) {
            c.particle(ParticleSpec.flash(color).visibleFromAfar(), at);
            gong.layer("minecraft:entity.warden.heartbeat", 2f, 0.9f)
                    .layer("minecraft:entity.villager.ambient", 0.9f, 1.4f, 0.2f, 5)
                    .layer("minecraft:entity.villager.ambient", 0.9f, 0.9f, 0.2f, 8);
        }
        c.sound(gong.build());
    }

    /** Vier Lichtkegel, die immer schneller kreisen und auf die Zahl zulaufen. */
    private static void spotlights(EffectCanvas c, double progress, int f) {
        if (f % 2 != 0) {
            return;
        }
        double spread = 7 - 5 * progress;
        Vec3 target = new Vec3(0, 1.2 + progress * 2, 0);
        for (int i = 0; i < SPOTLIGHTS.length; i++) {
            double angle = i * Math.PI / 2 + f * (0.03 + 0.07 * progress);
            Vec3 lamp = new Vec3(Math.cos(angle) * spread, 8.5, Math.sin(angle) * spread);
            c.particles(ParticleSpec.dust(SPOTLIGHTS[i], 1.1f), Shapes.line(lamp, target, 15));
            c.particle(ParticleSpec.dust(WHITE, 2f), lamp);
        }
    }

    /** Lauflicht um das Podest wie an einer Showbühne. */
    private static void bulbs(EffectCanvas c, int f, int number) {
        if (f % 4 != 0) {
            return;
        }
        List<Vec3> ring = Shapes.ring(2.6, 20, 0);
        for (int i = 0; i < ring.size(); i++) {
            boolean lit = number <= 3 ? f % 8 == 0 : (i + f / 4) % 3 == 0;
            c.particle(ParticleSpec.dust(lit ? GOLD : WHITE, lit ? 1.4f : 0.6f), ring.get(i).add(0, 0.2, 0));
        }
    }

    /** Ticken, das bei 3-2-1 in einen anschwellenden Trommelwirbel übergeht. */
    private static void drums(EffectCanvas c, int number, double tension, int f) {
        if (number > 3) {
            if (f % (number > 6 ? 10 : 5) == 0) {
                c.sound(SoundStack.builder().layer("minecraft:block.note_block.hat", 0.9f, number > 6 ? 0.9f : 1.2f).build());
            }
        } else if (number > 0 && f % (tension > 0.5 ? 1 : 2) == 0) {
            c.sound(SoundStack.builder().layer("minecraft:block.note_block.snare", (float) (0.35 + 0.65 * tension),
                    (float) (0.8 + 0.3 * tension), 0.05f, 0).build());
        }
    }

    /** Traurige Posaune und enttäuschtes Publikum. */
    static EffectTimeline aborted() {
        SoundStack.Builder sounds = SoundStack.builder().layer("minecraft:block.vault.deactivate", 1f, 1.2f);
        float[] notes = {0.94f, 0.89f, 0.84f, 0.75f};
        for (int i = 0; i < notes.length; i++) {
            sounds.layer("minecraft:block.note_block.didgeridoo", 1.6f, notes[i], 0f, 2 + i * 7);
            sounds.layer("minecraft:block.note_block.bass", 1.2f, notes[i], 0f, 2 + i * 7);
        }
        sounds.layer("minecraft:entity.villager.no", 1f, 1f, 0.15f, 12).layer("minecraft:entity.villager.no", 1f, 0.8f, 0.15f, 18);
        return EffectTimeline.builder().sound(0, sounds.build())
                .during(0, 20, (c, p, f) -> {
                    c.particle(ParticleSpec.of("minecraft:large_smoke").count(3).spread(0.3).speed(0.02), new Vec3(0, 3.3 - 2 * p, 0));
                    c.particle(ParticleSpec.of("minecraft:falling_water").count(2).spread(0.6, 0.1, 0.6), new Vec3(0, 3.4, 0));
                }).build();
    }

    static EffectTimeline hit() {
        return EffectTimeline.builder().at(0, c -> {
            c.particle(ParticleSpec.transition(Mood.ATTACKED.color, Mood.ATTACKED.accent, 1f).count(4).spread(0.35).speed(0.1), Vec3.ZERO);
            c.particle(ParticleSpec.of("minecraft:crit").count(3).spread(0.3).speed(0.3), Vec3.ZERO);
        }).build();
    }

    // ------------------------------------------------------------------ Ende

    /** Jackpot: Der Tresor ist geknackt. Konfettikanonen, Goldregen, Fanfare. */
    static EffectTimeline jackpot() {
        SoundStack.Builder fanfare = SoundStack.builder()
                .layer("minecraft:entity.firework_rocket.launch", 1.5f, 0.9f)
                .layer("minecraft:entity.firework_rocket.large_blast", 2f, 0.9f, 0.1f, 8)
                .layer("minecraft:entity.firework_rocket.twinkle", 2f, 1f, 0.1f, 14)
                .layer("minecraft:ui.toast.challenge_complete", 1.2f, 1f, 0f, 4)
                .layer("minecraft:entity.villager.celebrate", 1.2f, 1f, 0.2f, 6)
                .layer("minecraft:entity.villager.celebrate", 1.2f, 1.2f, 0.2f, 11);
        float[] melody = {1f, 1.26f, 1.5f, 2f};
        for (int i = 0; i < melody.length; i++) {
            fanfare.layer("minecraft:block.note_block.bit", 1.5f, melody[i], 0f, i * 3);
        }
        return EffectTimeline.builder().sound(0, fanfare.build())
                .at(0, c -> {
                    c.particle(ParticleSpec.flash(GOLD).visibleFromAfar(), new Vec3(0, 1.5, 0));
                    c.particle(ParticleSpec.of("minecraft:totem_of_undying").count(80).spread(0.5).speed(0.9).visibleFromAfar(), new Vec3(0, 1, 0));
                })
                .during(0, 40, (c, p, f) -> {
                    // Konfetti aus vier Kanonen und Goldregen
                    for (int i = 0; i < SPOTLIGHTS.length; i++) {
                        double angle = i * Math.PI / 2;
                        double reach = 1 + 3.5 * p;
                        Vec3 at = new Vec3(Math.cos(angle) * reach, 0.4 + 9 * p * (1 - 0.55 * p), Math.sin(angle) * reach);
                        c.particle(ParticleSpec.dust(SPOTLIGHTS[i], 1.5f).count(7).spread(0.6), at);
                        c.particle(ParticleSpec.dust(SPOTLIGHTS[(i + 1) % 4], 1.2f).count(4).spread(0.9), at);
                    }
                    c.particle(ParticleSpec.block("minecraft:falling_dust", "minecraft:gold_block").count(5).spread(2.2, 0.3, 2.2), new Vec3(0, 6, 0));
                })
                .build();
    }

    /** Der Ring fällt in sich zusammen, das Totem zerspringt. */
    static EffectTimeline shatter(Mood mood, int radius) {
        ParticleSpec collapse = ParticleSpec.transition(mood.color, mood.accent, 1.5f).visibleFromAfar();
        return EffectTimeline.builder()
                .sound(0, SoundStack.builder()
                        .layer("minecraft:block.glass.break", 1.4f, 0.7f, 0.05f, 0)
                        .layer("minecraft:block.beacon.deactivate", 1.2f, 0.8f, 0f, 2)
                        .layer("minecraft:block.amethyst_cluster.break", 1f, 0.6f, 0.1f, 4)
                        .build())
                .at(0, c -> {
                    c.particle(ParticleSpec.of("minecraft:totem_of_undying").count(60).spread(0.5).speed(0.8), Vec3.ZERO);
                    c.particle(ParticleSpec.of("minecraft:end_rod").count(30).spread(0.3).speed(0.35), Vec3.ZERO);
                })
                .phase(24, Easing.EASE_IN, (c, p, f) -> {
                    c.particles(collapse, Shapes.offset(Shapes.ring(radius * (1 - p) + 0.3, 60, f * 0.1), new Vec3(0, -0.3, 0)));
                    c.particles(collapse, Shapes.offset(Shapes.ring(radius * (1 - p) + 0.3, 24, -f * 0.1), new Vec3(0, 0.6, 0)));
                })
                .build();
    }

    /** Heilender Lichtwirbel um einen belohnten Teilnehmer. */
    static EffectTimeline reward() {
        return EffectTimeline.builder()
                .sound(0, SoundStack.builder().layer("minecraft:entity.player.levelup", 1f, 1.2f)
                        .layer("minecraft:block.beacon.power_select", 0.8f, 1.5f).build())
                .during(0, 30, Easing.EASE_OUT, (c, p, f) -> {
                    c.particles(ParticleSpec.transition(Mood.OPEN.color, Mood.LOCKED.color, 1.1f),
                            Shapes.offset(Shapes.ring(1.1 - 0.4 * p, 12, f * 0.3), new Vec3(0, 2.2 * p, 0)));
                    c.particle(ParticleSpec.of("minecraft:happy_villager").spread(0.5), new Vec3(0, 1, 0));
                }).build();
    }

    /** Jemand hat den Kreis verlassen: ein kurzer roter Riss an der Stelle. */
    static EffectTimeline left() {
        return EffectTimeline.builder()
                .sound(0, SoundStack.builder().layer("minecraft:block.beacon.deactivate", 0.8f, 1.6f)
                        .layer("minecraft:block.note_block.bass", 1f, 0.6f).layer("minecraft:block.glass.break", 0.6f, 0.8f).build())
                .during(0, 8, Easing.EASE_OUT, (c, p, f) -> c.particles(ParticleSpec.dust(Mood.ATTACKED.color, 1.2f),
                        Shapes.offset(Shapes.sphere(0.4 + p, 26), new Vec3(0, 1, 0)))).build();
    }
}
