package de.xmassmp.effect;

import de.xmassmp.util.Rgb;
import de.xmassmp.util.Vec3;

/**
 * Ein Partikel-Typ samt Parametern.
 *
 * @param type     Partikel-ID, z. B. {@code minecraft:flame}, {@code minecraft:dust}
 * @param count    Partikel pro Punkt
 * @param spread   Streuung je Achse (Vanilla {@code delta})
 * @param speed    Geschwindigkeit
 * @param color    Farbe für {@code dust}, {@code flash} und {@code trail} / Startfarbe für
 *                 {@code dust_color_transition}
 * @param toColor  Zielfarbe für {@code dust_color_transition}
 * @param size     Größe für Dust-Partikel (0.01–4)
 * @param block    Block-Zustand für {@code block}, {@code falling_dust}, {@code dust_pillar} …
 * @param target   Weltposition, zu der ein {@code trail} fliegt
 * @param duration Flugzeit eines {@code trail} in Ticks
 * @param far      auch für weit entfernte Spieler sichtbar (z. B. Warnkreise)
 */
public record ParticleSpec(String type, int count, Vec3 spread, double speed, Rgb color, Rgb toColor, float size,
                           String block, Vec3 target, int duration, boolean far) {

    public static final String DUST = "minecraft:dust";
    public static final String DUST_TRANSITION = "minecraft:dust_color_transition";
    public static final String FLASH = "minecraft:flash";
    public static final String TRAIL = "minecraft:trail";

    public ParticleSpec {
        if (count < 1) {
            throw new IllegalArgumentException("count muss ≥ 1 sein");
        }
        if ((DUST.equals(type) || FLASH.equals(type) || TRAIL.equals(type)) && color == null) {
            throw new IllegalArgumentException(type + " braucht eine Farbe");
        }
        if (DUST_TRANSITION.equals(type) && (color == null || toColor == null)) {
            throw new IllegalArgumentException("dust_color_transition braucht zwei Farben");
        }
        if (TRAIL.equals(type) && target == null) {
            throw new IllegalArgumentException("trail braucht ein Ziel");
        }
        size = Math.max(0.01f, Math.min(4f, size));
    }

    /** Partikel ohne Zusatzdaten ({@code flame}, {@code cloud}, {@code portal}, …). */
    public static ParticleSpec of(String type) {
        return new ParticleSpec(type, 1, Vec3.ZERO, 0, null, null, 1f, null, null, 0, false);
    }

    public static ParticleSpec dust(Rgb color, float size) {
        return new ParticleSpec(DUST, 1, Vec3.ZERO, 0, color, null, size, null, null, 0, false);
    }

    public static ParticleSpec transition(Rgb from, Rgb to, float size) {
        return new ParticleSpec(DUST_TRANSITION, 1, Vec3.ZERO, 0, from, to, size, null, null, 0, false);
    }

    /** Blocksplitter u. Ä.: {@code type} ist z. B. {@code minecraft:block} oder {@code minecraft:dust_pillar}. */
    public static ParticleSpec block(String type, String blockState) {
        return new ParticleSpec(type, 1, Vec3.ZERO, 0, null, null, 1f, blockState, null, 0, false);
    }

    /** Lichtblitz in einer Farbe. */
    public static ParticleSpec flash(Rgb color) {
        return new ParticleSpec(FLASH, 1, Vec3.ZERO, 0, color, null, 1f, null, null, 0, false);
    }

    /** Leuchtender Funke, der in {@code ticks} Ticks zu {@code target} (Weltposition) fliegt. */
    public static ParticleSpec trail(Rgb color, Vec3 target, int ticks) {
        return new ParticleSpec(TRAIL, 1, Vec3.ZERO, 0, color, null, 1f, null, target, Math.max(1, ticks), false);
    }

    public ParticleSpec count(int newCount) {
        return new ParticleSpec(type, newCount, spread, speed, color, toColor, size, block, target, duration, far);
    }

    public ParticleSpec spread(double dx, double dy, double dz) {
        return new ParticleSpec(type, count, new Vec3(dx, dy, dz), speed, color, toColor, size, block, target,
                duration, far);
    }

    public ParticleSpec spread(double all) {
        return spread(all, all, all);
    }

    public ParticleSpec speed(double newSpeed) {
        return new ParticleSpec(type, count, spread, newSpeed, color, toColor, size, block, target, duration, far);
    }

    /** Auch jenseits der üblichen 32 Blöcke und bei „minimalen“ Partikeln sichtbar. */
    public ParticleSpec visibleFromAfar() {
        return new ParticleSpec(type, count, spread, speed, color, toColor, size, block, target, duration, true);
    }
}
