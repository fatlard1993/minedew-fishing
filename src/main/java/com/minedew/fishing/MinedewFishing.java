package com.minedew.fishing;

import com.minedew.fishing.encounter.FishingEncounterManager;
import justfatlard.pandorical.api.PandoricalApi;
import justfatlard.pandorical.api.VanillaItemOverride;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Entirely server-side: the minigame's input is the vanilla rod right-click (observed server-side
 * in FishingRodItemMixin: one click sets the hook, then one click is one upward impulse on the
 * bobber), its output is Pandorical HUD pushes, so there is no client entrypoint, no custom packet,
 * and no client jar to install.
 */
public class MinedewFishing implements ModInitializer {
    public static final String MOD_ID = "minedew-fishing";
    public static final Logger LOGGER = LoggerFactory.getLogger("minedew-fishing");

    /** Fired when a fight is won; see {@link com.minedew.fishing.advancement.FishLandedCriterion}. */
    public static final com.minedew.fishing.advancement.FishLandedCriterion FISH_LANDED =
        net.minecraft.core.Registry.register(
            net.minecraft.core.registries.BuiltInRegistries.TRIGGER_TYPES,
            net.minecraft.resources.Identifier.fromNamespaceAndPath(MOD_ID, "fish_landed"),
            new com.minedew.fishing.advancement.FishLandedCriterion());

    /**
     * Raw and cooked cod and salmon, and raw tropical fish, reskinned as fillets for Pandorical clients.
     *
     * <p>The point is legibility of the size reward: a trophy fish paying out five whole cod reads
     * as five fish, while five fillets read as one big fish cut up, which is what actually happened.
     * Vanilla clients see the ordinary fish item and the ordinary name; nothing about the mod
     * depends on the reskin landing.
     *
     * <p>Named by the cut and not the animal, the way Lets Cook names what it smokes: Smoked
     * Whitefish, Smoked Oily Fish, Smoked Poultry. The raw and cooked fillets a player holds beside
     * those read the same way. The fish in the water keeps its own name - you catch a cod, and it
     * cuts into whitefish.
     */
    private static final String[][] FILLET_OVERRIDES = {
        {"minecraft:cod", "Whitefish Fillet", "textures/item/cod_fillet.png"},
        {"minecraft:cooked_cod", "Cooked Whitefish Fillet", "textures/item/cooked_cod_fillet.png"},
        {"minecraft:salmon", "Oily Fish Fillet", "textures/item/salmon_fillet.png"},
        {"minecraft:cooked_salmon", "Cooked Oily Fish Fillet", "textures/item/cooked_salmon_fillet.png"},
        {"minecraft:tropical_fish", "Reef Fish Fillet", "textures/item/tropical_fish_fillet.png"},
    };

    @Override
    public void onInitialize() {
        justfatlard.pandorical.api.PandoricalApi.commandHelp().describe("/fishing", "Says how hard fishing is here, and for you");
        FishingDifficulty.init();
        FishingConfig.load();
        FishingConfig.menu();
        net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback.EVENT.register(
            (dispatcher, registry, environment) -> FishingCommands.register(dispatcher));
        ServerTickEvents.END_SERVER_TICK.register(FishingEncounterManager::tick);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> FishingEncounterManager.landAll());
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> FishingEncounterManager.clear());
        ServerPlayConnectionEvents.DISCONNECT.register(
            (handler, server) -> FishingEncounterManager.forget(handler.getPlayer().getUUID()));
        com.minedew.fishing.fish.WildFish.register();

        for (String[] override : FILLET_OVERRIDES) {
            PandoricalApi.content().overrideVanillaItem(override[0], new VanillaItemOverride()
                .name(override[1])
                .textureFrom(MOD_ID, override[2]));
        }
        // Also carries the minigame's own GUI art to clients
        PandoricalApi.content().registerModAssets(MOD_ID);

        // Isolated in its own class and only reached from here: it refers to
        // Village Quests types directly, so it must not load without that mod.
        if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("village-quests-justfatlard")) {
            com.minedew.fishing.integration.VillageQuestsLessons.register();
        }

        // Checks for village-builder itself, and reaches it only by reflection.
        com.minedew.fishing.integration.FishingPier.register();

        LOGGER.info("[minedew-fishing] Initialized - server-authoritative fishing minigame ready");
    }
}
