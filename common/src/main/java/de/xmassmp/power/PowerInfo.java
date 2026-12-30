package de.xmassmp.power;

import de.xmassmp.text.LocalizedText;

import java.util.List;

/**
 * Name und Kurzbeschreibung jeder Kraft für Lore, HUD-Meldungen und {@code /kristall}.
 *
 * @param slot 1 = Primär, 2 = Sekundär, 3 = Ultimate, 0 = Passive
 * @param tier Tier, ab dem sie wirkt
 */
public record PowerInfo(String id, int slot, int tier, String name, String description) {

    public static final List<PowerInfo> ALL = List.of(
            new PowerInfo("fire.flame_burst", 1, 1, "Phönixsturz",
                    "3 Ladungen: zweimal als Flamme in den Gegner rasen, beim dritten Mal aus der Luft auf ihn herabstürzen."),
            new PowerInfo("fire.meteor", 2, 1, "Sonnenklinge",
                    "Deine Waffe glüht, jeder dritte Treffer explodiert. Nochmal: sie als Lanze werfen, die den Gegner verfolgt."),
            new PowerInfo("fire.inferno_sun", 3, 2, "Phönixgestalt",
                    "Verwandlung: Flügelschläge in der Luft, Treffer explodieren, Glutfedern jagen den Gegner."),
            new PowerInfo("fire.ember_heart", 0, 1, "Glutherz", "Feuer und Lava können dir nichts anhaben."),
            new PowerInfo("fire.ember_blade", 0, 2, "Glutklinge", "Nahkampftreffer setzen Gegner in Brand."),

            new PowerInfo("earth.quake", 1, 1, "Jagdspalte",
                    "3 Ladungen: eine Erdspalte läuft dem Gegner nach; die dritte schleudert ihn hoch und ein Fels schlägt ihn herunter."),
            new PowerInfo("earth.boulder", 2, 1, "Felsorbit",
                    "Wuchtige Waffe und drei Felsen, die je einen Schlag blocken. Nochmal: ein Fels verfolgt den Gegner."),
            new PowerInfo("earth.titan_slam", 3, 2, "Titanengestalt",
                    "Verwandlung: Du wächst zum Titanen, Schläge beben und jede Landung ist ein Stampfer."),
            new PowerInfo("earth.steadfast", 0, 1, "Standfest", "Du nimmst nur halben Rückstoß."),
            new PowerInfo("earth.miners_blood", 0, 2, "Bergmannsblut", "Stein und Erz abbauen gibt Eile."),

            new PowerInfo("wind.gust", 1, 1, "Sturmschnitt",
                    "3 Ladungen: durch den Gegner hindurchrasen; der dritte Schnitt reißt ihn mit dir in die Luft, dann trifft der Blitz."),
            new PowerInfo("wind.tornado", 2, 1, "Jagdtornado",
                    "Ein Tornado jagt den Gegner, deine Waffe schlägt Blitze. Nochmal: er explodiert. In Glut wird er zum Feuertornado."),
            new PowerInfo("wind.storm_eye", 3, 2, "Sturmgott",
                    "Verwandlung: rasend schnell, Sprünge in der Luft, Blitze jagen den Gegner und springen über."),
            new PowerInfo("wind.featherfall", 0, 1, "Federleicht", "Kein Fallschaden."),
            new PowerInfo("wind.double_jump", 0, 2, "Doppelsprung", "Leertaste doppelt tippen: ein zweiter Sprung in der Luft."),

            new PowerInfo("shadow.shadow_step", 1, 1, "Schattenschritt",
                    "3 Ladungen: hinter den Gegner springen und zuschlagen; der dritte Sprung richtet Geschwächte hin."),
            new PowerInfo("shadow.soul_ban", 2, 1, "Seelenketten",
                    "Kettet Gegner an dich: Sie bluten aus und du heilst. Nochmal: alle zu dir heranreißen."),
            new PowerInfo("shadow.nightfall", 3, 2, "Albtraumgestalt",
                    "Verwandlung: Phantome wiederholen deine Treffer, du saugst Leben und richtest Geschwächte hin."),
            new PowerInfo("shadow.night_eye", 0, 1, "Nachtauge", "Du siehst im Dunkeln."),
            new PowerInfo("shadow.cloak", 0, 2, "Schattenmantel", "Schleichen im Dunkeln macht unsichtbar."),

            new PowerInfo("nature.vine_snare", 1, 1, "Rankenpeitsche",
                    "3 Ladungen: reißt Gegner zu dir (oder dich zum Block); die dritte fesselt und vergiftet."),
            new PowerInfo("nature.blossom_heal", 2, 1, "Dornenklinge",
                    "Treffer heilen dich, vergiften und pflanzen Blutsamen. Nochmal: alle Samen platzen."),
            new PowerInfo("nature.world_tree", 3, 2, "Waldwächter",
                    "Verwandlung: Du wächst und heilst dich, Wurzeln jagen den Gegner, Treffer schlagen Dornenwellen."),
            new PowerInfo("nature.root_strength", 0, 1, "Wurzelkraft", "Regeneration auf Gras, Moos und Laub."),
            new PowerInfo("nature.rich_harvest", 0, 2, "Reiche Ernte", "Glück, und Ernten verdoppeln sich manchmal."));

    public static PowerInfo byId(String id) {
        return ALL.stream().filter(info -> info.id().equals(id)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unbekannte Kraft: " + id));
    }

    /** Name der Kraft in einem Slot (1–3) oder {@code null}. */
    public static String slotName(String crystalId, int slot) {
        return ALL.stream().filter(i -> i.slot() == slot && i.crystalId().equals(crystalId))
                .map(PowerInfo::name).findFirst().orElse(null);
    }

    public static List<PowerInfo> of(String crystalId) {
        return ALL.stream().filter(info -> info.crystalId().equals(crystalId)).toList();
    }

    public String crystalId() {
        return id.substring(0, id.indexOf('.'));
    }

    public LocalizedText displayName() {
        return LocalizedText.of("power.xmassmp." + id, name);
    }
}
