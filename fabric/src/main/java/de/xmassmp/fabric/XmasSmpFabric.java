package de.xmassmp.fabric;

import de.xmassmp.XmasCore;
import de.xmassmp.admin.AdminService;
import de.xmassmp.bottle.BottleService;
import de.xmassmp.item.CustomItem;
import de.xmassmp.item.ItemCatalog;
import de.xmassmp.item.ItemSpec;
import de.xmassmp.platform.LivingHandle;
import de.xmassmp.util.BlockPos;
import eu.pb4.polymer.core.api.block.PolymerBlockUtils;
import eu.pb4.polymer.resourcepack.api.PolymerResourcePackUtils;
import me.lucko.fabric.api.permissions.v0.Permissions;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CocoaBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Fabric-Einstiegspunkt. Server-seitig: Vanilla-Clients bekommen das Ressourcenpaket über Polymer. */
public final class XmasSmpFabric implements ModInitializer {

    private static final Logger LOGGER = LoggerFactory.getLogger("Xmas-SMP");

    private static volatile XmasCore core;
    private static volatile FabricPlatform platform;
    /** Letzter Tick mit einer Client-Mod-Taste je Spieler (gegen Paket-Spam). */
    private static final Map<UUID, Integer> lastKey = new ConcurrentHashMap<>();

    /** Laufender Kern oder {@code null}, solange kein Server läuft. */
    public static XmasCore core() {
        return core;
    }

    /** Handle eines Spielers für den Kern; nur aufrufen, solange ein Server läuft. */
    static FabricPlayerHandle handle(ServerPlayer player) {
        return platform.handle(player);
    }

    @Override
    public void onInitialize() {
        XmasRegistry.register();
        XmasCreativeTab.register();
        // Modelle, Texturen und Sprachdateien aus assets/ ins Server-Ressourcenpaket.
        PolymerResourcePackUtils.addModAssets(XmasCore.MOD_ID);
        PolymerResourcePackUtils.markAsRequired();

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                XmasCommands.register(dispatcher, XmasSmpFabric::core));

        ServerLifecycleEvents.SERVER_STARTING.register(server -> {
            FabricPlatform adapter = new FabricPlatform(server, LOGGER);
            XmasCore instance = new XmasCore(adapter);
            instance.start();
            platform = adapter;
            core = instance;
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            XmasCore instance = core;
            core = null;
            platform = null;
            if (instance != null) {
                instance.shutdown();
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            XmasCore instance = core;
            if (instance != null) {
                instance.tick();
            }
        });
        registerPlayerEvents();
        registerGameplayEvents();
    }

    private static void registerPlayerEvents() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            XmasCore instance = core;
            if (instance != null) {
                instance.onPlayerJoin(platform.handle(handler.getPlayer()));
            }
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            XmasCore instance = core;
            lastKey.remove(handler.getPlayer().getUUID());
            if (instance != null) {
                instance.onPlayerQuit(handler.getPlayer().getUUID());
                platform.forget(handler.getPlayer().getUUID());
            }
        });
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            XmasCore instance = core;
            if (instance != null && entity instanceof ServerPlayer victim) {
                ServerPlayer killer = killer(victim, source);
                instance.onPlayerDeath(platform.handle(victim), killer == null ? null : platform.handle(killer));
            }
        });
        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> {
            XmasCore instance = core;
            if (instance != null) {
                instance.onPlayerRespawn(platform.handle(newPlayer));
            }
        });
        UseItemCallback.EVENT.register((player, level, hand) -> {
            XmasCore instance = core;
            if (instance == null || !(player instanceof ServerPlayer serverPlayer)) {
                return InteractionResult.PASS;
            }
            ItemStack stack = player.getItemInHand(hand);
            Map<String, String> data = FabricItems.data(stack);
            if (data.isEmpty()) {
                // Energy Bottle abfüllen: gehaltenes Schleichen + Rechtsklick mit einer leeren Glasflasche.
                if (hand == InteractionHand.MAIN_HAND && stack.is(Items.GLASS_BOTTLE)
                        && instance.onUseVanillaItem(platform.handle(serverPlayer), BottleService.GLASS_BOTTLE)) {
                    return InteractionResult.FAIL;
                }
                return InteractionResult.PASS;
            }
            // Xmas-Items wirken nur aus der Haupthand; der Kern verbraucht sie dort.
            if (hand != InteractionHand.MAIN_HAND) {
                return InteractionResult.PASS;
            }
            data = registerCreativeBottle(instance, serverPlayer, hand, data);
            return instance.onUseItem(platform.handle(serverPlayer), data)
                    ? InteractionResult.SUCCESS : InteractionResult.PASS;
        });
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, baseDamage, damageTaken, blocked) -> {
            XmasCore instance = core;
            if (instance != null && entity instanceof ServerPlayer victim && damageTaken > 0) {
                ServerPlayer attacker = source.getEntity() instanceof ServerPlayer p ? p : null;
                instance.onPlayerDamaged(platform.handle(victim), attacker == null ? null : platform.handle(attacker), damageTaken);
            }
            // Nur echte Schläge zählen als Nahkampf, nicht der Schaden der Kräfte selbst.
            if (instance != null && source.getDirectEntity() instanceof ServerPlayer attacker && attacker != entity
                    && !source.is(FabricLiving.CRYSTAL_DAMAGE)) {
                instance.onMeleeHit(platform.handle(attacker), new FabricLiving(entity));
            }
        });
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
            XmasCore instance = core;
            if (instance == null || !(entity instanceof ServerPlayer victim)) {
                return true;
            }
            LivingHandle attacker = source.getEntity() instanceof LivingEntity living ? new FabricLiving(living) : null;
            return instance.allowDamage(platform.handle(victim), attacker, source.is(DamageTypeTags.IS_FALL));
        });
    }

    /**
     * Energy Bottle aus dem Kreativ-Tab: Sie hat keine ID im Flaschen-Register und wäre wirkungslos.
     * Ein Admin im Kreativmodus bekommt beim Rechtsklick stattdessen eine registrierte Flasche – wie
     * mit {@code /xmas give} (Herkunft {@code creative}, Eintrag im Audit-Log). Alle anderen behalten
     * die ungültige Flasche; der Kern entfernt sie dann wie jede Fälschung.
     */
    private static Map<String, String> registerCreativeBottle(XmasCore instance, ServerPlayer player,
                                                              InteractionHand hand, Map<String, String> data) {
        if (!CustomItem.ENERGY_BOTTLE.id().equals(data.get(ItemSpec.DATA_TYPE))
                || data.containsKey(ItemCatalog.DATA_BOTTLE)
                || !player.isCreative()
                || !Permissions.check(player, AdminService.PERMISSION, AdminService.FALLBACK_OP_LEVEL)) {
            return data;
        }
        String name = player.getName().getString();
        ItemSpec spec = instance.bottles().create("creative", name);
        ItemStack registered = FabricItems.create(spec);
        player.setItemInHand(hand, registered);
        instance.audit().record(name, "creative_bottle", name, "bottle=" + spec.data().get(ItemCatalog.DATA_BOTTLE));
        return FabricItems.data(registered);
    }

    /**
     * Nimmt bewusst {@link CustomPacketPayload} statt {@link AbilityKeyPayload}: Im Einzelspieler
     * werden Pakete nicht serialisiert, der Server bekommt dann das Objekt aus dem Client-Mod – eine
     * andere Klasse mit derselben ID. Ein typisierter Handler würde mit ClassCastException die
     * Verbindung trennen.
     */
    private static void onAbilityKey(CustomPacketPayload payload, ServerPlayNetworking.Context context) {
        XmasCore instance = core;
        ServerPlayer player = context.player();
        int slot = slotOf(payload);
        if (instance == null || slot < 0) {
            return;
        }
        int now = context.server().getTickCount();
        Integer last = lastKey.put(player.getUUID(), now);
        if (last != null && now - last < 2) {
            return;
        }
        instance.onAbilityKey(platform.handle(player), slot);
    }

    private static int slotOf(CustomPacketPayload payload) {
        if (payload instanceof AbilityKeyPayload key) {
            return key.slot();
        }
        try {
            // Record des Client-Mods: gleiche Struktur, öffentliche Methode slot().
            return (int) payload.getClass().getMethod("slot").invoke(payload);
        } catch (ReflectiveOperationException | ClassCastException e) {
            LOGGER.warn("Unbekanntes Fähigkeits-Paket {}", payload.getClass().getName());
            return -1;
        }
    }

    private static void registerGameplayEvents() {
        // Optionaler Client-Mod: Tasten für Primär/Sekundär/Ultimate. Vanilla-Clients senden das nie.
        PayloadTypeRegistry.playC2S().register(AbilityKeyPayload.TYPE, AbilityKeyPayload.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(AbilityKeyPayload.TYPE, XmasSmpFabric::onAbilityKey);

        // Totem: Abbau-Fortschritt und Bruch.
        PolymerBlockUtils.BREAKING_PROGRESS_UPDATE.register((player, pos, state, stage) -> {
            XmasCore instance = core;
            if (instance != null && state.is(XmasRegistry.totem)) {
                instance.totem().onMiningProgress(platform.handle(player), FabricPlatform.worldRef(player.level()),
                        new BlockPos(pos.getX(), pos.getY(), pos.getZ()), stage);
            }
        });
        PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, blockEntity) -> {
            XmasCore instance = core;
            if (instance != null && player instanceof ServerPlayer miner && !miner.isCreative()
                    && instance.onBlockBroken(platform.handle(miner), McIds.id(state.getBlock()),
                            FabricPlatform.vec(pos.getBottomCenter()), isMatureCrop(state))) {
                Block.dropResources(state, level, pos, blockEntity, miner, miner.getMainHandItem());
            }
            if (instance != null && state.is(XmasRegistry.totem) && player instanceof ServerPlayer serverPlayer) {
                instance.totem().onDestroyed(platform.handle(serverPlayer), FabricPlatform.worldRef(level),
                        new BlockPos(pos.getX(), pos.getY(), pos.getZ()));
            }
        });
    }

    private static boolean isMatureCrop(BlockState state) {
        if (state.getBlock() instanceof CropBlock crop) {
            return crop.isMaxAge(state);
        }
        return state.is(Blocks.NETHER_WART) && state.getValue(NetherWartBlock.AGE) == NetherWartBlock.MAX_AGE
                || state.is(Blocks.COCOA) && state.getValue(CocoaBlock.AGE) == CocoaBlock.MAX_AGE;
    }

    /**
     * Aufruf aus {@code ServerGamePacketListenerImplMixin}, wenn ein Client losfliegen will. In
     * Survival geht das nur mit der Erlaubnis aus {@link FabricCombatHost#setAirJump} – statt zu
     * fliegen gibt es dann den Doppelsprung.
     *
     * @return {@code true}, wenn das Paket abgefangen wurde
     */
    public static boolean onToggleFlight(ServerPlayer player) {
        XmasCore instance = core;
        FabricPlatform adapter = platform;
        if (instance == null || adapter == null || !adapter.server().isSameThread() || player.isCreative()
                || player.isSpectator() || !player.getAbilities().mayfly
                || !instance.canAirJump(player.getUUID())) {
            return false;
        }
        instance.onAirJump(adapter.handle(player));
        player.getAbilities().flying = false;
        player.onUpdateAbilities();
        return true;
    }

    /**
     * Aufruf aus {@code ServerPlayerMixin}: Tier-2-Spieler stehen gelb in der Tab-Liste.
     *
     * @return {@code null}, wenn der Name unverändert bleibt
     */
    public static Component tabListName(ServerPlayer player) {
        XmasCore instance = core;
        if (instance == null || !instance.isTier2(player.getUUID())) {
            return null;
        }
        return Component.literal(player.getGameProfile().name()).withStyle(ChatFormatting.YELLOW);
    }

    /** Direkter Täter, sonst wer zuletzt Schaden verursacht hat (z. B. bei Fallschaden nach einem Schlag). */
    private static ServerPlayer killer(ServerPlayer victim, DamageSource source) {
        if (source.getEntity() instanceof ServerPlayer direct) {
            return direct;
        }
        return victim.getKillCredit() instanceof ServerPlayer credited ? credited : null;
    }

    /**
     * Aufruf aus {@code ServerGamePacketListenerImplMixin}, wenn ein Spieler die Zweithand-Taste
     * drückt. Liefert {@code true}, wenn der Tausch abgefangen wurde.
     *
     * <p>Minecraft verarbeitet das Paket zuerst auf dem Netzwerk-Thread und plant es dann für den
     * Server-Thread neu ein; reagiert wird nur auf dem Server-Thread.
     */
    public static boolean onSwapHands(ServerPlayer player) {
        XmasCore instance = core;
        FabricPlatform adapter = platform;
        if (instance == null || adapter == null || !adapter.server().isSameThread()) {
            return false;
        }
        if (!instance.onSwapHands(adapter.handle(player))) {
            return false;
        }
        // Der Client zeigt den Tausch evtl. schon an – Inventar neu senden.
        player.containerMenu.sendAllDataToRemote();
        return true;
    }
}
