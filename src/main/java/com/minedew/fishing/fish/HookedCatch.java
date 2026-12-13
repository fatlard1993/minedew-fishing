package com.minedew.fishing.fish;

import com.minedew.fishing.access.MinedewFishingHookAccess;
import com.minedew.fishing.api.MinedewFishingApi;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;

import java.util.List;

/**
 * One bite, resolved up front: what vanilla's loot table actually produced, which fish the water
 * makes of it, and how big it is.
 *
 * <p>The loot is rolled at the moment of the bite rather than at the end of the fight, which is what
 * lets the fight and the payout agree. Reading the identity off a real roll of
 * {@code minecraft:gameplay/fishing} (85 fish / 10 junk / 5 open-water treasure, and within fish
 * 60 cod / 25 salmon / 13 pufferfish / 2 tropical, all verified against the snapshot's own tables)
 * means the mod inherits Luck of the Sea's quality shifts, the open-water condition, biome-specific
 * junk and any datapack edits for free, instead of maintaining a copy of the odds that can silently
 * drift from vanilla's.
 *
 * @param species what it fights like
 * @param size    how hard it fights; junk has no size variants
 * @param loot    exactly what the player gets if they land it
 */
public record HookedCatch(Quarry species, FishSize size, List<ItemStack> loot) {
    /** Junk is quick and annoying rather than hard, so it always fights at the easiest tier. */
    public static final int JUNK_DIFFICULTY = 1;

    public int difficulty() {
        return this.species.isJunk() ? JUNK_DIFFICULTY : this.size.difficulty();
    }

    /** What the player is told they landed, once they have landed it. */
    public String label() {
        if (this.species.isJunk()) {
            return this.loot.isEmpty()
                ? this.species.getDisplayName()
                : this.loot.getFirst().getHoverName().getString();
        }
        return this.size.getDisplayName() + " " + this.species.getDisplayName();
    }

    /**
     * Ask anything registered through {@link MinedewFishingApi} first, and failing that roll
     * vanilla's fishing table for this hook and ask the water which fish of that kind it was (see
     * {@link Fish}).
     */
    public static HookedCatch roll(ServerLevel level, ServerPlayer player, FishingHook hook, ItemStack rod) {
        if (((MinedewFishingHookAccess) hook).minedew$overTheVoid()) return rollVoid(level, player, hook);
        RandomSource random = level.getRandom();
        Waters waters = Waters.at(level, hook.blockPosition());
        Quarry species = MinedewFishingApi.bite(level, player, hook);
        List<ItemStack> loot;
        if (species != null) {
            // Its own piece, the way a fish's own piece is the one vanilla's roll handed over
            loot = species.getBonusItem() == null ? List.of() : List.of(new ItemStack(species.getBonusItem()));
        } else {
            loot = rollVanilla(level, player, hook, rod);
            FishSpecies rolled = loot.isEmpty() ? FishSpecies.JUNK : FishSpecies.fromLoot(loot.getFirst());
            species = rolled.isJunk() ? rolled : Fish.bite(rolled, waters, random);
        }

        boolean deepWater = waters.deepOcean() || waters.deep(Waters.DEEP);
        int misses = com.minedew.fishing.encounter.FishingStreaks.get(level.getServer()).misses(player.getUUID());
        FishSize size = species.isJunk()
            ? FishSize.SMALL
            : FishSize.roll(random, level.isRaining(), deepWater, waters.night(), misses);

        return new HookedCatch(species, size, loot);
    }

    /**
     * A bite on a line hung over the End's void: the void's own table rather than vanilla's, which
     * would hand up cod (see {@link VoidFish}). Another mod's biter is still asked first, as on every
     * bite.
     */
    public static HookedCatch rollVoid(ServerLevel level, ServerPlayer player, FishingHook hook) {
        RandomSource random = level.getRandom();
        TheVoid where = TheVoid.at(level, hook.blockPosition());
        Quarry species = MinedewFishingApi.bite(level, player, hook);
        List<ItemStack> loot;
        if (species != null) {
            loot = species.getBonusItem() == null ? List.of() : List.of(new ItemStack(species.getBonusItem()));
        } else {
            float luck = ((MinedewFishingHookAccess) hook).minedew$luck() + player.getLuck();
            VoidFish.Bite bite = VoidFish.roll(where, luck, random);
            species = bite.quarry();
            loot = bite.loot();
        }
        int misses = com.minedew.fishing.encounter.FishingStreaks.get(level.getServer()).misses(player.getUUID());
        FishSize size = species.isJunk()
            ? FishSize.SMALL
            : FishSize.roll(random, VoidFish.sizeShifts(where), misses);
        return new HookedCatch(species, size, loot);
    }

    private static List<ItemStack> rollVanilla(ServerLevel level, ServerPlayer player, FishingHook hook, ItemStack rod) {
        float luck = ((MinedewFishingHookAccess) hook).minedew$luck() + player.getLuck();
        LootParams params = new LootParams.Builder(level)
            .withParameter(LootContextParams.ORIGIN, hook.position())
            .withParameter(LootContextParams.TOOL, rod)
            .withParameter(LootContextParams.THIS_ENTITY, hook)
            .withLuck(luck)
            .create(LootContextParamSets.FISHING);

        LootTable table = level.getServer().reloadableRegistries().getLootTable(BuiltInLootTables.FISHING);
        return List.copyOf(table.getRandomItems(params));
    }
}
