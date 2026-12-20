package com.minedew.fishing.gametest;

import com.minedew.fishing.integration.FishingPier;
import justfatlard.pandorical.api.PandoricalApi;
import justfatlard.pandorical.gametest.Pictures;
import justfatlard.village_builder.building.StructureEntry;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.Vec3;

/**
 * The picture of the fishing pier for the village page: a village's pond, the pier Village Builder
 * puts up on its shore through the pier's own site finder, a village house on the bank, and the
 * fisherman out on the deck by his barrel.
 */
public final class PierShowcase implements FabricClientGameTest {
    private static final long SEED = 20261218L;
    private static final Identifier NEIGHBOUR = Identifier.withDefaultNamespace("village/plains/houses/plains_small_house_1");

    @Override
    public void runTest(ClientGameTestContext context) {
        // Only a picture comes of this, so without -Ppictures its world is not built at all.
        if (!Pictures.wanted()) return;
        try (TestSingleplayerContext world = Pictures.world(context, SEED)) {
            TestServerContext server = world.getServer();
            TestServerConnection connection = world.getConnection();
            connection.waitForChunksRender();
            server.waitFor(s -> PandoricalApi.isAvailable(connection.getServerPlayer()));
            Pictures.stage(context, server, Pictures.MORNING);

            Vec3[] frame = server.computeOnServer(s -> {
                ServerLevel level = s.overworld();
                BlockPos spawn = connection.getServerPlayer().blockPosition();
                BlockPos site = Pictures.flattest(level, spawn, "minecraft:plains", 64, 24);
                if (site == null) site = Pictures.dryGround(level, spawn.getX(), spawn.getZ(), 24);
                if (site == null) throw new AssertionError("no ground for a pond near spawn");
                site = Pictures.ground(level, site.getX(), site.getZ());
                Pictures.clearAround(level, site, 30, 16);
                // Level grass, and a pond in it east of the village: the bank at x + 3, three deep.
                for (BlockPos pos : BlockPos.betweenClosed(site.offset(-16, -1, -16), site.offset(26, -1, 16))) {
                    for (int down = 1; down <= 3; down++) level.setBlock(pos.below(down), Blocks.DIRT.defaultBlockState(), 2 | 16);
                    level.setBlock(pos, Blocks.GRASS_BLOCK.defaultBlockState(), 2 | 16);
                    for (int up = 1; up <= 20; up++) level.setBlock(pos.above(up), Blocks.AIR.defaultBlockState(), 2 | 16);
                }
                for (BlockPos pos : BlockPos.betweenClosed(site.offset(4, -4, -12), site.offset(22, -4, 12))) {
                    level.setBlock(pos, Blocks.SAND.defaultBlockState(), 2 | 16);
                }
                for (BlockPos pos : BlockPos.betweenClosed(site.offset(4, -3, -12), site.offset(22, -1, 12))) {
                    level.setBlock(pos, Blocks.WATER.defaultBlockState(), 3);
                }

                StructureEntry entry = justfatlard.village_builder.Main.STRUCTURE_REGISTRY.get(FishingPier.ID);
                if (entry == null) throw new AssertionError("the fishing pier is not in Village Builder's list");
                BlockPos origin = entry.siteFinder().findSite(level, site, level.getRandom());
                if (origin == null) throw new AssertionError("no shore for the pier in the picture");
                if (!justfatlard.village_builder.Main.BUILDING_MANAGER.placeBuildPlan(level, origin, entry.planProvider(),
                        "plains", entry.clearanceSize(), site, true)) {
                    throw new AssertionError("Village Builder could not build the pier in the picture");
                }
                // A village house on the bank behind it.
                BlockPos next = site.offset(-10, 0, -14);
                if (!justfatlard.village_builder.Main.BUILDING_MANAGER.placeTemplate(level, next, NEIGHBOUR, site, Rotation.NONE)) {
                    throw new AssertionError("the house on the bank was not built at " + next);
                }

                // The pier's extent, from what was built over the water, and the barrel the fisherman stands by.
                double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, minZ = Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
                BlockPos barrel = null;
                for (BlockPos pos : BlockPos.betweenClosed(site.offset(2, -1, -16), site.offset(26, 4, 16))) {
                    var state = level.getBlockState(pos);
                    if (state.is(Blocks.BARREL)) barrel = pos.immutable();
                    if (state.is(Blocks.OAK_PLANKS)) {
                        minX = Math.min(minX, pos.getX()); maxX = Math.max(maxX, pos.getX() + 1);
                        minZ = Math.min(minZ, pos.getZ()); maxZ = Math.max(maxZ, pos.getZ() + 1);
                    }
                }
                if (barrel == null || minX == Double.MAX_VALUE) throw new AssertionError("the pier in the picture has no deck or barrel");
                return new Vec3[] {
                    new Vec3((minX + maxX) / 2.0, site.getY() + 0.5, (minZ + maxZ) / 2.0),
                    Vec3.atBottomCenterOf(barrel)
                };
            });
            Vec3 middle = frame[0];
            Vec3 barrel = frame[1];
            // The fisherman on the deck beside his barrel, toward the middle of the pier.
            Vec3 by = barrel.add(Math.signum(middle.x - barrel.x) * 1.0, 0, Math.signum(middle.z - barrel.z) * 1.0);
            server.runCommand(("summon minecraft:villager %s %s %s {NoAI:1b,Rotation:[90f,0f],"
                + "VillagerData:{profession:\"minecraft:fisherman\",level:2,type:\"minecraft:plains\"}}")
                .formatted(by.x, by.y, by.z));

            // From over the water to the south, a little above the deck, looking back at the pier and the bank.
            Pictures.look(server, middle.add(6.0, 5.0, 13.0), middle);
            Pictures.shoot(context, connection, "pier");
        }
    }
}
