package com.minedew.fishing.derby;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A pond dug into a derby's ground: round, four deep in the middle and two at the edge, on a sand
 * bed, with a rim of dry ground a block wide all round that nobody falls in from.
 *
 * @param middle the middle of the square it stands on, at the height people stand on the ground
 * @param reach  how far the square runs every way from the middle; the water stops a block short
 */
public record Pond(BlockPos middle, int reach) {
	/** Deep enough for anything that wants deep water: {@code Waters.deep(4)} under the bobber. */
	static final int DEEPEST = 4;

	/** Whether this spot, at any height, is on the pond's square, rim included. */
	public boolean holds(BlockPos pos) {
		return Math.abs(pos.getX() - middle.getX()) <= reach && Math.abs(pos.getZ() - middle.getZ()) <= reach;
	}

	/** How deep the water is this far from the middle, or 0 where it is the rim. */
	public int depth(int east, int south) {
		double out = Math.sqrt(east * east + south * south);
		double water = reach - 1;
		if (out > water) return 0;
		return out <= water * 0.45 ? DEEPEST : out <= water * 0.8 ? 3 : 2;
	}

	/** The ring of ground just round the water, which is sand. */
	private boolean shore(int east, int south) {
		return Math.sqrt(east * east + south * south) <= reach + 0.5;
	}

	/** Where someone stands on the rim, dry, looking in: the east side. */
	public BlockPos bank() {
		return middle.offset(reach, 0, 0);
	}

	/**
	 * Dug: water and its bed, every block beside or under it that would let it out made solid, and
	 * the rim sand. Only on loaded ground; false, with nothing touched, where any of it is not.
	 */
	public boolean dig(ServerLevel level) {
		for (int east = -reach; east <= reach; east += reach) {
			for (int south = -reach; south <= reach; south += reach) {
				if (!level.hasChunkAt(middle.offset(east, 0, south))) return false;
			}
		}
		int top = middle.getY() - 1;
		BlockState water = Blocks.WATER.defaultBlockState();
		for (int east = -reach; east <= reach; east++) {
			for (int south = -reach; south <= reach; south++) {
				int deep = depth(east, south);
				for (int down = 0; down <= DEEPEST + 1; down++) {
					BlockPos at = new BlockPos(middle.getX() + east, top - down, middle.getZ() + south);
					if (down < deep) {
						level.setBlock(at, water, Block.UPDATE_CLIENTS);
					} else if (down == deep && deep > 0) {
						level.setBlock(at, Blocks.SAND.defaultBlockState(), Block.UPDATE_CLIENTS);
					} else if (down == 0 && deep == 0 && shore(east, south)) {
						level.setBlock(at, Blocks.SAND.defaultBlockState(), Block.UPDATE_CLIENTS);
					} else if (!level.getBlockState(at).isSolid()) {
						level.setBlock(at, Blocks.DIRT.defaultBlockState(), Block.UPDATE_CLIENTS);
					}
				}
				if (deep > 0) {
					for (int up = 1; up <= 3; up++) {
						BlockPos above = new BlockPos(middle.getX() + east, top + up, middle.getZ() + south);
						if (!level.getBlockState(above).isAir()) level.setBlock(above, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
					}
				}
			}
		}
		return true;
	}
}
