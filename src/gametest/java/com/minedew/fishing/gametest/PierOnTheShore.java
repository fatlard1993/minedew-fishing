package com.minedew.fishing.gametest;

import com.minedew.fishing.MinedewFishing;
import com.minedew.fishing.integration.FishingPier;
import java.util.concurrent.atomic.AtomicBoolean;
import justfatlard.pandorical.gametest.Smoke;
import justfatlard.village_builder.building.StructureEntry;
import justfatlard.village_builder.village.VillageNeedsAnalyzer;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * A village by the water can build a fishing pier, and a village with no shore is never offered one.
 * Through Village Builder's own entry: its site finder answers nothing on dry ground, and, once a
 * pond is dug beside the village, names the nearest shore; the pier then goes up there through
 * Village Builder's placement, the deck over the water, its piles down to the bed, with the
 * fisherman's barrel and a chest of his stores on it, and the pond left a pond.
 */
public final class PierOnTheShore implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        Smoke.run(context, MinedewFishing.MOD_ID, session -> {
            if (!FabricLoader.getInstance().isModLoaded("village-builder")) {
                throw new AssertionError("village-builder is not loaded beside the mod: the pier is not tested");
            }
            BlockPos[] standing = new BlockPos[1];
            // The player is the server's, and only to be asked on its thread.
            session.onServer(server -> standing[0] = session.player().blockPosition());
            BlockPos center = standing[0];
            load(session, center.offset(-48, 0, -48), center.offset(48, 0, 48));
            session.onServer(server -> {
                ServerLevel level = server.overworld();
                StructureEntry entry = justfatlard.village_builder.Main.STRUCTURE_REGISTRY.get(FishingPier.ID);
                check(entry != null, "the fishing pier is not in Village Builder's list");
                check(entry.planProvider() != null && entry.siteFinder() != null, "the fishing pier does not choose its own site");
                check(entry.limitGroup().equals(FishingPier.LIMIT_GROUP) && entry.maxPerVillage() == 1, "the fishing pier is not one per village");
                check(entry.satisfiesNeed(VillageNeedsAnalyzer.VillageNeed.PROFESSION), "the fishing pier does not answer a need for work");

                check(entry.siteFinder().findSite(level, center, level.getRandom()) == null,
                    "a village with no water near it was offered a pier");

                // A pond east of the village, three deep, eleven by thirteen.
                int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, center.getX() + 15, center.getZ()) - 1;
                for (BlockPos pos : BlockPos.betweenClosed(
                        new BlockPos(center.getX() + 10, ground - 2, center.getZ() - 6),
                        new BlockPos(center.getX() + 20, ground, center.getZ() + 6))) {
                    level.setBlock(pos, Blocks.WATER.defaultBlockState(), 3);
                }
                for (BlockPos pos : BlockPos.betweenClosed(
                        new BlockPos(center.getX() + 10, ground + 1, center.getZ() - 6),
                        new BlockPos(center.getX() + 20, ground + 4, center.getZ() + 6))) {
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
                }

                BlockPos origin = entry.siteFinder().findSite(level, center, level.getRandom());
                check(origin != null, "a village beside a pond was not offered a pier");
                check(justfatlard.village_builder.Main.BUILDING_MANAGER.placeBuildPlan(level, origin, entry.planProvider(),
                    "plains", entry.clearanceSize(), center, true), "Village Builder could not build the pier");

                int barrels = 0, piles = 0, deckOverWater = 0;
                boolean stores = false;
                for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-2, -2, -2), origin.offset(12, 20, 12))) {
                    if (level.getBlockState(pos).is(Blocks.BARREL)) barrels++;
                    // A pile's foot: a log under the deck standing on the bed, not on water or another log.
                    if (pos.getY() < ground && level.getBlockState(pos).is(Blocks.OAK_LOG)
                            && !level.getBlockState(pos.below()).is(Blocks.WATER) && !level.getBlockState(pos.below()).is(Blocks.OAK_LOG)) piles++;
                    if (level.getBlockState(pos).is(Blocks.OAK_PLANKS) && level.getBlockState(pos.below()).is(Blocks.WATER)) deckOverWater++;
                    if (level.getBlockEntity(pos) instanceof ChestBlockEntity chest && chest.getLootTable() != null
                            && chest.getLootTable().identifier().equals(Identifier.withDefaultNamespace("chests/village/village_fisher"))) {
                        stores = true;
                    }
                }
                check(barrels == 1, "the pier has " + barrels + " barrels, not the fisherman's one");
                check(stores, "the pier has no chest of the fisherman's stores");
                check(piles >= 4, "only " + piles + " of the pier's piles reach the bed");
                check(deckOverWater >= 10, "the pier's deck is not over the water (" + deckOverWater + " planks over it)");
                check(level.getBlockState(new BlockPos(center.getX() + 20, ground, center.getZ() + 6)).is(Blocks.WATER),
                    "building the pier filled the pond in");
            });
        });
    }

    /** Force-loads the chunks between two corners, and waits until every one of them is in. */
    private static void load(Smoke.Session session, BlockPos from, BlockPos to) {
        int x0 = Math.min(from.getX(), to.getX()), x1 = Math.max(from.getX(), to.getX());
        int z0 = Math.min(from.getZ(), to.getZ()), z1 = Math.max(from.getZ(), to.getZ());
        session.onServer(server -> {
            for (int cx = SectionPos.blockToSectionCoord(x0); cx <= SectionPos.blockToSectionCoord(x1); cx++) {
                for (int cz = SectionPos.blockToSectionCoord(z0); cz <= SectionPos.blockToSectionCoord(z1); cz++) {
                    server.overworld().setChunkForced(cx, cz, true);
                }
            }
        });
        AtomicBoolean ready = new AtomicBoolean();
        for (int tries = 0; tries < 120 && !ready.get(); tries++) {
            session.waitTicks(10);
            session.onServer(server -> {
                boolean all = true;
                for (int cx = SectionPos.blockToSectionCoord(x0); cx <= SectionPos.blockToSectionCoord(x1) && all; cx++) {
                    for (int cz = SectionPos.blockToSectionCoord(z0); cz <= SectionPos.blockToSectionCoord(z1) && all; cz++) {
                        all = server.overworld().hasChunk(cx, cz);
                    }
                }
                ready.set(all);
            });
        }
        check(ready.get(), "the ground at " + from + " to " + to + " never loaded");
    }

    private static void check(boolean condition, String failure) {
        if (!condition) throw new AssertionError(failure);
    }
}
