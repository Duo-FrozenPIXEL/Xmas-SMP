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
            new PowerInfo("fire.flame_burst", 1, 1, "Phönixsprung",
                    "Mit Feuerschwingen abheben, bei der Landung explodiert ein Feuerring. Nochmal: Sturzflug."),
            new PowerInfo("fire.meteor", 2, 1, "Komet",
                    "Ein Komet schlägt im Fadenkreuz ein. Nochmal: Sein Kern rast als Bumerang zu dir zurück."),
            new PowerInfo("fire.inferno_sun", 3, 2, "Inferno-Sonne",
                    "Eine Sonne mit Planeten verbrennt Gegner in Sichtlinie und kollabiert zur Supernova."),
            new PowerInfo("fire.ember_heart", 0, 1, "Glutherz", "Feuer und Lava können dir nichts anhaben."),
            new PowerInfo("fire.ember_blade", 0, 2, "Glutklinge", "Nahkampftreffer setzen Gegner in Brand."),

            new PowerInfo("earth.quake", 1, 1, "Kettenbeben",
                    "Schockwelle; jeder Getroffene löst ein eigenes Nachbeben aus. Springen weicht aus."),
            new PowerInfo("earth.boulder", 2, 1, "Felsorbit",
                    "Drei Felsen umkreisen dich und blocken je einen Schlag. Nochmal: einen Felsen werfen."),
            new PowerInfo("earth.titan_slam", 3, 2, "Titanenfaust",
                    "Über dir formt sich eine Steinfaust und zerschmettert den Boden; Säulen brechen hervor."),
            new PowerInfo("earth.steadfast", 0, 1, "Standfest", "Du nimmst nur halben Rückstoß."),
            new PowerInfo("earth.miners_blood", 0, 2, "Bergmannsblut", "Stein und Erz abbauen gibt Eile."),

            new PowerInfo("wind.gust", 1, 1, "Echo-Böe",
                    "Sturmsprung nach vorn, der Gegner wegfegt. Nochmal: zurück zu deinem Windecho."),
            new PowerInfo("wind.tornado", 2, 1, "Lenk-Tornado",
                    "Ein Tornado, den du mit deinem Blick steuerst. In Glut wird er zum Feuertornado."),
            new PowerInfo("wind.storm_eye", 3, 2, "Sturmauge",
                    "Reißt alle unter freiem Himmel in die Luft und schmettert sie zu Boden."),
            new PowerInfo("wind.featherfall", 0, 1, "Federleicht", "Kein Fallschaden."),
            new PowerInfo("wind.double_jump", 0, 2, "Doppelsprung", "Leertaste doppelt tippen: ein zweiter Sprung in der Luft."),

            new PowerInfo("shadow.shadow_step", 1, 1, "Schattenschritt",
                    "Hinter das Ziel springen. Zurück bleibt ein Trugbild, das bei Berührung explodiert."),
            new PowerInfo("shadow.soul_ban", 2, 1, "Seelenketten",
                    "Kettet Gegner an deinen Seelenanker. Bleiben heißt ausbluten, Losreißen tut weh."),
            new PowerInfo("shadow.nightfall", 3, 2, "Nachtfall",
                    "Schattendomäne: Du bist unsichtbar und springst dreimal frei; jeder Sprung setzt ein Seelenmal."),
            new PowerInfo("shadow.night_eye", 0, 1, "Nachtauge", "Du siehst im Dunkeln."),
            new PowerInfo("shadow.cloak", 0, 2, "Schattenmantel", "Schleichen im Dunkeln macht unsichtbar."),

            new PowerInfo("nature.vine_snare", 1, 1, "Rankenwurf",
                    "Auf Gegner: fesselt sie. Auf Blöcke: Ranke als Enterhaken, der dich hinzieht."),
            new PowerInfo("nature.blossom_heal", 2, 1, "Lotusgarten",
                    "Ein Lotus heilt dich und Verbündete; am Ende platzt er auf und stößt Gegner fort."),
            new PowerInfo("nature.world_tree", 3, 2, "Weltenbaum",
                    "Ein Baum heilt Verbündete und schlägt mit Wurzeln zu. Gegner können ihn fällen."),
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
