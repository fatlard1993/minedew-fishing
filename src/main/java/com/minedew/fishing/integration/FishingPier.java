package com.minedew.fishing.integration;

import com.minedew.fishing.MinedewFishing;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jspecify.annotations.Nullable;

/**
 * A fishing pier for Village Builder's villages, where a village meets the water: a plank deck run
 * straight out from the shore on log piles, railed down both sides and open at the end to cast from,
 * with a lantern on each end post, the fisherman's barrel and a chest of the fisherman's stores.
 *
 * <p>Built by code rather than from a template, because a pier is the shore's shape: its piles go
 * down to whatever bed the water has, and it can only stand where land runs out into water deep
 * enough to fish. Village Builder's {@code SiteFinder} is what makes that possible: a village is
 * offered a pier only while there is somewhere for one ({@link #find}), and the pier goes exactly
 * there, with no ground levelled under it. A village with no shore is never asked to gather for one.
 *
 * <p>One per village (a limit group of one), answering a village short of work (the barrel is a
 * fisherman's job site) or of food. Reached by reflection and proxies, as village-castles builds
 * its keeps: nothing here names a Village Builder type, so the mod builds and runs without it.
 */
public final class FishingPier {
    private FishingPier() {}

    public static final Identifier ID = Identifier.fromNamespaceAndPath(MinedewFishing.MOD_ID, "fishing_pier");

    /** Every pier counts against this, so a village has one. */
    public static final String LIMIT_GROUP = MinedewFishing.MOD_ID + ":fishing_pier";

    /** How far from the village's middle a shore is looked for. */
    static final int SEARCH_RADIUS = 40;

    /** Deck cells out over the water, past the one on the shore. */
    static final int LENGTH = 7;

    /** How deep the water must be at the end of the pier, to be worth casting into. */
    static final int MIN_DEPTH = 2;

    /** The deepest a pile is driven: below that the pier stands on the piles it has. */
    static final int MAX_PILE = 16;

    /** The pier's footprint as Village Builder records it: long side both ways. */
    static final int CLEARANCE = LENGTH + 1;

    private static final Identifier FISHER_STORES = Identifier.withDefaultNamespace("chests/village/village_fisher");

    /**
     * Piers found and not yet built, by origin: the finder works the whole layout out, and the
     * provider that builds it is handed only the origin. Emptied when the server stops, since a
     * position means nothing in the next world.
     */
    private static final Map<BlockPos, Pier> FOUND = new ConcurrentHashMap<>();

    /**
     * Where a pier goes: the shore cell it starts from, the way it runs out, and the water's
     * surface and the deck's height. {@code origin} is the plan's minimum corner.
     */
    record Pier(BlockPos shore, Direction out, int deckY, BlockPos origin, Vec3i size) {}

    public static void register() {
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> FOUND.clear());
        if (!FabricLoader.getInstance().isModLoaded("village-builder")) return;

        try {
            Class<?> api = Class.forName("justfatlard.village_builder.api.VillageBuilderAPI");
            Class<?> needs = Class.forName("justfatlard.village_builder.village.VillageNeedsAnalyzer$VillageNeed");
            @SuppressWarnings({"unchecked", "rawtypes"})
            Object profession = Enum.valueOf((Class) needs, "PROFESSION");
            @SuppressWarnings({"unchecked", "rawtypes"})
            Object food = Enum.valueOf((Class) needs, "FOOD");
            Constructor<?> requirement = Class.forName(
                "justfatlard.village_builder.building.StructureType$MaterialRequirement")
                .getDeclaredConstructor(Item.class, int.class);
            Class<?> planClass = Class.forName("justfatlard.village_builder.api.BuildPlan");
            Constructor<?> plan = planClass.getDeclaredConstructor(Vec3i.class, Map.class, List.class);
            Constructor<?> chest = Class.forName("justfatlard.village_builder.api.BuildPlan$Chest")
                .getDeclaredConstructor(BlockPos.class, Direction.class, Identifier.class);
            Class<?> providerInterface = Class.forName("justfatlard.village_builder.api.BuildPlanProvider");
            Class<?> finderInterface = Class.forName("justfatlard.village_builder.api.SiteFinder");
            Method registerSited = api.getMethod("registerProceduralPersistent",
                Identifier.class, String.class, Set.class, List.class, Set.class, int.class,
                String.class, int.class, providerInterface, finderInterface);

            Object provider = proxy(providerInterface, "generate", args -> {
                Pier pier = FOUND.remove((BlockPos) args[1]);
                if (pier == null) return null;
                Plan drawn = draw((ServerLevel) args[0], pier, (String) args[3]);
                List<Object> chests = new ArrayList<>();
                chests.add(chest.newInstance(drawn.chest(), drawn.chestFacing(), FISHER_STORES));
                return plan.newInstance(pier.size(), drawn.blocks(), chests);
            });
            Object finder = proxy(finderInterface, "findSite", args -> {
                Pier pier = find((ServerLevel) args[0], (BlockPos) args[1]);
                if (pier == null) return null;
                FOUND.put(pier.origin(), pier);
                return pier.origin();
            });

            List<Object> requirements = new ArrayList<>();
            for (Map.Entry<Item, Integer> each : MATERIALS.entrySet()) {
                requirements.add(requirement.newInstance(each.getKey(), each.getValue()));
            }
            registerSited.invoke(null, ID, "Fishing Pier", Set.of(profession, food), requirements, Set.of(),
                CLEARANCE, LIMIT_GROUP, 1, provider, finder);
            MinedewFishing.LOGGER.info("[{}] Registered the fishing pier with Village Builder", MinedewFishing.MOD_ID);
        } catch (ReflectiveOperationException | LinkageError e) {
            MinedewFishing.LOGGER.warn("[{}] Village Builder is installed but has no way to build on a shore (too old?); "
                + "villages will not build fishing piers ({})", MinedewFishing.MOD_ID, e.toString());
        }
    }

    /**
     * What the builders gather: the deck, the rails and the barrel as oak planks, the piles as oak
     * logs, the lanterns as iron. Village Builder asks one list of every biome; the pier itself is
     * built in the village's own wood.
     */
    static final Map<Item, Integer> MATERIALS = Map.of(
        Items.OAK_PLANKS, 48,
        Items.OAK_LOG, 24,
        Items.IRON_INGOT, 1);

    @FunctionalInterface
    private interface Body {
        Object apply(Object[] args) throws Exception;
    }

    private static Object proxy(Class<?> type, String method, Body body) {
        return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (self, called, args) ->
            switch (called.getName()) {
                case "equals" -> self == args[0];
                case "hashCode" -> System.identityHashCode(self);
                case "toString" -> "minedew-fishing pier " + method;
                default -> {
                    if (!called.getName().equals(method)) {
                        throw new UnsupportedOperationException("Village Builder's " + type.getSimpleName()
                            + " gained an unexpected method: " + called.getName());
                    }
                    try {
                        yield body.apply(args);
                    } catch (Exception e) {
                        MinedewFishing.LOGGER.warn("[{}] Fishing pier {} failed: {}", MinedewFishing.MOD_ID, method, e.toString());
                        yield null;
                    }
                }
            });
    }

    // --- Where ----------------------------------------------------------------------------------

    /**
     * The nearest shore to the village's middle that a pier can run out from: a dry cell with a
     * straight run of open water ahead of it, three wide and {@link #LENGTH} long, its surface level
     * with the land or a block under it, at least {@link #MIN_DEPTH} deep at the far end, with
     * nothing standing on it. Reads only loaded chunks; null if there is no such shore.
     */
    public static @Nullable Pier find(ServerLevel level, BlockPos center) {
        Pier best = null;
        long bestDistance = Long.MAX_VALUE;
        for (int dx = -SEARCH_RADIUS; dx <= SEARCH_RADIUS; dx++) {
            for (int dz = -SEARCH_RADIUS; dz <= SEARCH_RADIUS; dz++) {
                long distance = (long) dx * dx + (long) dz * dz;
                if (distance > (long) SEARCH_RADIUS * SEARCH_RADIUS || distance >= bestDistance) continue;
                int x = center.getX() + dx, z = center.getZ() + dz;
                int landY = landTop(level, x, z);
                if (landY == Integer.MIN_VALUE) continue;
                for (Direction out : Direction.Plane.HORIZONTAL) {
                    Pier pier = pierFrom(level, new BlockPos(x, landY, z), out);
                    if (pier != null) {
                        best = pier;
                        bestDistance = distance;
                        break;
                    }
                }
            }
        }
        return best;
    }

    private static @Nullable Pier pierFrom(ServerLevel level, BlockPos shore, Direction out) {
        Direction across = out.getClockWise();
        int deckY = shore.getY();
        int lowest = deckY;
        for (int step = 1; step <= LENGTH; step++) {
            for (int side = -1; side <= 1; side++) {
                BlockPos column = shore.relative(out, step).relative(across, side);
                int surface = waterSurface(level, column.getX(), column.getZ());
                if (surface != deckY && surface != deckY - 1) return null;
                // Room to stand on the deck, and nothing built over the water already.
                for (int up = 1; up <= 3; up++) {
                    if (!level.getBlockState(column.atY(deckY + up)).isAir()) return null;
                }
                int bed = bedBelow(level, column.atY(surface));
                if (step == LENGTH && side == 0 && surface - bed < MIN_DEPTH) return null;
                lowest = Math.min(lowest, Math.max(bed + 1, deckY - MAX_PILE));
            }
        }
        BlockPos far = shore.relative(out, LENGTH);
        int minX = Math.min(shore.relative(across, -1).getX(), far.relative(across, 1).getX());
        minX = Math.min(minX, Math.min(shore.relative(across, 1).getX(), far.relative(across, -1).getX()));
        int minZ = Math.min(shore.relative(across, -1).getZ(), far.relative(across, 1).getZ());
        minZ = Math.min(minZ, Math.min(shore.relative(across, 1).getZ(), far.relative(across, -1).getZ()));
        boolean alongX = out.getAxis() == Direction.Axis.X;
        int sizeX = alongX ? LENGTH + 1 : 3;
        int sizeZ = alongX ? 3 : LENGTH + 1;
        BlockPos origin = new BlockPos(minX, lowest, minZ);
        return new Pier(shore, out, deckY, origin, new Vec3i(sizeX, deckY + 3 - lowest, sizeZ));
    }

    /** The top of dry, solid ground here, or MIN_VALUE for water, an unloaded column, or no ground. */
    private static int landTop(ServerLevel level, int x, int z) {
        if (!level.hasChunkAt(x, z)) return Integer.MIN_VALUE;
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
        BlockState top = level.getBlockState(new BlockPos(x, y, z));
        if (!top.getFluidState().isEmpty() || !top.isSolid()) return Integer.MIN_VALUE;
        return y;
    }

    /** The surface of open water here, or MIN_VALUE when the column's top is not water or not loaded. */
    private static int waterSurface(ServerLevel level, int x, int z) {
        if (!level.hasChunkAt(x, z)) return Integer.MIN_VALUE;
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1;
        BlockState top = level.getBlockState(new BlockPos(x, y, z));
        if (!top.is(Blocks.WATER) || !top.getFluidState().is(FluidTags.WATER)) return Integer.MIN_VALUE;
        return y;
    }

    /** The first block below the surface that is not water: what a pile stands on. */
    private static int bedBelow(ServerLevel level, BlockPos surface) {
        BlockPos.MutableBlockPos at = surface.mutable();
        for (int depth = 0; depth <= MAX_PILE; depth++) {
            at.setY(surface.getY() - depth);
            if (!level.getBlockState(at).getFluidState().is(FluidTags.WATER)) return at.getY();
        }
        return surface.getY() - MAX_PILE - 1;
    }

    // --- What -----------------------------------------------------------------------------------

    record Plan(Map<BlockPos, BlockState> blocks, BlockPos chest, Direction chestFacing) {}

    private record Wood(Block planks, Block log, Block fence, Block slab) {}

    private static Wood wood(String biome) {
        return switch (biome) {
            case "taiga", "snowy" -> new Wood(Blocks.SPRUCE_PLANKS, Blocks.SPRUCE_LOG, Blocks.SPRUCE_FENCE, Blocks.SPRUCE_SLAB);
            case "savanna" -> new Wood(Blocks.ACACIA_PLANKS, Blocks.ACACIA_LOG, Blocks.ACACIA_FENCE, Blocks.ACACIA_SLAB);
            case "desert" -> new Wood(Blocks.JUNGLE_PLANKS, Blocks.JUNGLE_LOG, Blocks.JUNGLE_FENCE, Blocks.JUNGLE_SLAB);
            default -> new Wood(Blocks.OAK_PLANKS, Blocks.OAK_LOG, Blocks.OAK_FENCE, Blocks.OAK_SLAB);
        };
    }

    /**
     * The pier's blocks, relative to its origin: the deck from the shore cell out, piles at the
     * corners and every third cell down to the bed, rails along both sides, open at the end; a
     * lantern on each end post; the barrel and the stores chest against the rail near the end.
     */
    static Plan draw(ServerLevel level, Pier pier, String biome) {
        Wood wood = wood(biome);
        Direction across = pier.out().getClockWise();
        Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
        BlockState log = wood.log().defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y);
        BlockState fence = wood.fence().defaultBlockState();

        for (int step = 0; step <= LENGTH; step++) {
            for (int side = -1; side <= 1; side++) {
                BlockPos deck = pier.shore().relative(pier.out(), step).relative(across, side).atY(pier.deckY());
                blocks.put(rel(pier, deck), wood.planks().defaultBlockState());
                boolean pile = side != 0 && step > 0 && (step % 3 == 1 || step == LENGTH);
                if (pile) {
                    for (int y = pier.deckY() - 1; y >= pier.origin().getY(); y--) {
                        BlockPos below = deck.atY(y);
                        BlockState here = level.getBlockState(below);
                        if (here.getFluidState().isEmpty() && !here.canBeReplaced()) break;
                        blocks.put(rel(pier, below), log);
                    }
                }
                // Rails down both sides from the first cell over the water, posts at the piles.
                if (side != 0 && step >= 1) {
                    blocks.put(rel(pier, deck.above()), pile ? log : fence);
                    if (step == LENGTH) {
                        blocks.put(rel(pier, deck.above(2)), Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, false));
                    }
                }
            }
        }

        // Against the left rail, one cell short of the end: the fisherman's barrel, opening onto the
        // deck, and the stores beside it. The end itself is left open to cast from.
        BlockPos barrel = pier.shore().relative(pier.out(), LENGTH - 1).relative(across, -1).atY(pier.deckY() + 1);
        blocks.put(rel(pier, barrel), Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, across));
        BlockPos chest = pier.shore().relative(pier.out(), LENGTH - 2).relative(across, -1).atY(pier.deckY() + 1);
        blocks.put(rel(pier, chest), Blocks.AIR.defaultBlockState());
        return new Plan(blocks, rel(pier, chest), across);
    }

    private static BlockPos rel(Pier pier, BlockPos world) {
        return world.subtract(pier.origin());
    }
}
