package de.xmassmp.effect;

import de.xmassmp.util.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.random.RandomGenerator;

/**
 * Partikel-Formen als Offsets relativ zum Ursprung. Alle Formen liegen horizontal bzw. stehen
 * senkrecht; {@link #orient(List, Vec3)} dreht sie in eine Blickrichtung.
 */
public final class Shapes {

    private static final double GOLDEN_ANGLE = Math.PI * (3 - Math.sqrt(5));

    private Shapes() {
    }

    /** Horizontaler Kreis. {@code phase} (Bogenmaß) dreht den Startpunkt, z. B. für rotierende Ringe. */
    public static List<Vec3> ring(double radius, int points, double phase) {
        List<Vec3> out = new ArrayList<>(points);
        for (int i = 0; i < points; i++) {
            double angle = phase + 2 * Math.PI * i / points;
            out.add(new Vec3(Math.cos(angle) * radius, 0, Math.sin(angle) * radius));
        }
        return out;
    }

    /** Aufsteigende Spirale um die Y-Achse. */
    public static List<Vec3> spiral(double radius, double height, double turns, int points, double phase) {
        List<Vec3> out = new ArrayList<>(points);
        for (int i = 0; i < points; i++) {
            double t = points == 1 ? 0 : (double) i / (points - 1);
            double angle = phase + 2 * Math.PI * turns * t;
            out.add(new Vec3(Math.cos(angle) * radius, height * t, Math.sin(angle) * radius));
        }
        return out;
    }

    /** Gleichmäßig verteilte Kugeloberfläche (Fibonacci-Gitter). */
    public static List<Vec3> sphere(double radius, int points) {
        List<Vec3> out = new ArrayList<>(points);
        for (int i = 0; i < points; i++) {
            double y = points == 1 ? 0 : 1 - 2.0 * i / (points - 1);
            double r = Math.sqrt(Math.max(0, 1 - y * y));
            double angle = GOLDEN_ANGLE * i;
            out.add(new Vec3(Math.cos(angle) * r * radius, y * radius, Math.sin(angle) * r * radius));
        }
        return out;
    }

    /** Gerade Linie von {@code from} nach {@code to} (beide Enden enthalten). */
    public static List<Vec3> line(Vec3 from, Vec3 to, int points) {
        List<Vec3> out = new ArrayList<>(points);
        for (int i = 0; i < points; i++) {
            double t = points == 1 ? 0 : (double) i / (points - 1);
            out.add(from.lerp(to, t));
        }
        return out;
    }

    /**
     * Sinuswelle entlang der Linie {@code from → to}, Ausschlag horizontal quer zur Linie.
     *
     * @param waves Anzahl voller Schwingungen über die Länge
     * @param phase Verschiebung (Bogenmaß) – über die Zeit erhöht, läuft die Welle
     */
    public static List<Vec3> wave(Vec3 from, Vec3 to, double amplitude, double waves, int points, double phase) {
        Vec3 dir = to.subtract(from);
        Vec3 side = dir.cross(Vec3.UP).normalize();
        if (side.length() < 1e-9) {
            side = new Vec3(1, 0, 0);
        }
        List<Vec3> out = new ArrayList<>(points);
        for (int i = 0; i < points; i++) {
            double t = points == 1 ? 0 : (double) i / (points - 1);
            double offset = Math.sin(phase + 2 * Math.PI * waves * t) * amplitude;
            out.add(from.lerp(to, t).add(side.scale(offset)));
        }
        return out;
    }

    /** Dreht Offsets so, dass ihre +X-Achse in die horizontale Richtung {@code direction} zeigt. */
    public static List<Vec3> orient(List<Vec3> offsets, Vec3 direction) {
        double angle = Math.atan2(direction.z(), direction.x());
        return offsets.stream().map(v -> v.rotateY(angle)).toList();
    }

    /** Kreisbogen von {@code from} bis {@code to} (Bogenmaß), beide Enden enthalten. */
    public static List<Vec3> arc(double radius, double from, double to, int points) {
        List<Vec3> out = new ArrayList<>(points);
        for (int i = 0; i < points; i++) {
            double angle = from + (to - from) * (points == 1 ? 0 : (double) i / (points - 1));
            out.add(new Vec3(Math.cos(angle) * radius, 0, Math.sin(angle) * radius));
        }
        return out;
    }

    /**
     * Sternfigur aus {@code corners} Ecken, bei der jede Ecke mit der {@code skip}-nächsten verbunden
     * ist: (5, 2) = Pentagramm, (8, 3) = Sonnenstern, (4, 1) = Quadrat.
     */
    public static List<Vec3> star(double radius, int corners, int skip, int pointsPerEdge, double phase) {
        List<Vec3> corner = ring(radius, corners, phase);
        List<Vec3> out = new ArrayList<>(corners * pointsPerEdge);
        for (int i = 0; i < corners; i++) {
            Vec3 to = corner.get((i + skip) % corners);
            for (int k = 0; k < pointsPerEdge; k++) {
                out.add(corner.get(i).lerp(to, (double) k / pointsPerEdge));
            }
        }
        return out;
    }

    /** Blüte mit {@code petals} Blütenblättern (Rosenkurve). */
    public static List<Vec3> flower(double radius, int petals, int points, double phase) {
        List<Vec3> out = new ArrayList<>(points);
        for (int i = 0; i < points; i++) {
            double angle = 2 * Math.PI * i / points;
            double r = radius * (0.35 + 0.65 * Math.abs(Math.cos(petals * angle / 2)));
            out.add(new Vec3(Math.cos(angle + phase) * r, 0, Math.sin(angle + phase) * r));
        }
        return out;
    }

    /** Spiralarme, die von der Mitte nach außen laufen (wie ein Wirbelsturm von oben). */
    public static List<Vec3> galaxy(double radius, int arms, double turns, int pointsPerArm, double phase) {
        List<Vec3> out = new ArrayList<>(arms * pointsPerArm);
        for (int a = 0; a < arms; a++) {
            for (int i = 1; i <= pointsPerArm; i++) {
                double t = (double) i / pointsPerArm;
                double angle = phase + 2 * Math.PI * a / arms + 2 * Math.PI * turns * t;
                out.add(new Vec3(Math.cos(angle) * radius * t, 0, Math.sin(angle) * radius * t));
            }
        }
        return out;
    }

    /** Trichter: Spirale, deren Radius mit der Höhe von {@code bottom} auf {@code top} wächst. */
    public static List<Vec3> funnel(double bottom, double top, double height, double turns, int points,
                                    double phase) {
        List<Vec3> out = new ArrayList<>(points);
        for (int i = 0; i < points; i++) {
            double t = points == 1 ? 0 : (double) i / (points - 1);
            double angle = phase + 2 * Math.PI * turns * t;
            double r = bottom + (top - bottom) * t * t;
            out.add(new Vec3(Math.cos(angle) * r, height * t, Math.sin(angle) * r));
        }
        return out;
    }

    /** Gekippter Ring, z. B. eine Umlaufbahn. {@code tilt} und {@code heading} im Bogenmaß. */
    public static List<Vec3> orbit(double radius, int points, double phase, double tilt, double heading) {
        List<Vec3> out = new ArrayList<>(points);
        for (int i = 0; i < points; i++) {
            out.add(orbitPoint(radius, phase + 2 * Math.PI * i / points, tilt, heading));
        }
        return out;
    }

    /** Ein Punkt auf {@link #orbit}. */
    public static Vec3 orbitPoint(double radius, double angle, double tilt, double heading) {
        double x = Math.cos(angle) * radius;
        double z = Math.sin(angle) * radius;
        return new Vec3(x, z * Math.sin(tilt), z * Math.cos(tilt)).rotateY(heading);
    }

    /** Obere Hälfte einer Kugel; {@code phase} dreht sie. */
    public static List<Vec3> dome(double radius, int points, double phase) {
        List<Vec3> out = new ArrayList<>(points);
        for (int i = 0; i < points; i++) {
            double y = (double) i / points;
            double r = Math.sqrt(1 - y * y);
            double angle = phase + GOLDEN_ANGLE * i;
            out.add(new Vec3(Math.cos(angle) * r * radius, y * radius, Math.sin(angle) * r * radius));
        }
        return out;
    }

    /** Gezackter Blitz von {@code from} nach {@code to}. */
    public static List<Vec3> bolt(Vec3 from, Vec3 to, int segments, int pointsPerSegment, double jitter,
                                  RandomGenerator random) {
        List<Vec3> out = new ArrayList<>(segments * pointsPerSegment + 1);
        Vec3 last = from;
        for (int s = 1; s <= segments; s++) {
            Vec3 next = from.lerp(to, (double) s / segments);
            if (s < segments) {
                next = next.add((random.nextDouble() - 0.5) * 2 * jitter, (random.nextDouble() - 0.5) * jitter,
                        (random.nextDouble() - 0.5) * 2 * jitter);
            }
            for (int i = 0; i < pointsPerSegment; i++) {
                out.add(last.lerp(next, (double) i / pointsPerSegment));
            }
            last = next;
        }
        out.add(to);
        return out;
    }

    /**
     * Zwei gefiederte Schwingen hinter dem Rücken; Ursprung zwischen den Schulterblättern, Blick nach +X.
     *
     * @param span Spannweite je Flügel
     * @param flap Flügelschlag −1 (unten) bis 1 (oben)
     */
    public static List<Vec3> wings(double span, double flap, int feathers) {
        List<Vec3> out = new ArrayList<>();
        for (int side = -1; side <= 1; side += 2) {
            for (int i = 1; i <= feathers; i++) {
                double t = (double) i / feathers;
                double reach = span * t;
                double arch = Math.sin(t * Math.PI * 0.75) * span * 0.45 + flap * reach * 0.45;
                double featherLength = 0.3 + 0.75 * Math.sin(Math.PI * Math.min(1, t * 1.1)) * span * 0.5;
                for (double k = 0; k <= 1; k += 0.34) {
                    out.add(new Vec3(-0.3 - 0.35 * t - 0.15 * k, arch - featherLength * k, side * (0.15 + reach)));
                }
            }
        }
        return out;
    }

    /** Umriss einer stehenden Spielerfigur (1,8 hoch), Blick nach +X. */
    public static List<Vec3> silhouette() {
        List<Vec3> out = new ArrayList<>();
        for (Vec3 v : ring(0.26, 8, 0)) {
            out.add(new Vec3(0, 1.58 + v.x(), v.z()));
        }
        for (double y = 0.75; y <= 1.3; y += 0.18) {
            out.add(new Vec3(0, y, -0.25));
            out.add(new Vec3(0, y, 0.25));
            out.add(new Vec3(0, y, 0));
            out.add(new Vec3(0, y, -0.45));
            out.add(new Vec3(0, y, 0.45));
        }
        for (double y = 0.05; y < 0.75; y += 0.2) {
            out.add(new Vec3(0, y, -0.14));
            out.add(new Vec3(0, y, 0.14));
        }
        return out;
    }

    /** Verschiebt alle Punkte. */
    public static List<Vec3> offset(List<Vec3> points, Vec3 by) {
        return points.stream().map(p -> p.add(by)).toList();
    }
}
