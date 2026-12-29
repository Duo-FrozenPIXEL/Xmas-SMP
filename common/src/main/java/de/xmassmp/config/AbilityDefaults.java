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
                "ultimateInterruptHearts", 3, "ultimateInterruptCooldownFactor", 0.5,
                "ultimateLockAfterRespawnSeconds", 10, "ultimateWarningRange", 48, "tier2Aura", true);

        put(all, "fire.ember_heart", "enabled", true);
        put(all, "fire.ember_blade", "enabled", true, "burnSeconds", 3, "perTargetCooldownSeconds", 4);
        put(all, "fire.flame_burst", "enabled", true, "cooldownSeconds", 18, "damageHearts", 2.5, "radius", 5,
                "burnSeconds", 4, "diveBonusHearts", 0.5);
        put(all, "fire.meteor", "enabled", true, "cooldownSeconds", 40, "range", 30, "centerDamageHearts", 3,
                "edgeDamageHearts", 2, "radius", 4, "burnSeconds", 2, "coreSeconds", 4, "returnDamageHearts", 1);
        put(all, "fire.inferno_sun", "enabled", true, "cooldownSeconds", 180, "radius", 12, "beams", 6,
                "beamDamageHearts", 1.25, "beamBurnSeconds", 1, "maxBeamsPerTarget", 3, "collapseRadius", 7,
                "collapseDamageHearts", 1.5);

        put(all, "earth.steadfast", "enabled", true, "knockbackResistance", 0.5);
        put(all, "earth.miners_blood", "enabled", true, "hasteLevel", 2, "durationSeconds", 4);
        put(all, "earth.quake", "enabled", true, "cooldownSeconds", 18, "damageHearts", 2, "radius", 6,
                "slownessSeconds", 3, "aftershockDamageHearts", 1, "aftershockRadius", 2.5);
        put(all, "earth.boulder", "enabled", true, "cooldownSeconds", 40, "durationSeconds", 10,
                "directDamageHearts", 1.5, "splashDamageHearts", 1, "splashRadius", 2.5, "slownessSeconds", 2);
        put(all, "earth.titan_slam", "enabled", true, "cooldownSeconds", 180, "radius", 9, "innerDamageHearts", 4,
                "middleDamageHearts", 3, "outerDamageHearts", 2, "pillarDamageHearts", 2, "pillarTargets", 6,
                "slownessSeconds", 3);

        put(all, "wind.featherfall", "enabled", true);
        put(all, "wind.double_jump", "enabled", true, "power", 0.75, "cooldownSeconds", 2);
        put(all, "wind.gust", "enabled", true, "cooldownSeconds", 15, "damageHearts", 1, "range", 6,
                "knockback", 1.6, "echoSeconds", 3);
        put(all, "wind.tornado", "enabled", true, "cooldownSeconds", 40, "durationSeconds", 5, "pullRadius", 4,
                "damageHeartsPerSecond", 0.5);
        put(all, "wind.storm_eye", "enabled", true, "cooldownSeconds", 180, "radius", 10, "holdSeconds", 2,
                "slamDamageHearts", 3, "slownessSeconds", 2);

        put(all, "shadow.night_eye", "enabled", true);
        put(all, "shadow.cloak", "enabled", true, "maxLightLevel", 5, "sneakSeconds", 2, "lockoutSeconds", 8);
        put(all, "shadow.shadow_step", "enabled", true, "cooldownSeconds", 18, "targetRange", 20, "blockRange", 12,
                "ambushBonusHearts", 1.5, "ambushSeconds", 3, "decoyDamageHearts", 1, "decoyRadius", 2.5);
        put(all, "shadow.soul_ban", "enabled", true, "cooldownSeconds", 40, "radius", 7, "damageHearts", 1,
                "chainSeconds", 5, "drainHeartsPerSecond", 0.3, "drainHealFactor", 0.5, "snapDamageHearts", 1.5,
                "darknessSeconds", 3);
        put(all, "shadow.nightfall", "enabled", true, "cooldownSeconds", 180, "radius", 10, "durationSeconds", 8,
                "freeSteps", 3, "markDamageHearts", 2, "maxMarks", 3);

        put(all, "nature.root_strength", "enabled", true, "combatLockSeconds", 5);
        put(all, "nature.rich_harvest", "enabled", true, "doubleHarvestChance", 0.25);
        put(all, "nature.vine_snare", "enabled", true, "cooldownSeconds", 18, "range", 16, "rootSeconds", 2,
                "damageHearts", 1, "swingRange", 22, "swingCooldownFactor", 0.6);
        put(all, "nature.blossom_heal", "enabled", true, "cooldownSeconds", 45, "radius", 5, "durationSeconds", 5,
                "healHeartsPerSecond", 1, "bloomKnockback", 0.9);
        put(all, "nature.world_tree", "enabled", true, "cooldownSeconds", 180, "radius", 9, "durationSeconds", 10,
                "healHeartsPerSecond", 1, "rootDamageHearts", 1.5, "rootSeconds", 1, "maxRootsPerTarget", 2,
                "absorptionSeconds", 15, "hitsToFell", 8);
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
