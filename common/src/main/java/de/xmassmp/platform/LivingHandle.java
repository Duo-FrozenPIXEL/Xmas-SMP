package de.xmassmp.platform;

import de.xmassmp.util.Vec3;

import java.util.UUID;

/** Plattformneutrale Sicht auf ein Lebewesen (Spieler oder Mob), auf das eine Kraft wirkt. */
public interface LivingHandle {

    UUID uuid();

    String name();

    boolean isPlayer();

    WorldRef world();

    /** Fußposition. */
    Vec3 position();

    double height();

    boolean isAlive();

    boolean isOnGround();

    boolean isInWater();

    boolean isSneaking();

    boolean isInvisible();

    /** Körpermitte, z. B. als Ziel für Strahlen. */
    default Vec3 center() {
        return position().add(0, height() * 0.55, 0);
    }

    /**
     * Magischer Schaden, der einem Spieler zugeschrieben wird. Rüstung und Schutz wirken wie üblich.
     *
     * @param points Schadenspunkte (2 = ein Herz)
     * @return {@code true}, wenn der Treffer Schaden gemacht hat
     */
    boolean damage(PlayerHandle attacker, double points);

    /** Fehlt dem Lebewesen Leben? */
    default boolean canHeal() {
        return true;
    }

    /** Verbleibendes Leben von 0 bis 1. */
    default double healthFraction() {
        return 1;
    }

    void heal(double points);

    /** Addiert Geschwindigkeit (Blöcke pro Tick). */
    void push(Vec3 velocity);

    /** Ersetzt die Geschwindigkeit. */
    void setVelocity(Vec3 velocity);

    /** Setzt die bisher gefallene Höhe zurück. */
    void resetFall();

    /** @param lookAt Punkt, auf den danach geblickt wird, oder {@code null} */
    void teleport(Vec3 position, Vec3 lookAt);

    /** @param amplifier 0 = Stufe I */
    void addEffect(String effectId, int ticks, int amplifier, boolean particles);

    void removeEffect(String effectId);

    void ignite(int ticks);

    /** Vorübergehender Attribut-Modifikator (wird nicht gespeichert); gleicher {@code key} ersetzt den alten. */
    void modify(String attribute, String key, double amount, boolean multiply);

    void unmodify(String attribute, String key);
}
