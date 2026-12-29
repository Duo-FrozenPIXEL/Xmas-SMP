package de.xmassmp.ability;

import de.xmassmp.config.XmasConfig;
import de.xmassmp.crystal.Crystal;
import de.xmassmp.crystal.CrystalRegistry;
import de.xmassmp.effect.EffectEngine;
import de.xmassmp.platform.Platform;
import de.xmassmp.platform.PlayerHandle;
import de.xmassmp.player.PlayerData;
import de.xmassmp.player.PlayerDataStore;
import de.xmassmp.player.PlayerListener;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.function.ToDoubleFunction;

/**
 * Wendet die Passiven an. Laut Owner wirken sie <b>immer</b>: auch bei 0 Energie und egal, wo der
 * Kristall im Inventar liegt – es zählen nur die Spielerdaten (Kristall und Tier).
 */
public final class PassiveService implements PlayerListener {

    private final Platform platform;
    private final CrystalRegistry crystals;
    private final AbilityRegistry abilities;
    private final PlayerDataStore players;
    private final Supplier<XmasConfig> config;
    private final EffectEngine effects;
    private final ToDoubleFunction<PlayerData> strength;
    /** Passive, die beim letzten Tick gewirkt haben, je Spieler. */
    private final Map<UUID, Map<String, PassiveAbility>> active = new HashMap<>();
    /** Tick, seit dem eine Passive wirkt; ihr Intervall zählt ab da. */
    private final Map<UUID, Map<String, Long>> startTicks = new HashMap<>();

    /** @param strength Energie-Stärke; bei 0 Energie wirken Passive mit {@code energy.minStrength} */
    public PassiveService(Platform platform, CrystalRegistry crystals, AbilityRegistry abilities,
                          PlayerDataStore players, Supplier<XmasConfig> config, EffectEngine effects,
                          ToDoubleFunction<PlayerData> strength) {
        this.platform = platform;
        this.crystals = crystals;
        this.abilities = abilities;
        this.players = players;
        this.config = config;
        this.effects = effects;
        this.strength = strength;
    }

    /** Einmal pro Server-Tick. */
    public void tick(long ticks) {
        for (PlayerHandle player : platform.onlinePlayers()) {
            if (!player.isAlive()) {
                continue;
            }
            PlayerData data = players.get(player.uuid());
            Map<String, PassiveAbility> now = unlocked(data);
            Map<String, PassiveAbility> before = active.put(player.uuid(), now);
            if (before != null) {
                before.forEach((id, passive) -> {
                    if (!now.containsKey(id)) {
                        passive.stop(player);
                    }
                });
            }
            Map<String, Long> started = startTicks.computeIfAbsent(player.uuid(), id -> new HashMap<>());
            started.keySet().retainAll(now.keySet());
            if (now.isEmpty()) {
                continue;
            }
            Crystal crystal = crystals.get(data.crystalId()).orElseThrow();
            double power = strength.applyAsDouble(data);
            AbilityContext context = new AbilityContext(player, data, crystal, effects,
                    config.get().crystal(crystal.id()).damageMultiplier,
                    power > 0 ? power : config.get().energy.minStrength);
            for (PassiveAbility passive : now.values()) {
                // Neu freigeschaltete Passive wirken sofort, nicht erst beim nächsten Intervall.
                long since = started.computeIfAbsent(passive.id(), id -> ticks);
                if ((ticks - since) % Math.max(1, passive.tickInterval()) == 0) {
                    passive.tick(context);
                }
            }
        }
    }

    /** Wirkt diese Passive gerade bei dem Spieler? */
    public boolean isActive(UUID player, String abilityId) {
        return active.getOrDefault(player, Map.of()).containsKey(abilityId);
    }

    private Map<String, PassiveAbility> unlocked(PlayerData data) {
        XmasConfig cfg = config.get();
        Optional<Crystal> crystal = crystals.get(data.crystalId());
        if (!cfg.general.abilitiesEnabled || crystal.isEmpty() || !cfg.crystal(crystal.get().id()).enabled) {
            return Map.of();
        }
        Map<String, PassiveAbility> out = new LinkedHashMap<>();
        for (Ability ability : abilities.forCrystal(crystal.get().id())) {
            if (ability instanceof PassiveAbility passive && passive.isUnlocked(data)
                    && cfg.abilityEnabled(passive.id())) {
                out.put(passive.id(), passive);
            }
        }
        return out;
    }

    /** Minecraft legt beim Respawn ein neues Spieler-Objekt an: Passive neu anwenden. */
    @Override
    public void onRespawn(PlayerHandle player) {
        active.remove(player.uuid());
        startTicks.remove(player.uuid());
    }

    @Override
    public void onQuit(UUID uuid) {
        Map<String, PassiveAbility> before = active.remove(uuid);
        startTicks.remove(uuid);
        if (before != null) {
            platform.player(uuid).ifPresent(player -> before.values().forEach(p -> p.stop(player)));
        }
    }
}
