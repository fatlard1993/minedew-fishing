package com.minedew.fishing.fish;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.level.levelgen.structure.Structure;

/**
 * Fishing off the edge of the End: where a line hangs, and what the void is like where it does.
 *
 * <p><b>Where a line hangs.</b> A bobber cast in the End that falls {@link #HANG_DROP} blocks below
 * the height it was cast from, with nothing under it at all down to the bottom of the world, stops
 * there and rides as if that were the surface of water: it bobs, it is bitten, it is fought. Every
 * other bobber is vanilla's: one over an island further down falls onto it, and nothing outside
 * the End ever hangs, however deep the drop. Measured from the cast rather than from the island's
 * edge because the cast is the one height a player always knows: the line hangs a little below
 * their feet wherever they stood.
 *
 * <p><b>What the void is like.</b> Two things, read at the bite: how far out it is from the main
 * island, and whether an End City is near. Further out, rarer fish, and bigger ones.
 *
 * @param distance  blocks from the world's axis, across the ground; the main island is at 0,0
 * @param nearCity  an End City's bounds come within {@link #CITY_REACH_CHUNKS} chunks
 */
public record TheVoid(double distance, boolean nearCity) {

    /** How far under the cast a line comes to rest in the void. */
    public static final int HANG_DROP = 6;

    /**
     * Where the outer islands begin. Vanilla generates none closer than this, so inside it the void
     * is the gap around the main island and the dragon's ring.
     */
    public static final double OUTER_ISLANDS = 1000;

    /**
     * How near an End City counts as near it, in chunks from the chunk the bobber is in. Read off the
     * structure references a generated city leaves in every chunk its pieces touch, so this is
     * "within this many chunks of the city itself" and a city on a far side of a big island is not.
     */
    public static final int CITY_REACH_CHUNKS = 3;

    /** Out among the outer islands. */
    public boolean outer() {
        return this.distance >= OUTER_ISLANDS;
    }

    /**
     * Whether a line could hang here: the End, and not a single block in the column from here to
     * the bottom of the world. An unloaded column is not known to be empty, so it is not.
     */
    public static boolean bottomless(ServerLevel level, BlockPos from) {
        if (level.dimension() != Level.END) return false;
        LevelChunk chunk = level.getChunkSource().getChunkNow(from.getX() >> 4, from.getZ() >> 4);
        if (chunk == null) return false;
        BlockPos.MutableBlockPos at = from.mutable();
        for (int y = from.getY(); y >= level.getMinY(); y--) {
            at.setY(y);
            if (!chunk.getBlockState(at).isAir()) return false;
        }
        return true;
    }

    /** The void at this spot. Reads only chunks already loaded. */
    public static TheVoid at(ServerLevel level, BlockPos pos) {
        return new TheVoid(Math.sqrt((double) pos.getX() * pos.getX() + (double) pos.getZ() * pos.getZ()),
            nearCity(level, pos));
    }

    private static boolean nearCity(ServerLevel level, BlockPos pos) {
        Structure city = level.registryAccess().lookupOrThrow(Registries.STRUCTURE).getValue(BuiltinStructures.END_CITY);
        if (city == null) return false;
        int cx = pos.getX() >> 4;
        int cz = pos.getZ() >> 4;
        for (int dx = -CITY_REACH_CHUNKS; dx <= CITY_REACH_CHUNKS; dx++) {
            for (int dz = -CITY_REACH_CHUNKS; dz <= CITY_REACH_CHUNKS; dz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx + dx, cz + dz);
                if (chunk == null) continue;
                if (chunk.getStartForStructure(city) != null || !chunk.getReferencesForStructure(city).isEmpty()) {
                    return true;
                }
            }
        }
        return false;
    }
}
