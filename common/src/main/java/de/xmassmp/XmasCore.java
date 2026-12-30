package de.xmassmp;

import de.xmassmp.ability.AbilityControls;
import de.xmassmp.ability.AbilityRegistry;
import de.xmassmp.ability.AbilityService;
import de.xmassmp.ability.PassiveService;
import de.xmassmp.admin.AdminGui;
import de.xmassmp.admin.AdminService;
import de.xmassmp.admin.AuditLog;
import de.xmassmp.bottle.BottleRegistry;
import de.xmassmp.bottle.BottleService;
import de.xmassmp.config.ConfigManager;
import de.xmassmp.crystal.CrystalRegistry;
import de.xmassmp.crystal.CrystalService;
import de.xmassmp.energy.EnergyLedger;
import de.xmassmp.energy.EnergyService;
import de.xmassmp.energy.StageEffects;
import de.xmassmp.effect.EffectEngine;
import de.xmassmp.event.EventClock;
import de.xmassmp.event.EventService;
import de.xmassmp.event.action.EventActionRegistry;
import de.xmassmp.gameplay.TraderService;
import de.xmassmp.gameplay.UpgraderService;
import de.xmassmp.hud.HudService;
import de.xmassmp.item.CustomItem;
import de.xmassmp.item.ItemCatalog;
import de.xmassmp.item.ItemSpec;
import de.xmassmp.platform.LivingHandle;
import de.xmassmp.platform.Platform;
import de.xmassmp.platform.PlayerHandle;
import de.xmassmp.platform.XmasLogger;
import de.xmassmp.player.PlayerDataStore;
import de.xmassmp.player.PlayerListener;
import de.xmassmp.power.CrystalGuide;
import de.xmassmp.power.Passives;
import de.xmassmp.power.PowerRuntime;
import de.xmassmp.power.Powers;
import de.xmassmp.power.TierAura;
import de.xmassmp.recipe.RecipeService;
import de.xmassmp.totem.TotemService;
import de.xmassmp.util.Vec3;

import java.time.Clock;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Wurzel des plattformneutralen Kerns. Der Adapter erzeugt ihn beim Serverstart, ruft
 * {@link #tick()} jeden Server-Tick und {@link #shutdown()} beim Stoppen auf.
 */
public final class XmasCore {

    public static final String MOD_ID = "xmassmp";

    private static final int TICKS_PER_SECOND = 20;
    private static final int AUTOSAVE_TICKS = 5 * 60 * TICKS_PER_SECOND;

    private final Platform platform;
    private final XmasLogger logger;
    private final Clock clock;
    private final ConfigManager config;
    private final CrystalRegistry crystals;
    private final AbilityRegistry abilities;
    private final EventActionRegistry eventActions;
    private final PlayerDataStore players;
    private final EffectEngine effects;
    private final EventService events;
    private final AbilityService abilityService;
    private final AuditLog audit;
    private final AdminService admin;
    private final AdminGui adminGui;
    private final CrystalService crystalService;
    private final EnergyService energy;
    private final HudService hud;
    private final EnergyLedger ledger;
    private final BottleRegistry bottleRegistry;
    private final BottleService bottles;
    private final RecipeService recipes;
    private final UpgraderService upgrader;
    private final TraderService trader;
    private final TotemService totem;
    private final PassiveService passives;
    private final AbilityControls controls;
    private final PowerRuntime powers;
    private final Passives passivePowers;
    private final TierAura tierAura;
    private final List<PlayerListener> playerListeners = new CopyOnWriteArrayList<>();
    private final Set<String> failing = new HashSet<>();
    private long ticks;

    public XmasCore(Platform platform) {
        this(platform, Clock.systemUTC());
    }

    public XmasCore(Platform platform, Clock clock) {
        this.platform = platform;
        this.logger = platform.logger();
        this.clock = clock;
        this.config = new ConfigManager(platform.configDirectory());
        this.crystals = CrystalRegistry.withDefaults();
        this.abilities = new AbilityRegistry();
        this.eventActions = EventActionRegistry.withDefaults();
        this.players = new PlayerDataStore(platform.dataDirectory(), () -> config.get().energy.start,
                () -> config.get().energy.min, () -> config.get().energy.max, logger);
        config.onReload(cfg -> players.clampLoaded());
        this.effects = new EffectEngine(platform.effectSink(), () -> config.get().effects.quality,
                () -> config.get().effects.maxParticlesPerTick, () -> config.get().effects.maxDisplays,
                new Random(), logger);
        this.events = new EventService(platform.configDirectory(), platform.dataDirectory(),
                platform.eventHost(), eventActions, new EventClock(clock), logger);
        this.ledger = new EnergyLedger(platform.dataDirectory(), clock, logger);
        this.energy = new EnergyService(players, config::get, () -> events.modifier(EnergyService.ENERGY_MODIFIER),
                clock::millis, effects, this::syncCrystalItem, ledger);
        energy.addStageListener(new StageEffects(crystals, players, effects));
        this.abilityService = new AbilityService(config::get, effects, clock::millis,
                () -> events.modifier(AbilityService.COOLDOWN_MODIFIER), energy::strength, energy::requiredEnergy);
        this.audit = new AuditLog(platform.dataDirectory(), () -> config.get().audit.enabled, clock, logger);
        this.crystalService = new CrystalService(platform, crystals, players, config::get,
                energy::stage, effects, new Random());
        this.admin = new AdminService(crystals, players, config, events, audit, this::reloadResult, this::playerChanged);
        this.adminGui = new AdminGui(admin, config, crystals, events, players, platform::onlinePlayers,
                platform.guiHost());
        this.hud = new HudService(platform, crystals, abilities, players, config::get, energy::stage, effects,
                clock::millis, energy::requiredEnergy);
        this.bottleRegistry = new BottleRegistry(platform.dataDirectory(), clock, logger);
        this.bottles = new BottleService(platform, players, crystals, config::get, energy, bottleRegistry, effects, hud,
                clock::millis, logger);
        energy.setOverflowHandler(bottles::dropOverflow);
        this.recipes = new RecipeService(config::get, bottles);
        this.upgrader = new UpgraderService(crystals, players, config::get, effects, hud, this::playerChanged);
        this.trader = new TraderService(crystals, players, config::get, platform.guiHost(), effects, hud,
                clock::millis, this::playerChanged);
        this.totem = new TotemService(platform, players, config::get, energy, effects, hud, logger);
        this.passives = new PassiveService(platform, crystals, abilities, players, config::get, effects,
                energy::strength);
        this.controls = new AbilityControls(crystals, abilities, abilityService, players, config::get, hud,
                clock::millis);
        this.powers = new PowerRuntime(platform, effects, hud, config::get, players, clock::millis);
        this.passivePowers = new Passives(powers, passives, new Random());
        this.tierAura = new TierAura(powers, crystals, players);
        Powers.registerAll(abilities, powers, passivePowers);
        abilityService.setRejectionHandler(hud::flash);
        controls.setRecastHandler(powers::tryRecast);
        hud.setRecastIndicator(powers::canRecast);
        hud.setChargeCounter(abilityService::chargesLeft);
        hud.addSuffix(powers::formStatus);
        powers.setRefillHandler((data, crystal) -> abilities.active(crystal, 1).ifPresent(primary -> {
            abilityService.refill(data.uuid(), primary.id());
            data.setCooldownUntil(primary.id(), clock.millis());
        }));
        admin.setItemFactory(this::adminItem);
        admin.setEnergyLedger(ledger);
        adminGui.setTotemControls(totem::status, actor -> {
            boolean cancelled = totem.cancel(actor);
            if (cancelled) {
                audit.record(actor, "totem_cancel", null, null);
            }
            return cancelled;
        });
        addPlayerListener(crystalService);
        addPlayerListener(energy);
        addPlayerListener(hud);
        addPlayerListener(controls);
        addPlayerListener(bottles);
        addPlayerListener(upgrader);
        addPlayerListener(trader);
        addPlayerListener(totem);
        addPlayerListener(powers);
        addPlayerListener(passives);
    }

    private ItemSpec adminItem(CustomItem item, String actor) {
        return item == CustomItem.ENERGY_BOTTLE ? bottles.create("admin", actor) : ItemCatalog.custom(item);
    }

    /** Nach Änderungen an Kristall, Tier oder Energie: Item abgleichen, Tab-Liste neu senden. */
    private void playerChanged(UUID uuid) {
        crystalService.sync(uuid);
        platform.player(uuid).ifPresent(PlayerHandle::refreshTabListName);
    }

    /** Lädt Konfiguration und Events. Erst nach der Registrierung eigener Erweiterungen aufrufen. */
    public void start() {
        reload().forEach(logger::info);
        bottleRegistry.load();
        totem.load();
        logger.info("Xmas-SMP gestartet (" + crystals.ids().size() + " Kristalle)");
    }

    /** Lädt {@code config.jsonc} und {@code events.jsonc} neu und liefert die Meldungen. */
    public List<String> reload() {
        return reloadResult().messages();
    }

    /** Wie {@link #reload()}; {@code success} nur, wenn beide Dateien übernommen wurden. */
    public ConfigManager.LoadResult reloadResult() {
        ConfigManager.LoadResult configResult = config.load();
        List<String> messages = new ArrayList<>(configResult.messages());
        var cfg = config.get();
        ConfigManager.LoadResult eventResult = events.reloadResult(ZoneId.of(cfg.events.timezone),
                cfg.events.catchUpMissed);
        messages.addAll(eventResult.messages());
        return new ConfigManager.LoadResult(configResult.success() && eventResult.success(), messages);
    }

    /** Einmal pro Server-Tick aufrufen. */
    public void tick() {
        ticks++;
        // Autosave auch bei abgeschaltetem Plugin, damit z. B. Änderungen per Befehl nicht verloren gehen.
        if (ticks % AUTOSAVE_TICKS == 0) {
            guarded("Autosave", players::saveDirty);
        }
        if (!config.get().general.enabled) {
            events.pause();
            return;
        }
        guarded("Effekte", effects::tick);
        guarded("Kräfte", () -> {
            powers.tick(ticks);
            tierAura.tick(ticks);
        });
        guarded("Kristall-Items", () -> crystalService.tick(ticks));
        guarded("HUD", () -> hud.tick(ticks));
        guarded("Energy Bottles", () -> bottles.tick(ticks));
        guarded("Totem", () -> totem.tick(ticks));
        guarded("Passive", () -> passives.tick(ticks));
        if (ticks % TICKS_PER_SECOND == 0) {
            guarded("Events", events::tick);
        }
    }

    /**
     * Fängt Fehler ab, damit ein einzelner Teil nicht den Server-Tick und damit den Server
     * abbrechen lässt. Geloggt wird nur der erste Fehler, bis der Teil wieder durchläuft.
     */
    private void guarded(String part, Runnable task) {
        try {
            task.run();
            failing.remove(part);
        } catch (RuntimeException e) {
            if (failing.add(part)) {
                logger.error(part + " im Server-Tick fehlgeschlagen (weitere Fehler bis zur Erholung "
                        + "werden nicht geloggt)", e);
            }
        }
    }

    /** Eigene Reaktionen auf Spieler-Ereignisse; Reihenfolge = Registrierungsreihenfolge. */
    public void addPlayerListener(PlayerListener listener) {
        playerListeners.add(listener);
    }

    // ------------------------------------------------------------------ Spieler-Ereignisse (vom Adapter)

    public void onPlayerJoin(PlayerHandle player) {
        players.get(player.uuid()).pruneCooldowns(clock.millis());
        dispatch("Join", l -> l.onJoin(player));
        // Die Tab-Liste wurde schon vor dem Laden der Spielerdaten gesendet.
        player.refreshTabListName();
    }

    public void onPlayerQuit(UUID uuid) {
        // Auch bei abgeschaltetem Plugin, damit keine Daten verloren gehen.
        forEachListener("Quit", l -> l.onQuit(uuid));
        players.unload(uuid);
    }

    /** @param killer verursachender Spieler oder {@code null} */
    public void onPlayerDeath(PlayerHandle victim, PlayerHandle killer) {
        PlayerHandle realKiller = killer != null && killer.uuid().equals(victim.uuid()) ? null : killer;
        dispatch("Tod", l -> l.onDeath(victim, realKiller));
    }

    public void onPlayerRespawn(PlayerHandle player) {
        dispatch("Respawn", l -> l.onRespawn(player));
    }

    /**
     * @param attacker verursachender Spieler oder {@code null}
     * @param points   tatsächlich erlittene Schadenspunkte (2 = ein Herz)
     */
    public void onPlayerDamaged(PlayerHandle victim, PlayerHandle attacker, double points) {
        PlayerHandle realAttacker = attacker != null && attacker.uuid().equals(victim.uuid()) ? null : attacker;
        dispatch("Schaden", l -> l.onDamaged(victim, realAttacker, points));
    }

    /** Nahkampftreffer mit der Waffe (nicht durch Kristall-Kräfte). */
    public void onMeleeHit(PlayerHandle attacker, LivingHandle target) {
        react("Nahkampftreffer", () -> {
            passivePowers.onMeleeHit(attacker, target);
            powers.onMeleeHit(attacker, target);
            return true;
        });
    }

    /**
     * Vor jedem Schaden an einem Spieler.
     *
     * @param attacker verursachendes Lebewesen oder {@code null}
     * @param fall     Fallschaden
     * @return {@code false}, um den Schaden zu verhindern
     */
    public boolean allowDamage(PlayerHandle victim, LivingHandle attacker, boolean fall) {
        return !react("Schadensprüfung", () -> fall && passivePowers.ignoresFall(victim)
                || !powers.allowDamage(victim, attacker, fall));
    }

    /**
     * Ein Spieler hat einen Block abgebaut.
     *
     * @param matureCrop ausgewachsene Feldfrucht
     * @return {@code true}, wenn der Block seine Beute ein zweites Mal fallen lassen soll
     */
    public boolean onBlockBroken(PlayerHandle player, String blockId, Vec3 position, boolean matureCrop) {
        return react("Block-Abbau", () -> passivePowers.onBlockBroken(player, blockId, position, matureCrop));
    }

    /** Leertaste in der Luft, siehe {@code CombatHost.setAirJump}. */
    public boolean onAirJump(PlayerHandle player) {
        return react("Doppelsprung", () -> powers.onAirJump(player) || passivePowers.onAirJump(player));
    }

    /** Kann dieser Spieler in der Luft springen (Passive oder Verwandlung)? */
    public boolean canAirJump(UUID uuid) {
        return config.get().general.enabled && (powers.canAirJump(uuid) || passives.isActive(uuid, "wind.double_jump"));
    }

    /** Zeilen für {@code /kristall}. */
    public List<String> crystalGuide(UUID uuid) {
        return CrystalGuide.lines(crystals, abilities, players.get(uuid), config.get());
    }

    /** Bei abgeschaltetem Plugin oder einem Fehler gilt {@code false} = Vanilla-Verhalten. */
    private boolean react(String event, BooleanSupplier reaction) {
        if (!config.get().general.enabled) {
            return false;
        }
        try {
            return reaction.getAsBoolean();
        } catch (RuntimeException e) {
            logger.error("Fehler beim Verarbeiten von " + event, e);
            return false;
        }
    }

    /** @return {@code true}, wenn der Adapter das Vanilla-Verhalten unterdrücken soll */
    public boolean onUseVanillaItem(PlayerHandle player, String itemId) {
        return firstHandled("Vanilla-Item", l -> l.onUseVanillaItem(player, itemId));
    }

    /** Taste aus dem optionalen Client-Mod (Slot 1–3). */
    public void onAbilityKey(PlayerHandle player, int slot) {
        if (config.get().general.enabled) {
            try {
                controls.onKey(player, slot);
            } catch (RuntimeException e) {
                logger.error("Fehler beim Verarbeiten einer Fähigkeits-Taste", e);
            }
        }
    }

    /** Für die Tab-Liste: Spieler mit Tier-2-Kristall (gelber Name, {@code controls.tier2TabColor}). */
    public boolean isTier2(UUID uuid) {
        return config.get().controls.tier2TabColor && players.isLoaded(uuid)
                && crystals.get(players.get(uuid).crystalId()).isPresent() && players.get(uuid).tier() >= 2;
    }

    /** @return {@code true}, wenn der Adapter den Zweithand-Tausch abbrechen soll */
    public boolean onSwapHands(PlayerHandle player) {
        return firstHandled("Zweithand-Tausch", l -> l.onSwapHands(player));
    }

    /** @return {@code true}, wenn der Adapter das Vanilla-Verhalten unterdrücken soll */
    public boolean onUseItem(PlayerHandle player, Map<String, String> itemData) {
        return firstHandled("Item-Nutzung", l -> l.onUseItem(player, itemData));
    }

    /** Für Dienste, die vor dem {@link CrystalService} entstehen. */
    private void syncCrystalItem(UUID uuid) {
        crystalService.sync(uuid);
    }

    private void dispatch(String event, Consumer<PlayerListener> call) {
        if (config.get().general.enabled) {
            forEachListener(event, call);
        }
    }

    private void forEachListener(String event, Consumer<PlayerListener> call) {
        for (PlayerListener listener : playerListeners) {
            try {
                call.accept(listener);
            } catch (RuntimeException e) {
                logger.error("Fehler beim Verarbeiten von " + event + " in " + listener.getClass().getName(), e);
            }
        }
    }

    private boolean firstHandled(String event, Predicate<PlayerListener> call) {
        if (!config.get().general.enabled) {
            return false;
        }
        for (PlayerListener listener : playerListeners) {
            try {
                if (call.test(listener)) {
                    return true;
                }
            } catch (RuntimeException e) {
                logger.error("Fehler beim Verarbeiten von " + event + " in " + listener.getClass().getName(), e);
            }
        }
        return false;
    }

    public void shutdown() {
        totem.save();
        powers.shutdown();
        effects.cancelAll();
        events.shutdown();
        players.saveAndUnloadAll();
        logger.info("Xmas-SMP gestoppt");
    }

    public Platform platform() {
        return platform;
    }

    public ConfigManager config() {
        return config;
    }

    public CrystalRegistry crystals() {
        return crystals;
    }

    public AbilityRegistry abilities() {
        return abilities;
    }

    public EventActionRegistry eventActions() {
        return eventActions;
    }

    public PlayerDataStore players() {
        return players;
    }

    public EffectEngine effects() {
        return effects;
    }

    public EventService events() {
        return events;
    }

    public AbilityService abilityService() {
        return abilityService;
    }

    public PowerRuntime powers() {
        return powers;
    }

    public AuditLog audit() {
        return audit;
    }

    public AdminService admin() {
        return admin;
    }

    public AdminGui adminGui() {
        return adminGui;
    }

    public CrystalService crystalService() {
        return crystalService;
    }

    public EnergyService energy() {
        return energy;
    }

    public HudService hud() {
        return hud;
    }

    public EnergyLedger ledger() {
        return ledger;
    }

    public BottleService bottles() {
        return bottles;
    }

    public RecipeService recipes() {
        return recipes;
    }

    public TotemService totem() {
        return totem;
    }
}
