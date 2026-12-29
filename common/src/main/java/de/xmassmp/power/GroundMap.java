package de.xmassmp.power;

import de.xmassmp.platform.CombatHost;
import de.xmassmp.platform.WorldRef;
import de.xmassmp.util.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Legt Partikel-Formen auf das Gelände, damit Kreise Hügeln und Treppen folgen statt im Boden zu
 * verschwinden. Höhen werden je Blockspalte gemerkt; für lang laufende Effekte {@link #refresh()}.
 */
public final class GroundMap {

    /** Abstand der Partikel zur Oberfläche. */
    private static final double HOVER = 0.12;

    private final CombatHost host;
    private final WorldRef world;
    private final double baseY;
    private final int up;
    private final int down;
    private final Map<Long, Double> heights = new HashMap<>();

    public GroundMap(CombatHost host, WorldRef world, double baseY, int up, int down) {
        this.host = host;
        this.world = world;
        this.baseY = baseY;
        this.up = up;
        this.down = down;
    }

    /** Bodenhöhe an einer Stelle; ohne Boden in der Nähe die Ausgangshöhe. */
    public double height(double x, double z) {
        long key = ((long) Math.floor(x) << 32) ^ ((long) Math.floor(z) & 0xFFFFFFFFL);
        return heights.computeIfAbsent(key, k -> {
            double y = host.groundY(world, new Vec3(x, baseY, z), up, down);
            return Double.isNaN(y) ? baseY : y;
        });
    }

    /** Punkt knapp über dem Boden. */
    public Vec3 snap(Vec3 position) {
        return new Vec3(position.x(), height(position.x(), position.z()) + HOVER, position.z());
    }

    /** Legt Offsets um {@code center} auf den Boden; ihre eigene Höhe bleibt als Abstand erhalten. */
    public List<Vec3> drape(Vec3 center, List<Vec3> offsets) {
        List<Vec3> out = new ArrayList<>(offsets.size());
        for (Vec3 offset : offsets) {
            out.add(snap(center.add(offset)).add(0, offset.y(), 0));
        }
        return out;
    }

    public void refresh() {
        heights.clear();
    }
}
