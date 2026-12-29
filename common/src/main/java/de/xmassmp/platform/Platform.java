package de.xmassmp.platform;

import de.xmassmp.effect.EffectSink;
import de.xmassmp.event.EventHost;
import de.xmassmp.gui.GuiHost;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Alles, was der Kern von einer Server-Plattform (Fabric, Paper, NeoForge) braucht.
 *
 * <p>Zeitsteuerung läuft über {@link de.xmassmp.XmasCore#tick()}, das der Adapter einmal pro
 * Server-Tick aufruft. Ein eigener Scheduler ist dadurch nicht nötig.
 */
public interface Platform {

    /** Ordner für {@code config.jsonc} und {@code events.jsonc}. */
    Path configDirectory();

    /** Ordner für Laufzeitdaten (Spielerdaten, Event-Zustand, Audit-Log), meist pro Welt. */
    Path dataDirectory();

    XmasLogger logger();

    EffectSink effectSink();

    EventHost eventHost();

    /** Alle Spieler, die gerade online sind. */
    List<PlayerHandle> onlinePlayers();

    Optional<PlayerHandle> player(UUID uuid);

    /** Kisten-GUIs, z. B. für die Admin-GUI; ohne Unterstützung {@link GuiHost#UNSUPPORTED}. */
    default GuiHost guiHost() {
        return GuiHost.UNSUPPORTED;
    }

    /** Totem-Blöcke des Repair Kits; ohne Unterstützung {@link TotemHost#UNSUPPORTED}. */
    default TotemHost totemHost() {
        return TotemHost.UNSUPPORTED;
    }

    /** Zugriff der Kristall-Kräfte auf Lebewesen und Welt. */
    default CombatHost combatHost() {
        return CombatHost.unsupported();
    }

    /**
     * Berechnet die Ergebnisfelder aller offenen Werkbänke und 2×2-Felder neu, z. B. nachdem eine
     * Energy Bottle verbraucht wurde, damit keine Kopie mehr ein Ergebnis anzeigt.
     */
    default void refreshCrafting() {
    }
}
