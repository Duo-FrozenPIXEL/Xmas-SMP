package de.xmassmp.platform;

import de.xmassmp.util.Vec3;

import java.util.List;
import java.util.UUID;

/** Alles, was die Kristall-Kräfte über die Spielwelt wissen und in ihr bewirken können. */
public interface CombatHost {

    /** Ergebnis eines Blickstrahls auf Blöcke. Ohne Treffer ist {@code point} das Ende der Reichweite. */
    record BlockHit(Vec3 point, boolean hit) {
    }

    LivingHandle living(PlayerHandle player);

    /** Alle Lebewesen, die {@code caster} treffen darf: Gegner, keine Verbündeten, Zuschauer oder Haustiere. */
    List<LivingHandle> targets(PlayerHandle caster, WorldRef world, Vec3 center, double radius, boolean passiveMobs);

    /** {@code caster} selbst und Spieler im selben Team. */
    List<LivingHandle> allies(PlayerHandle caster, WorldRef world, Vec3 center, double radius);

    /** Keine festen Blöcke zwischen zwei Punkten. */
    boolean clearPath(WorldRef world, Vec3 from, Vec3 to);

    BlockHit raycast(WorldRef world, Vec3 from, Vec3 direction, double range);

    /** Höhe der nächsten Oberfläche um {@code pos} oder {@code NaN}, wenn keine im Bereich liegt. */
    double groundY(WorldRef world, Vec3 pos, int up, int down);

    /** Platz für einen stehenden Spieler. */
    boolean canStand(WorldRef world, Vec3 pos);

    /** Lichtlevel 0–15 (Block- und aktuelles Himmelslicht). */
    int light(WorldRef world, Vec3 pos);

    /** Block-ID an einer Stelle, z. B. {@code minecraft:grass_block}. */
    String blockAt(WorldRef world, Vec3 pos);

    /** Spawn-Schutz u. Ä.: {@code player} darf hier nichts bewirken. */
    boolean isProtected(PlayerHandle player, WorldRef world, Vec3 pos);

    /** Erlaubt den Doppelsprung (Leertaste in der Luft); gemeldet über {@code XmasCore.onAirJump}. */
    void setAirJump(UUID player, boolean allowed);

    /** Plattform ohne Kampf-Anbindung: Es gibt nie Ziele, Kräfte zeigen nur ihre Effekte. */
    static CombatHost unsupported() {
        return NoCombatHost.INSTANCE;
    }
}
