package de.xmassmp.power;

import de.xmassmp.crystal.Crystal;
import de.xmassmp.effect.EffectCanvas;
import de.xmassmp.effect.ParticleSpec;
import de.xmassmp.effect.Shapes;
import de.xmassmp.util.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Magiekreise – die „Handschrift“ jedes Kristalls. Alle Flächenkräfte kündigen sich damit am Boden an;
 * der äußere Ring ist immer genau der Wirkradius.
 *
 * <p>Feuer: Sonnenstern · Erde: verschachtelte Quadrate · Wind: Wirbelarme · Schatten: Pentagramm mit
 * Mondsichel · Natur: Blüte.
 */
public final class Sigils {

    private Sigils() {
    }

    /**
     * @param reveal 0–1: Wie weit der Kreis schon gezeichnet ist
     * @param phase  Drehung; innen dreht sich die Figur entgegengesetzt zum Rand
     */
    public static void draw(EffectCanvas canvas, GroundMap ground, Crystal crystal, Vec3 center, double radius,
                            double phase, double reveal) {
        ParticleSpec rim = ParticleSpec.transition(crystal.color(), crystal.accentColor(), 1.3f).visibleFromAfar();
        ParticleSpec inner = ParticleSpec.dust(crystal.accentColor(), 0.9f);
        ParticleSpec rune = ParticleSpec.dust(crystal.color(), 0.8f);

        double sweep = 2 * Math.PI * Math.max(0.02, Math.min(1, reveal));
        int rimPoints = Math.max(12, (int) (sweep * radius / 0.5));
        canvas.particlesAt(rim, ground.drape(center, Shapes.arc(radius, phase, phase + sweep, rimPoints)));
        if (reveal < 0.35) {
            return;
        }
        double size = radius * 0.82 * Math.min(1, (reveal - 0.35) / 0.65);
        canvas.particlesAt(inner, ground.drape(center, figure(crystal.id(), size, -phase * 1.6)));
        canvas.particlesAt(rune, ground.drape(center, runes(radius * 0.91, Math.max(6, (int) (radius * 1.6)), phase)));
    }

    /** Figur im Inneren des Kreises. */
    static List<Vec3> figure(String crystalId, double r, double phase) {
        int perEdge = Math.max(4, (int) (r * 1.8));
        List<Vec3> out = new ArrayList<>();
        switch (crystalId) {
            case "fire" -> {
                out.addAll(Shapes.star(r, 8, 3, perEdge, phase));
                out.addAll(Shapes.ring(r * 0.38, perEdge * 2, phase));
            }
            case "earth" -> {
                out.addAll(Shapes.star(r, 4, 1, perEdge + 2, phase));
                out.addAll(Shapes.star(r * 0.7, 4, 1, perEdge, phase + Math.PI / 4));
                out.addAll(Shapes.star(r * 0.45, 4, 1, Math.max(3, perEdge / 2), phase));
            }
            case "wind" -> out.addAll(Shapes.galaxy(r, 5, 0.4, perEdge + 4, phase * 2));
            case "shadow" -> {
                out.addAll(Shapes.star(r, 5, 2, perEdge + 2, phase));
                // Mondsichel: zwei versetzte Bögen
                out.addAll(Shapes.arc(r * 0.34, phase + 0.7, phase + 5.6, perEdge * 2));
                Vec3 shift = new Vec3(Math.cos(phase), 0, Math.sin(phase)).scale(r * 0.16);
                out.addAll(Shapes.offset(Shapes.arc(r * 0.26, phase + 0.9, phase + 5.4, perEdge * 2), shift));
            }
            default -> {
                out.addAll(Shapes.flower(r, 6, perEdge * 7, phase));
                out.addAll(Shapes.flower(r * 0.5, 6, perEdge * 3, phase + Math.PI / 6));
            }
        }
        return out;
    }

    /** Kurze Striche quer zum Rand wie Schriftzeichen auf einem Beschwörungskreis. */
    private static List<Vec3> runes(double r, int count, double phase) {
        List<Vec3> out = new ArrayList<>(count * 3);
        for (int i = 0; i < count; i++) {
            double angle = phase + 2 * Math.PI * i / count;
            double lean = i % 3 * 0.05 - 0.05;
            for (int k = -1; k <= 1; k++) {
                double a = angle + lean * k;
                double rr = r + k * Math.min(0.35, r * 0.05);
                out.add(new Vec3(Math.cos(a) * rr, 0, Math.sin(a) * rr));
            }
        }
        return out;
    }
}
