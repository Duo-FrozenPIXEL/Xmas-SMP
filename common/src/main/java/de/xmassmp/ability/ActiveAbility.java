package de.xmassmp.ability;

import java.time.Duration;

/** Aktiv ausgelöste Fähigkeit mit Cooldown. */
public non-sealed interface ActiveAbility extends Ability {

    /**
     * HUD-Slot, bestimmt Icon, Taste und Mindest-Energie: 1 = Primär, 2 = Sekundär (beide ab Tier 1),
     * 3 = Ultimate (Tier 2).
     */
    int slot();

    /**
     * Letzte Prüfung vor dem Auslösen, z. B. „kein Ziel im Blick“. Bei einer Meldung startet weder die
     * Kraft noch der Cooldown.
     *
     * @return Meldung für den Spieler oder {@code null}, wenn alles passt
     */
    default String problem(AbilityContext context) {
        return null;
    }

    /** So oft lässt sich die Kraft auslösen, bevor der Cooldown beginnt. */
    default int charges() {
        return 1;
    }

    /** Mindestabstand zwischen zwei Ladungen. */
    default Duration chargeDelay() {
        return Duration.ZERO;
    }

    void activate(AbilityContext context);
}
