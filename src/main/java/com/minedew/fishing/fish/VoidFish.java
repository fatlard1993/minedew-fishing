package com.minedew.fishing.fish;

import com.minedew.fishing.MinedewFishing;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

import static com.minedew.fishing.fish.FishMovementPattern.*;

/**
 * What lives in the End's void, for a line hung over it (see {@link TheVoid}).
 *
 * <p>Not {@link Fish}, because nothing here answers the two questions a fish in the water does.
 * Vanilla's table is never rolled off the edge of the End - it would hand up cod - so the void keeps
 * a table of its own ({@link #roll}), at vanilla's own proportions: 85 fish, 10 junk and 5 treasure,
 * with Luck of the Sea moving them the way it moves vanilla's. And the water does not pick the fish,
 * the void does: how far out it is, and whether an End City is near.
 *
 * <p>Each still borrows a vanilla body and cuts into the fillet that body would, so a void fish is
 * cooked and eaten like any other; the shellback wears a pufferfish's box of a body and is
 * whitefish all the same. And each fights by the mod's one rule: species is how it moves, size how
 * hard it is. The two rarer outer fish trim their strength to the top of the tenth a fish is
 * allowed, and the void pushes the size roll the way deep water does, once anywhere off the edge
 * and again among the outer islands, which is where "harder further out" lives. Every signature here
 * was put through tune_sim.py, and for a good player a medium one lands 53-62%, in the band cod
 * and pufferfish set.
 */
public enum VoidFish implements Quarry {
    PALE_VOID_EEL("Pale Void Eel", FishFamily.EELS, FishSpecies.SALMON, Look.skin(EntityTypes.SALMON, "pale_void_eel"), 50,
        v -> true,
        AMBUSH, 160, 30, 0.95F),
    CHORUSFIN("Chorusfin", FishFamily.CARPS, FishSpecies.COD, Look.skin(EntityTypes.COD, "chorusfin"), 40,
        v -> true,
        LEAP, 160, 45, 1.00F),
    SHULKER_SHELLBACK("Shulker Shellback", FishFamily.SHELLBACKS, FishSpecies.COD,
        Look.skin(EntityTypes.PUFFERFISH, "shulker_shellback", 1.2F), 25,
        TheVoid::outer,
        SLOW_FLOATER, 180, 50, 1.05F),
    ENDER_GAZER("Ender Gazer", FishFamily.GAZERS, FishSpecies.SALMON, Look.skin(EntityTypes.SALMON, "ender_gazer", 0.9F), 20,
        TheVoid::outer,
        STALK, 200, 40, 1.05F),
    PURPUR_KOI("Purpur Koi", FishFamily.CARPS, FishSpecies.COD, Look.skin(EntityTypes.COD, "purpur_koi", 1.15F), 12,
        TheVoid::nearCity,
        FAST_DART, 180, 40, 1.10F);

    /** Vanilla's fishing table's own split between its three pools, and their quality per luck. */
    private static final int FISH_WEIGHT = 85, FISH_QUALITY = -1;
    private static final int JUNK_WEIGHT = 10, JUNK_QUALITY = -2;
    private static final int TREASURE_WEIGHT = 5, TREASURE_QUALITY = 2;

    private final String displayName;
    private final FishFamily family;
    private final FishSpecies rolledFrom;
    private final Look look;
    private final int weight;
    private final Predicate<TheVoid> where;
    private final FishMovementPattern accent;
    private final int accentPeriodTicks;
    private final int accentDurationTicks;
    private final float strength;

    VoidFish(String displayName, FishFamily family, FishSpecies rolledFrom, Look look, int weight,
             Predicate<TheVoid> where, FishMovementPattern accent, int accentPeriodTicks, int accentDurationTicks,
             float strength) {
        this.displayName = displayName;
        this.family = family;
        this.rolledFrom = rolledFrom;
        this.look = look;
        this.weight = weight;
        this.where = where;
        this.accent = accent;
        this.accentPeriodTicks = accentPeriodTicks;
        this.accentDurationTicks = accentDurationTicks;
        this.strength = strength;
    }

    /** One roll of the void's table: a void fish, or junk or treasure as {@link FishSpecies#JUNK}. */
    public record Bite(Quarry quarry, List<ItemStack> loot) {}

    /**
     * Roll the void's table here. Luck moves the three pools by vanilla's qualities: each level of
     * Luck of the Sea takes a point off fish and two off junk, and puts two on treasure.
     */
    public static Bite roll(TheVoid where, float luck, RandomSource random) {
        int fish = pool(FISH_WEIGHT, FISH_QUALITY, luck);
        int junk = pool(JUNK_WEIGHT, JUNK_QUALITY, luck);
        int treasure = pool(TREASURE_WEIGHT, TREASURE_QUALITY, luck);
        int roll = random.nextInt(Math.max(1, fish + junk + treasure));
        if (roll < fish) {
            VoidFish caught = bite(where, random);
            return new Bite(caught, List.of(new ItemStack(caught.getBonusItem())));
        }
        ItemStack thrown = roll < fish + junk ? junk(random) : treasure(random);
        return new Bite(FishSpecies.JUNK, List.of(thrown));
    }

    private static int pool(int weight, int quality, float luck) {
        return Math.max(0, (int) Math.floor(weight + quality * luck));
    }

    /** What chorus leaves floating off an island's edge. */
    private static ItemStack junk(RandomSource random) {
        return random.nextInt(3) < 2
            ? new ItemStack(Items.CHORUS_FRUIT, 1 + random.nextInt(2))
            : new ItemStack(Items.POPPED_CHORUS_FRUIT);
    }

    /** A pearl, mostly; very rarely the shell of something that fell. */
    private static ItemStack treasure(RandomSource random) {
        return random.nextInt(10) == 0 ? new ItemStack(Items.SHULKER_SHELL) : new ItemStack(Items.ENDER_PEARL);
    }

    /** Which fish bit, of those that live in this part of the void. */
    public static VoidFish bite(TheVoid where, RandomSource random) {
        int total = 0;
        for (VoidFish fish : values()) {
            if (fish.where.test(where)) total += fish.weight;
        }
        int roll = random.nextInt(total);
        for (VoidFish fish : values()) {
            if (!fish.where.test(where)) continue;
            roll -= fish.weight;
            if (roll < 0) return fish;
        }
        return PALE_VOID_EEL;
    }

    /**
     * Pushes toward the bigger sizes, as {@link FishSize#roll(RandomSource, int, int)} counts them:
     * one for the void being bottomless, as deep water anywhere is, and one more out among the
     * outer islands.
     */
    public static int sizeShifts(TheVoid where) {
        return 1 + (where.outer() ? 1 : 0);
    }

    /** Whether it lives here at all. */
    public boolean livesIn(TheVoid where) {
        return this.where.test(where);
    }

    /** Null for anything that is not one. */
    public static @Nullable VoidFish byId(String id) {
        for (VoidFish fish : values()) {
            if (fish.id().equals(id)) return fish;
        }
        return null;
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public FishFamily getFamily() {
        return this.family;
    }

    public Look getLook() {
        return this.look;
    }

    @Override
    public String getDisplayName() {
        return this.displayName;
    }

    @Override
    public float getBaseSpeed() {
        return this.family.getBaseSpeed();
    }

    @Override
    public float getBaseAggressiveness() {
        return this.family.getBaseAggressiveness() * this.strength;
    }

    @Override
    public FishMovementPattern getPattern() {
        return this.family.getPattern();
    }

    @Override
    public FishMovementPattern getAccent() {
        return this.accent;
    }

    @Override
    public int getAccentPeriodTicks() {
        return this.accentPeriodTicks;
    }

    @Override
    public int getAccentDurationTicks() {
        return this.accentDurationTicks;
    }

    @Override
    public Item getBonusItem() {
        return this.rolledFrom.getBonusItem();
    }

    @Override
    public EntityType<?> getDisplayEntity() {
        return this.look.body();
    }

    @Override
    public boolean rare() {
        return this.weight <= Fish.RARE_WEIGHT;
    }

    @Override
    public boolean isJunk() {
        return false;
    }

    @Override
    public void dressDisplay(Mob shown, FishSize size) {
        this.look.dress(shown, true);
    }

    @Override
    public String catchId() {
        return MinedewFishing.MOD_ID + ":" + id();
    }
}
