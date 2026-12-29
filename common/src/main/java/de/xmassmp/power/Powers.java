package de.xmassmp.power;

import de.xmassmp.ability.AbilityRegistry;

import java.util.List;

/** Meldet alle Kristall-Kräfte an. */
public final class Powers {

    private Powers() {
    }

    public static void registerAll(AbilityRegistry registry, PowerRuntime runtime, Passives passives) {
        passives.create().forEach(registry::register);
        for (List<Power> crystal : List.of(FirePowers.create(runtime), EarthPowers.create(runtime), WindPowers.create(runtime),
                ShadowPowers.create(runtime), NaturePowers.create(runtime))) {
            crystal.forEach(registry::register);
        }
    }
}
