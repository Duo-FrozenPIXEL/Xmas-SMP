package de.xmassmp.totem;

import de.xmassmp.config.XmasConfig;
import de.xmassmp.effect.EffectEngine;
import de.xmassmp.effect.EffectHandle;
import de.xmassmp.energy.EnergyLedger;
import de.xmassmp.energy.EnergyService;
import de.xmassmp.hud.HudService;
import de.xmassmp.item.CustomItem;
import de.xmassmp.item.ItemSpec;
import de.xmassmp.platform.Platform;
import de.xmassmp.platform.PlayerHandle;
import de.xmassmp.platform.WorldRef;
import de.xmassmp.platform.XmasLogger;
import de.xmassmp.player.PlayerDataStore;
import de.xmassmp.player.PlayerListener;
import de.xmassmp.power.GroundMap;
import de.xmassmp.text.Messages;
import de.xmassmp.util.BlockPos;
import de.xmassmp.util.JsonFiles;
import de.xmassmp.util.Vec3;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Repair Kit als Totem (Regeln: docs/implementierungsplan.md, 1.6).
 *
 * <ul>
 *   <li>Aufstellen: global höchstens ein Totem; die Koordinaten gehen per Chat und Titel an alle.</li>
 *   <li>Teilnehmer ist, wer in den ersten {@code totem.joinSeconds} im Kreis steht. Die Grenze wird in
 *       jedem Tick geprüft: Wer sie überschreitet, ist sofort raus – in der Beitrittszeit darf man
 *       zurückkommen, danach nicht mehr. Auch wer stirbt oder sich ausloggt, scheidet aus.
 *       Ein Server-Neustart zählt nicht: Teilnehmer haben danach {@link #RECONNECT_GRACE_TICKS}, um
 *       zurückzukommen.</li>
 *   <li>Nach {@code totem.durationMinutes} zerbricht das Totem, erst dann bekommen alle verbliebenen
 *       Teilnehmer mit weniger als {@code totem.restoreTo} Energie genau diesen Wert.</li>
 *   <li>Zerstören dauert fest {@code breakSeconds + suspenseSeconds} (der Adapter liefert den
 *       Abbau-Fortschritt). Der {@link Countdown} zählt dabei ab {@code breakSeconds} herunter;
 *       loslassen, sterben oder wegschauen setzt ihn zurück. Bei 0 scheitert das Ritual für alle,
 *       das Repair Kit ist verloren.</li>
 * </ul>
 */
public final class TotemService implements PlayerListener {

    static final int TICKS_PER_SECOND = 20;
    /** Nach einem Neustart so lange dürfen Teilnehmer offline sein. */
    static final int RECONNECT_GRACE_TICKS = 60 * TICKS_PER_SECOND;
    /** Ankündigungen an alle bei dieser Restzeit in Sekunden. */
    private static final int[] ANNOUNCE_AT = {300, 60, 30, 10};
    /** Höchstens so oft geht „Totem wird angegriffen!“ in den Chat. */
    private static final int ATTACK_BROADCAST_TICKS = 10 * TICKS_PER_SECOND;
    /** So weit darf man über den Ring treten, bevor es als Verlassen zählt (halbe Spielerbreite + Lag). */
    private static final double EDGE_TOLERANCE = 0.5;
    /** Ab diesem Abstand zum Ring warnt das HUD. */
    private static final double EDGE_WARNING = 2.5;
    /** Wer kürzer als das am Totem kratzt, bekommt keinen Abbruch-Auftritt (verhindert Sound-Spam). */
    private static final int MIN_SHOW_TICKS = 30;
    /** Obergrenze, falls der Adapter nie einen Abbruch meldet. */
    private static final int SHOW_MAX_TICKS = 60 * 60 * TICKS_PER_SECOND;

    /** Laufendes Totem. Wird in {@code totem.json} gespeichert. */
    static final class Active {
        String world;
        int x;
        int y;
        int z;
        String placedBy;
        long ageTicks;
        long totalTicks;
        Set<UUID> participants = new LinkedHashSet<>();
        Set<UUID> eliminated = new LinkedHashSet<>();

        WorldRef worldRef() {
            return new WorldRef(world);
        }

        BlockPos pos() {
            return new BlockPos(x, y, z);
        }
    }

    private final Platform platform;
    private final PlayerDataStore players;
    private final Supplier<XmasConfig> config;
    private final EnergyService energy;
    private final EffectEngine effects;
    private final HudService hud;
    private final XmasLogger logger;
    private final Path file;
    private Active active;
    private EffectHandle ambience;
    private EffectHandle show;
    /** Abbruch erst im nächsten Tick zeigen: Minecraft meldet ihn auch direkt vor dem Zerstören. */
    private boolean abortPending;
    /** Angreifer → Tick, an dem sein Abbauen begann. */
    private final Map<UUID, Long> attackers = new HashMap<>();
    /** Wer schon begrüßt wurde; beim Wiedereintritt gibt es nur einen kurzen Hinweis. */
    private final Set<UUID> greeted = new HashSet<>();
    private int lastNumber = -1;
    private long reconnectUntilAge = -1;
    private long lastAttackBroadcast = Long.MIN_VALUE / 2;
    private long tick;

    public TotemService(Platform platform, PlayerDataStore players, Supplier<XmasConfig> config, EnergyService energy,
                        EffectEngine effects, HudService hud, XmasLogger logger) {
        this.platform = platform;
        this.players = players;
        this.config = config;
        this.energy = energy;
        this.effects = effects;
        this.hud = hud;
        this.logger = logger;
        this.file = platform.dataDirectory().resolve("totem.json");
        hud.addSuffix(this::hudSuffix);
    }

    // ------------------------------------------------------------------ Abfragen

    public boolean isActive() {
        return active != null;
    }

    public Optional<String> status() {
        if (active == null) {
            return Optional.empty();
        }
        long left = Math.max(0, active.totalTicks - active.ageTicks);
        return Optional.of("Totem bei " + where(active) + " · noch " + HudService.formatSeconds(left * 50)
                + " · " + remaining(active) + " Teilnehmer · aufgestellt von " + active.placedBy);
    }

    // ------------------------------------------------------------------ Aufstellen

    /**
     * Rechtsklick mit dem Repair Kit auf einen Block.
     *
     * @param pos Stelle für das Totem (über dem angeklickten Block)
     * @return {@code true}, wenn der Klick behandelt wurde
     */
    public boolean tryPlace(PlayerHandle player, WorldRef world, BlockPos pos) {
        XmasConfig cfg = config.get();
        if (!CustomItem.REPAIR_KIT.itemId().equals(player.mainHandItem())) {
            return false;
        }
        if (!cfg.totem.enabled) {
            hud.flash(player, "§7Repair Kits sind gerade abgeschaltet.");
            return true;
        }
        if (active != null) {
            hud.flash(player, "§cEs läuft schon ein Totem bei " + where(active) + ".");
            return true;
        }
        if (!platform.totemHost().place(world, pos)) {
            hud.flash(player, "§7Hier kann das Totem nicht stehen.");
            return true;
        }
        if (!player.consumeMainHand(CustomItem.REPAIR_KIT.itemId(),
                Map.of(ItemSpec.DATA_TYPE, CustomItem.REPAIR_KIT.id()))) {
            platform.totemHost().remove(world, pos);
            return true;
        }
        Active totem = new Active();
        totem.world = world.id();
        totem.x = pos.x();
        totem.y = pos.y();
        totem.z = pos.z();
        totem.placedBy = player.name();
        totem.totalTicks = cfg.totem.durationMinutes * 60L * TICKS_PER_SECOND;
        active = totem;
        attackers.clear();
        reconnectUntilAge = -1;
        save();
        startAmbience();
        effects.play(TotemShow.place(cfg.totem.radius), world, pos.topCenter().add(0, -1, 0));
        String coords = where(totem);
        for (PlayerHandle online : platform.onlinePlayers()) {
            if (cfg.totem.announceCoordinates) {
                online.showTitle("§d✚ Repair-Totem", "§f" + coords, 10, 70, 20);
            }
        }
        broadcast("§d" + player.name() + "§7 hat ein §dRepair-Totem§7 aufgestellt"
                + (cfg.totem.announceCoordinates ? " bei §f" + coords : "") + "§7. Wer in den ersten "
                + cfg.totem.joinSeconds + " s im Kreis (" + cfg.totem.radius + " Blöcke) steht und "
                + cfg.totem.durationMinutes + " Minuten bleibt, bekommt " + cfg.totem.restoreTo + " Energie.");
        return true;
    }

    // ------------------------------------------------------------------ Ablauf

    /** Einmal pro Server-Tick. */
    public void tick(long ticks) {
        this.tick = ticks;
        Active totem = active;
        if (totem == null) {
            return;
        }
        XmasConfig cfg = config.get();
        totem.ageTicks++;
        if (totem.ageTicks % TICKS_PER_SECOND == 0) {
            if (!platform.totemHost().isPresent(totem.worldRef(), totem.pos())) {
                fail(null, "§7Das Repair-Totem bei §f" + where(totem) + "§7 ist verschwunden.");
                return;
            }
            dropOffline(totem);
            announceRemaining(totem);
            save();
        }
        updateMembers(totem, cfg);
        tickAttack(totem, cfg);
        if (totem.ageTicks >= totem.totalTicks) {
            complete(totem, cfg);
        }
    }

    private boolean isJoining(Active totem) {
        return totem.ageTicks <= config.get().totem.joinSeconds * (long) TICKS_PER_SECOND;
    }

    /** Jeden Tick: Wer die Grenze überschreitet, merkt es sofort. */
    private void updateMembers(Active totem, XmasConfig cfg) {
        boolean joining = isJoining(totem);
        for (PlayerHandle player : platform.onlinePlayers()) {
            UUID uuid = player.uuid();
            if (!player.isAlive()) {
                continue; // onDeath kümmert sich darum
            }
            if (totem.participants.contains(uuid)) {
                if (edgeDistance(totem, player, cfg) < -EDGE_TOLERANCE) {
                    leave(totem, player, joining, cfg);
                }
            } else if (joining && !totem.eliminated.contains(uuid) && isInside(totem, player, cfg)) {
                totem.participants.add(uuid);
                if (greeted.add(uuid)) {
                    player.sendMessage(Messages.prefixed(
                            "§aDu nimmst am Repair-Totem teil.§7 Bleib bis zum Ende im leuchtenden Ring!"));
                } else {
                    hud.flash(player, "§a✚ Wieder dabei – bleib im Ring!");
                }
            }
        }
    }

    private void leave(Active totem, PlayerHandle player, boolean joining, XmasConfig cfg) {
        if (!joining) {
            player.showTitle("§c✖ Ausgeschieden", "§7Du hast den Kreis verlassen", 2, 40, 10);
            eliminate(totem, player.uuid(), player, "§cDu hast den Kreis verlassen – das Totem wirkt für dich nicht mehr.");
            return;
        }
        totem.participants.remove(player.uuid());
        long left = cfg.totem.joinSeconds * (long) TICKS_PER_SECOND - totem.ageTicks;
        hud.flash(player, "§e⚠ Du bist aus dem Kreis! Noch §f" + HudService.formatSeconds(left * 50) + "§e, um zurückzukommen.");
        effects.play(TotemShow.left(), player.world(), player.position());
    }

    private void dropOffline(Active totem) {
        if (reconnectUntilAge < 0 || totem.ageTicks > reconnectUntilAge) {
            for (UUID uuid : Set.copyOf(totem.participants)) {
                if (platform.player(uuid).isEmpty()) {
                    eliminate(totem, uuid, null, null);
                }
            }
        }
    }

    static boolean isInside(Active totem, PlayerHandle player, XmasConfig cfg) {
        return edgeDistance(totem, player, cfg) >= 0;
    }

    /** Blöcke bis zur Grenze; negativ außerhalb, {@code -∞} in einer anderen Welt. */
    private static double edgeDistance(Active totem, PlayerHandle player, XmasConfig cfg) {
        if (!player.world().id().equals(totem.world)) {
            return Double.NEGATIVE_INFINITY;
        }
        Vec3 d = player.position().subtract(totem.pos().center());
        return cfg.totem.radius - Math.max(Math.hypot(d.x(), d.z()), Math.abs(d.y()));
    }

    private void eliminate(Active totem, UUID uuid, PlayerHandle player, String message) {
        if (!totem.participants.remove(uuid)) {
            return;
        }
        totem.eliminated.add(uuid);
        if (player != null && message != null) {
            player.sendMessage(Messages.prefixed(message));
            effects.play(TotemShow.left(), player.world(), player.position());
        }
    }

    private void announceRemaining(Active totem) {
        long left = (totem.totalTicks - totem.ageTicks) / TICKS_PER_SECOND;
        for (int at : ANNOUNCE_AT) {
            if (left == at) {
                broadcast("§dRepair-Totem§7 bei §f" + where(totem) + "§7: noch §f" + HudService.formatSeconds(at * 1000L)
                        + "§7, " + remaining(totem) + " Teilnehmer.");
            }
        }
    }

    private void complete(Active totem, XmasConfig cfg) {
        int restored = 0;
        for (UUID uuid : Set.copyOf(totem.participants)) {
            Optional<PlayerHandle> player = platform.player(uuid);
            if (player.isEmpty() || edgeDistance(totem, player.get(), cfg) < -EDGE_TOLERANCE) {
                continue;
            }
            int current = players.get(uuid).energy();
            if (current < cfg.totem.restoreTo) {
                energy.change(player.get(), cfg.totem.restoreTo - current, EnergyLedger.TOTEM, totem.placedBy);
                player.get().showTitle("§a✚ " + cfg.totem.restoreTo + " Energie", "§7Das Totem hat dich geheilt", 5, 50, 15);
                effects.play(TotemShow.reward(), player.get().world(), player.get()::position);
                restored++;
            } else {
                player.get().sendMessage(Messages.prefixed("Du hattest schon genug Energie – das Totem gab dir nichts."));
            }
        }
        platform.totemHost().remove(totem.worldRef(), totem.pos());
        effects.play(TotemShow.shatter(TotemShow.Mood.OPEN, cfg.totem.radius), totem.worldRef(), totem.pos().center());
        broadcast("§dDas Repair-Totem§7 bei §f" + where(totem) + "§7 ist zerfallen. §a" + restored
                + "§7 Spieler bekamen ihre Energie zurück.");
        clear();
    }

    private void fail(String breaker, String message) {
        Active totem = active;
        if (totem == null) {
            return;
        }
        platform.totemHost().remove(totem.worldRef(), totem.pos());
        effects.play(TotemShow.shatter(TotemShow.Mood.ATTACKED, config.get().totem.radius), totem.worldRef(), totem.pos().center());
        broadcast(message);
        logger.info("Repair-Totem bei " + where(totem) + " gescheitert" + (breaker != null ? " (zerstört von " + breaker + ")" : ""));
        clear();
    }

    private void clear() {
        active = null;
        attackers.clear();
        abortPending = false;
        greeted.clear();
        stopShow();
        if (ambience != null) {
            ambience.cancel();
            ambience = null;
        }
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            logger.error("totem.json konnte nicht gelöscht werden", e);
        }
    }

    // ------------------------------------------------------------------ Zerstören

    /**
     * Abbau-Fortschritt vom Adapter: {@code stage} 0–9 während des Abbauens, {@code -1} beim Abbruch.
     *
     * @return {@code true}, wenn {@code pos} das laufende Totem ist
     */
    public boolean onMiningProgress(PlayerHandle player, WorldRef world, BlockPos pos, int stage) {
        Active totem = active;
        if (totem == null || !totem.world.equals(world.id()) || !totem.pos().equals(pos)) {
            return false;
        }
        if (stage < 0) {
            Long since = attackers.remove(player.uuid());
            if (since != null && attackers.isEmpty()) {
                stopShow();
                if (tick - since >= MIN_SHOW_TICKS) {
                    abortPending = true;
                }
            }
            return true;
        }
        boolean fresh = attackers.putIfAbsent(player.uuid(), tick) == null;
        if (fresh && tick - lastAttackBroadcast >= ATTACK_BROADCAST_TICKS) {
            lastAttackBroadcast = tick;
            broadcast("§c⚠ Das Repair-Totem bei §f" + where(totem) + "§c wird angegriffen!");
        }
        effects.play(TotemShow.hit(), world, pos.center());
        return true;
    }

    /** Der Adapter meldet, dass das Totem abgebaut wurde. */
    public void onDestroyed(PlayerHandle breaker, WorldRef world, BlockPos pos) {
        Active totem = active;
        if (totem == null || !totem.world.equals(world.id()) || !totem.pos().equals(pos)) {
            return;
        }
        String name = breaker == null ? null : breaker.name();
        effects.play(TotemShow.jackpot(), world, pos.topCenter().add(0, -1, 0));
        audience(totem).forEach(p -> p.showTitle("§6★ §e§lGEKNACKT! §6★",
                "§7" + (name != null ? name : "Jemand") + " hat den Tresor geplündert", 0, 50, 20));
        fail(name, "§c✖ " + (name != null ? name : "Jemand") + "§7 hat das §dRepair-Totem§7 bei §f" + where(totem)
                + "§7 zerstört. Niemand bekommt Energie.");
    }

    /** Abbauzeit in Ticks für den Adapter (fest, unabhängig vom Werkzeug). */
    public int breakTicks() {
        XmasConfig.Totem cfg = config.get().totem;
        return (cfg.breakSeconds + cfg.suspenseSeconds) * TICKS_PER_SECOND;
    }

    private void tickAttack(Active totem, XmasConfig cfg) {
        if (abortPending) {
            abortPending = false;
            if (attackers.isEmpty()) {
                abort(totem);
            }
        }
        if (attackers.isEmpty()) {
            return;
        }
        attackers.keySet().removeIf(uuid -> platform.player(uuid).map(p -> !p.isAlive()).orElse(true));
        if (attackers.isEmpty()) {
            stopShow();
            abort(totem);
            return;
        }
        Countdown countdown = countdown(cfg);
        if (show == null) {
            show = effects.play(TotemShow.countdown(countdown, SHOW_MAX_TICKS, this::attackTicks), totem.worldRef(),
                    totem.pos().topCenter().add(0, -1, 0));
            lastNumber = -1;
        }
        int number = countdown.number(attackTicks());
        if (number != lastNumber) {
            lastNumber = number;
            String line = moderation(number, cfg.totem.breakSeconds);
            if (line != null) {
                audience(totem).forEach(p -> p.showTitle(TotemShow.label(number), line, 0, number <= 3 ? 40 : 25, 5));
            }
        }
    }

    /** Was der Showmaster zur Zahl sagt; {@code null} = nur die schwebende Zahl. */
    private static String moderation(int number, int from) {
        if (number == from) {
            return "§e✦ Die Tresor-Show beginnt! ✦";
        }
        return switch (number) {
            case 5 -> "§eHalbzeit! Hält jemand dagegen?";
            case 3 -> "§6Das Publikum hält den Atem an …";
            case 2 -> "§6Gleich … gleich …";
            case 1 -> "§c§lTROMMELWIRBEL!";
            default -> null;
        };
    }

    private static Countdown countdown(XmasConfig cfg) {
        return new Countdown(cfg.totem.breakSeconds, (cfg.totem.breakSeconds + cfg.totem.suspenseSeconds) * TICKS_PER_SECOND);
    }

    /** Ticks, seit denen der erste der aktuellen Angreifer abbaut. */
    private long attackTicks() {
        return tick - attackers.values().stream().mapToLong(Long::longValue).min().orElse(tick);
    }

    /** Alle, die nah genug für die Show sind. */
    private List<PlayerHandle> audience(Active totem) {
        XmasConfig cfg = config.get();
        return platform.onlinePlayers().stream().filter(p -> edgeDistance(totem, p, cfg) >= -5).toList();
    }

    private void abort(Active totem) {
        effects.play(TotemShow.aborted(), totem.worldRef(), totem.pos().topCenter().add(0, -1, 0));
        audience(totem).forEach(p -> p.showTitle("§7§lAbgebrochen!", "§7Der Tresor bleibt zu – der Countdown beginnt von vorn", 0, 30, 10));
    }

    private void stopShow() {
        if (show != null) {
            show.cancel();
            show = null;
        }
    }

    // ------------------------------------------------------------------ Spieler

    @Override
    public void onDeath(PlayerHandle victim, PlayerHandle killer) {
        attackers.remove(victim.uuid());
        if (active != null) {
            eliminate(active, victim.uuid(), victim, "§cDu bist gestorben – das Totem wirkt für dich nicht mehr.");
        }
    }

    @Override
    public void onQuit(UUID uuid) {
        attackers.remove(uuid);
        if (active != null) {
            eliminate(active, uuid, null, null);
        }
    }

    private String hudSuffix(UUID uuid) {
        Active totem = active;
        if (totem == null) {
            return "";
        }
        XmasConfig cfg = config.get();
        double edge = platform.player(uuid).map(p -> edgeDistance(totem, p, cfg)).orElse(Double.NEGATIVE_INFINITY);
        String warning = totem.participants.contains(uuid) && edge < EDGE_WARNING ? " §c⚠ Rand!" : "";
        if (!attackers.isEmpty() && edge >= 0) {
            return "§c⚠ Totem " + countdown(cfg).number(attackTicks()) + warning;
        }
        if (totem.participants.contains(uuid)) {
            return "§d✚ " + HudService.formatSeconds((totem.totalTicks - totem.ageTicks) * 50) + warning;
        }
        return "";
    }

    // ------------------------------------------------------------------ Persistenz

    /** Lädt ein laufendes Totem nach einem Neustart. */
    public void load() {
        if (!Files.isRegularFile(file)) {
            return;
        }
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            Active loaded = JsonFiles.readLenient(reader, Active.class);
            if (loaded == null || loaded.world == null) {
                return;
            }
            if (loaded.participants == null) loaded.participants = new LinkedHashSet<>();
            if (loaded.eliminated == null) loaded.eliminated = new LinkedHashSet<>();
            active = loaded;
            reconnectUntilAge = loaded.ageTicks + RECONNECT_GRACE_TICKS;
            startAmbience();
            logger.info("Repair-Totem bei " + where(loaded) + " läuft weiter (" + loaded.participants.size()
                    + " Teilnehmer)");
        } catch (IOException | RuntimeException e) {
            logger.error("totem.json konnte nicht gelesen werden – kein Totem aktiv", e);
        }
    }

    public void save() {
        if (active == null) {
            return;
        }
        try {
            JsonFiles.writeAtomic(file, JsonFiles.GSON.toJson(active));
        } catch (IOException e) {
            logger.error("totem.json konnte nicht gespeichert werden", e);
        }
    }

    /** Admin: Totem ohne Wirkung beenden. */
    public boolean cancel(String actor) {
        if (active == null) {
            return false;
        }
        fail(null, "§7Das Repair-Totem bei §f" + where(active) + "§7 wurde von " + actor + " beendet.");
        return true;
    }

    // ------------------------------------------------------------------ Hilfen

    private void broadcast(String message) {
        for (PlayerHandle player : platform.onlinePlayers()) {
            player.sendMessage(Messages.prefixed(message));
        }
        logger.info(message.replaceAll("§.", ""));
    }

    private static int remaining(Active totem) {
        return totem.participants.size();
    }

    static String where(Active totem) {
        String world = totem.world.startsWith("minecraft:") ? totem.world.substring("minecraft:".length()) : totem.world;
        return totem.x + " " + totem.y + " " + totem.z + " (" + world + ")";
    }

    private void startAmbience() {
        if (ambience != null) {
            ambience.cancel();
        }
        Active totem = active;
        int ticks = (int) Math.max(1, totem.totalTicks - totem.ageTicks);
        int radius = config.get().totem.radius;
        GroundMap ground = new GroundMap(platform.combatHost(), totem.worldRef(), totem.y, radius, radius);
        ambience = effects.play(TotemShow.ambience(radius, ticks, ground, () -> mood(totem), () -> viewers(totem)),
                totem.worldRef(), totem.pos().topCenter().add(0, -1, 0));
    }

    private TotemShow.Mood mood(Active totem) {
        if (!attackers.isEmpty()) {
            return TotemShow.Mood.ATTACKED;
        }
        return isJoining(totem) ? TotemShow.Mood.OPEN : TotemShow.Mood.LOCKED;
    }

    private List<Vec3> viewers(Active totem) {
        XmasConfig cfg = config.get();
        return platform.onlinePlayers().stream().filter(p -> edgeDistance(totem, p, cfg) > -10).map(PlayerHandle::position).toList();
    }
}
