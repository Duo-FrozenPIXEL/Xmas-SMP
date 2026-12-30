package de.xmassmp.config;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Standardwerte aller Kräfte – einzige Quelle für {@code abilities} in {@code config.jsonc}. Schaden
 * und Heilung in Herzen, Zeiten in Sekunden; {@code …Ticks} sind an die Animation gebunden (20 = 1 s).
 */
final class AbilityDefaults {

    private AbilityDefaults() {
    }

    static Map<String, Map<String, Object>> create() {
        Map<String, Map<String, Object>> all = new LinkedHashMap<>();
        put(all, XmasConfig.COMMON, "hitPassiveMobs", false, "controlWindowSeconds", 6, "radiusBase", 0.8,
                "chargeDelaySeconds", 0.4, "formPrimaryCooldownFactor", 0.4, "ultimateInterruptHearts", 3, "ultimateInterruptCooldownFactor", 0.5,
                "ultimateLockAfterRespawnSeconds", 10, "ultimateWarningRange", 48, "tier2Aura", true);

        put(all, "fire.ember_heart", "enabled", true);
        put(all, "fire.ember_blade", "enabled", true, "burnSeconds", 3, "perTargetCooldownSeconds", 4);
        put(all, "fire.flame_burst", "enabled", true, "cooldownSeconds", 14, "charges", 3, "range", 16, "hitDamageHearts", 1.5, "finisherDamageHearts", 2.5,
                "radius", 4, "burnSeconds", 1.5);
        put(all, "fire.meteor", "enabled", true, "cooldownSeconds", 32, "durationSeconds", 8, "bonusHearts", 0.5, "explosionDamageHearts", 1,
                "explosionRadius", 3, "lanceDamageHearts", 2.5, "range", 28);
        put(all, "fire.inferno_sun", "enabled", true, "cooldownSeconds", 150, "durationSeconds", 12, "maxExtraSeconds", 8, "killExtraSeconds", 4,
                "killHealHearts", 3, "absorptionLevel", 2, "bonusHearts", 0.5, "splashDamageHearts", 0.75, "featherSeconds", 1.5,
                "featherRange", 18, "featherDamageHearts", 0.75, "finaleRadius", 6, "finaleDamageHearts", 2);

        put(all, "earth.steadfast", "enabled", true, "knockbackResistance", 0.5);
        put(all, "earth.miners_blood", "enabled", true, "hasteLevel", 2, "durationSeconds", 4);
        put(all, "earth.quake", "enabled", true, "cooldownSeconds", 14, "charges", 3, "range", 16, "hitDamageHearts", 1.5, "finisherDamageHearts", 3,
                "slownessSeconds", 1.5);
        put(all, "earth.boulder", "enabled", true, "cooldownSeconds", 35, "durationSeconds", 10, "bonusHearts", 0.5, "throwDamageHearts", 1.5,
                "range", 24, "slownessSeconds", 1.5);
        put(all, "earth.titan_slam", "enabled", true, "cooldownSeconds", 150, "durationSeconds", 12, "maxExtraSeconds", 8, "killExtraSeconds", 4,
                "killHealHearts", 3, "absorptionLevel", 3, "growth", 0.45, "bonusHearts", 0.75, "splashDamageHearts", 1,
                "stompRadius", 4.5, "stompDamageHearts", 1.25, "stompPauseSeconds", 1.5, "finaleRadius", 6, "finaleDamageHearts", 2);

        put(all, "wind.featherfall", "enabled", true);
        put(all, "wind.double_jump", "enabled", true, "power", 0.75, "cooldownSeconds", 2);
        put(all, "wind.gust", "enabled", true, "cooldownSeconds", 12, "charges", 3, "range", 16, "hitDamageHearts", 1.25, "finisherDamageHearts", 2.75);
        put(all, "wind.tornado", "enabled", true, "cooldownSeconds", 35, "durationSeconds", 7, "pullRadius", 3, "speed", 0.34, "range", 24,
                "damageHeartsPerSecond", 0.75, "bonusHearts", 0.4, "burstDamageHearts", 1.5);
        put(all, "wind.storm_eye", "enabled", true, "cooldownSeconds", 150, "durationSeconds", 12, "maxExtraSeconds", 8, "killExtraSeconds", 4,
                "killHealHearts", 3, "absorptionLevel", 1, "bonusHearts", 0.5, "splashDamageHearts", 0.75, "boltSeconds", 1.5,
                "boltRange", 18, "boltDamageHearts", 1, "finaleRadius", 7, "finaleDamageHearts", 2);

        put(all, "shadow.night_eye", "enabled", true);
        put(all, "shadow.cloak", "enabled", true, "maxLightLevel", 5, "sneakSeconds", 2, "lockoutSeconds", 8);
        put(all, "shadow.shadow_step", "enabled", true, "cooldownSeconds", 14, "charges", 3, "range", 16, "blockRange", 10, "hitDamageHearts", 1.25,
                "finisherDamageHearts", 2.5, "executeBelow", 0.35, "executeBonusHearts", 1.5);
        put(all, "shadow.soul_ban", "enabled", true, "cooldownSeconds", 35, "range", 14, "maxTargets", 3, "damageHearts", 0.75, "durationSeconds", 7,
                "leashLength", 6, "drainHeartsPerSecond", 0.5, "drainHealFactor", 0.5, "bonusHearts", 0.4, "yankDamageHearts", 1.5);
        put(all, "shadow.nightfall", "enabled", true, "cooldownSeconds", 150, "durationSeconds", 12, "maxExtraSeconds", 8, "killExtraSeconds", 4,
                "killHealHearts", 3, "absorptionLevel", 1, "bonusHearts", 0.4, "phantomDamageHearts", 0.75, "healHeartsPerHit", 0.5,
                "executeBelow", 0.25, "executeBonusHearts", 1, "finaleRadius", 8, "finaleDamageHearts", 2.25);

        put(all, "nature.root_strength", "enabled", true, "combatLockSeconds", 5);
        put(all, "nature.rich_harvest", "enabled", true, "doubleHarvestChance", 0.25);
        put(all, "nature.vine_snare", "enabled", true, "cooldownSeconds", 14, "charges", 3, "range", 15, "swingRange", 22, "hitDamageHearts", 1.25,
                "finisherDamageHearts", 2.25, "rootSeconds", 1.2, "poisonSeconds", 3);
        put(all, "nature.blossom_heal", "enabled", true, "cooldownSeconds", 35, "durationSeconds", 9, "healHearts", 2, "bonusHearts", 0.4,
                "lifestealHearts", 0.4, "poisonSeconds", 2, "maxSeeds", 5, "seedDamageHearts", 0.6);
        put(all, "nature.world_tree", "enabled", true, "cooldownSeconds", 150, "durationSeconds", 12, "maxExtraSeconds", 8, "killExtraSeconds", 4,
                "killHealHearts", 3, "absorptionLevel", 2, "growth", 0.25, "bonusHearts", 0.5, "splashDamageHearts", 0.75,
                "healHeartsPerSecond", 0.4, "rootEverySeconds", 1.75, "rootRange", 16, "rootDamageHearts", 0.75,
                "finaleRadius", 6, "finaleDamageHearts", 1.75, "finaleHealHearts", 3);
        return all;
    }

    private static void put(Map<String, Map<String, Object>> all, String id, Object... pairs) {
        Map<String, Object> values = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            Object value = pairs[i + 1];
            values.put((String) pairs[i], value instanceof Number n ? (Object) n.doubleValue() : value);
        }
        all.put(id, values);
    }
}
