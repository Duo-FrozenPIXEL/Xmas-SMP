package de.xmassmp.ability;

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

    void activate(AbilityContext context);
}
