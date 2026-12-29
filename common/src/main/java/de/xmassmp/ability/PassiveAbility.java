package de.xmassmp.ability;

import de.xmassmp.platform.PlayerHandle;

/** Dauerhaft wirkende Fähigkeit. */
public non-sealed interface PassiveAbility extends Ability {

    /** Wie oft {@link #tick(AbilityContext)} aufgerufen wird, in Server-Ticks. */
    default int tickInterval() {
        return 20;
    }

    void tick(AbilityContext context);

    /**
     * Die Passive wirkt nicht mehr (anderer Kristall, abgeschaltet, Respawn …): dauerhafte Änderungen am
     * Spieler zurücknehmen.
     */
    default void stop(PlayerHandle player) {
    }
}
