package de.xmassmp.power;

import de.xmassmp.ability.AbilityRegistry;
import de.xmassmp.ability.ActiveAbility;
import de.xmassmp.config.XmasConfig;
import de.xmassmp.crystal.Crystal;
import de.xmassmp.crystal.CrystalRegistry;
import de.xmassmp.player.PlayerData;
import de.xmassmp.text.Messages;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Spielhilfe {@code /kristall}: alle Kräfte des eigenen Kristalls mit Taste und Abklingzeit. */
public final class CrystalGuide {

    private CrystalGuide() {
    }

    public static List<String> lines(CrystalRegistry crystals, AbilityRegistry abilities, PlayerData data, XmasConfig config) {
        Optional<Crystal> found = crystals.get(data.crystalId());
        if (found.isEmpty()) {
            return List.of(Messages.prefixed("Du hast noch keinen Kristall."));
        }
        Crystal crystal = found.get();
        String color = "§" + crystal.chatColor();
        List<String> out = new ArrayList<>();
        out.add(Messages.prefixed(color + "§l" + crystal.nameFallback() + "-Kristall §r§7· Tier " + data.tier() + " · "
                + data.energy() + "/" + config.energy.max + " Energie"));
        for (PowerInfo info : PowerInfo.of(crystal.id())) {
            if (!config.abilityEnabled(info.id())) {
                continue;
            }
            boolean unlocked = data.tier() >= info.tier();
            String how = info.slot() == 0 ? "passiv" : trigger(info.slot()) + abilities.get(info.id())
                    .map(a -> a instanceof ActiveAbility active ? ", " + active.cooldown().toSeconds() + " s" : "").orElse("");
            out.add((unlocked ? color + "✦ §f" : "§8✦ §7") + info.name() + " §8(" + how + (unlocked ? "" : ", ab Tier " + info.tier()) + ")");
            out.add("   §7" + info.description());
        }
        return out;
    }

    /** Standard-Taste eines Slots, siehe {@link de.xmassmp.ability.AbilityControls}. */
    public static String trigger(int slot) {
        return switch (slot) {
            case 1 -> "F";
            case 2 -> "Schleichen + F";
            default -> "Schleichen + Rechtsklick mit Kristall";
        };
    }
}
