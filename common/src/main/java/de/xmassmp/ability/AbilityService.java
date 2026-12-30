package de.xmassmp.ability;

import de.xmassmp.config.XmasConfig;
import de.xmassmp.crystal.Crystal;
import de.xmassmp.crystal.CrystalModels;
import de.xmassmp.effect.EffectEngine;
import de.xmassmp.platform.PlayerHandle;
import de.xmassmp.player.PlayerData;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.DoubleSupplier;
import java.util.function.IntUnaryOperator;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import java.util.function.ToDoubleFunction;

/** Prüft Freischaltung, Schalter und Cooldown und löst aktive Fähigkeiten aus. */
public final class AbilityService {

    /** Schlüssel des Event-Modifikators, der alle Cooldowns skaliert. */
    public static final String COOLDOWN_MODIFIER = "cooldown_multiplier";

    /**
     * {@code BROKEN}: Kristall ohne Energie, alle aktiven Fähigkeiten ruhen. {@code LOW_ENERGY}: zu
     * wenig Energie für diesen Slot (bei 1–2 Energie gibt es nur die Primärkraft). {@code REJECTED}: Die Kraft
     * selbst hat abgelehnt, siehe {@link ActiveAbility#problem}. {@code TOO_FAST}: nächste Ladung zu früh gedrückt.
     */
    public enum Result { ACTIVATED, DISABLED, LOCKED, BROKEN, LOW_ENERGY, ON_COOLDOWN, REJECTED, TOO_FAST }

    /** Verbrauchte Ladungen einer Kraft; nach einer vollen Cooldown-Länge ohne Nutzung sind alle zurück. */
    private record Spent(int count, long lastMillis) {
    }

    private final Map<UUID, Map<String, Spent>> spent = new HashMap<>();

    private final Supplier<XmasConfig> config;
    private final EffectEngine effects;
    private final LongSupplier clockMillis;
    private final DoubleSupplier eventCooldownMultiplier;
    private final ToDoubleFunction<PlayerData> strength;
    private final IntUnaryOperator requiredEnergy;
    private BiConsumer<PlayerHandle, String> onRejected = (player, message) -> { };

    /**
     * @param strength Energie-Stärke eines Spielers; 0 schaltet seine Fähigkeiten ab
     */
    public AbilityService(Supplier<XmasConfig> config, EffectEngine effects, LongSupplier clockMillis,
                          DoubleSupplier eventCooldownMultiplier, ToDoubleFunction<PlayerData> strength) {
        this(config, effects, clockMillis, eventCooldownMultiplier, strength, slot -> 0);
    }

    /**
     * @param requiredEnergy Mindest-Energie je Slot (1–3), siehe {@code energy.access}
     */
    public AbilityService(Supplier<XmasConfig> config, EffectEngine effects, LongSupplier clockMillis,
                          DoubleSupplier eventCooldownMultiplier, ToDoubleFunction<PlayerData> strength,
                          IntUnaryOperator requiredEnergy) {
        this.requiredEnergy = requiredEnergy;
        this.config = config;
        this.effects = effects;
        this.clockMillis = clockMillis;
        this.eventCooldownMultiplier = eventCooldownMultiplier;
        this.strength = strength;
    }

    /** Empfänger der Meldungen aus {@link ActiveAbility#problem}, z. B. die Actionbar. */
    public void setRejectionHandler(BiConsumer<PlayerHandle, String> handler) {
        this.onRejected = handler;
    }

    public Result tryActivate(PlayerHandle player, PlayerData data, Crystal crystal, ActiveAbility ability) {
        XmasConfig cfg = config.get();
        XmasConfig.CrystalSettings settings = cfg.crystal(crystal.id());
        if (!cfg.general.enabled || !cfg.general.abilitiesEnabled || !settings.enabled
                || !cfg.abilityEnabled(ability.id())
                || !crystal.id().equals(data.crystalId())) {
            return Result.DISABLED;
        }
        if (data.tier() < requiredTier(ability)) {
            return Result.LOCKED;
        }
        double power = strength.applyAsDouble(data);
        if (power <= 0) {
            return Result.BROKEN;
        }
        if (data.energy() < requiredEnergy.applyAsInt(ability.slot())) {
            return Result.LOW_ENERGY;
        }
        long now = clockMillis.getAsLong();
        if (data.isOnCooldown(ability.id(), now)) {
            return Result.ON_COOLDOWN;
        }
        int steps = Math.max(1, ability.charges());
        long cooldown = effectiveCooldownMillis(ability, settings);
        int used = usedCharges(data.uuid(), ability, now, cooldown);
        if (used > 0 && now - spent.get(data.uuid()).get(ability.id()).lastMillis() < ability.chargeDelay().toMillis()) {
            return Result.TOO_FAST;
        }
        AbilityContext context = new AbilityContext(player, data, crystal, effects, settings.damageMultiplier, power,
                used + 1, steps);
        String problem = ability.problem(context);
        if (problem != null) {
            onRejected.accept(player, problem);
            return Result.REJECTED;
        }
        if (used + 1 >= steps) {
            refill(data.uuid(), ability.id());
            data.setCooldownUntil(ability.id(), now + cooldown);
        } else {
            spent.computeIfAbsent(data.uuid(), k -> new HashMap<>()).put(ability.id(), new Spent(used + 1, now));
        }
        ability.activate(context);
        return Result.ACTIVATED;
    }

    private int usedCharges(UUID player, ActiveAbility ability, long now, long cooldown) {
        Spent entry = spent.getOrDefault(player, Map.of()).get(ability.id());
        return entry == null || entry.count() >= ability.charges() || now - entry.lastMillis() >= cooldown ? 0 : entry.count();
    }

    /** Übrige Ladungen für das HUD; der Cooldown wird hier nicht betrachtet. */
    public int chargesLeft(PlayerData data, ActiveAbility ability) {
        return Math.max(1, ability.charges()) - usedCharges(data.uuid(), ability, clockMillis.getAsLong(),
                effectiveCooldownMillis(ability, ability.crystalId()));
    }

    /** Gibt alle Ladungen zurück. */
    public void refill(UUID player, String abilityId) {
        Map<String, Spent> map = spent.get(player);
        if (map != null) {
            map.remove(abilityId);
        }
    }

    /** Mindest-Tier einer Fähigkeit; die Ultimate (Slot 3) braucht immer Tier 2. */
    public static int requiredTier(ActiveAbility ability) {
        return ability.slot() == Crystal.SLOTS ? Math.max(CrystalModels.MAX_TIER, ability.requiredTier())
                : ability.requiredTier();
    }

    /** Mindest-Energie für einen Slot. */
    public int requiredEnergy(int slot) {
        return requiredEnergy.applyAsInt(slot);
    }

    /** Cooldown nach Config- und Event-Multiplikatoren, z. B. für die HUD-Anzeige. */
    public long effectiveCooldownMillis(ActiveAbility ability, String crystalId) {
        return effectiveCooldownMillis(ability, config.get().crystal(crystalId));
    }

    long effectiveCooldownMillis(ActiveAbility ability, XmasConfig.CrystalSettings settings) {
        double factor = settings.cooldownMultiplier * eventCooldownMultiplier.getAsDouble();
        return Math.max(0, Math.round(ability.cooldown().toMillis() * factor));
    }
}
