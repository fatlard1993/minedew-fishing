package com.minedew.fishing.gametest;

import com.minedew.fishing.access.MinedewFishingHookAccess;
import com.minedew.fishing.fish.FishSpecies;
import com.minedew.fishing.fish.HookedCatch;
import com.minedew.fishing.fish.Quarry;
import com.minedew.fishing.fish.TheVoid;
import com.minedew.fishing.fish.VoidFish;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Fishing off the edge of the End: a line cast over the void hangs below the cast and stays, one
 * over a floor falls to it, one over a drop anywhere else falls as it always has, a bite off the
 * edge is the void's and nothing else's, and the rarer fish keep to where they are said to live.
 *
 * <p>Every check is made, and every failure reported together at the end, so one run with
 * several faults planted shows each check catching its own.
 */
public final class VoidFishing implements FabricClientGameTest {

	/** Out in the gap around the main island: void, and no outer islands this close in. */
	private static final int GAP_X = 300;

	private final List<String> failures = new ArrayList<>();
	private FishingHook hung;

	@Override
	public void runTest(ClientGameTestContext context) {
		Smoke.run(context, "minedew-fishing", session -> {
			// Creative so the dragon pays the test no attention; a rod in hand, or the line is cut
			run(session, "gamemode creative @a");
			run(session, "item replace entity @a weapon.mainhand with minecraft:fishing_rod");

			run(session, "execute in minecraft:the_end run tp @a %d 79 0".formatted(GAP_X - 2));
			session.waitTicks(80);
			// A ledge to stand on, and the void beyond it made sure of: no stray island underneath
			run(session, "execute in minecraft:the_end run fill %d 78 -2 %d 78 12 minecraft:end_stone".formatted(GAP_X - 4, GAP_X));
			run(session, "execute in minecraft:the_end run fill %d 0 -2 %d 90 12 minecraft:air".formatted(GAP_X + 1, GAP_X + 7));
			// A floor ten blocks under the second cast, out past the ledge
			run(session, "execute in minecraft:the_end run fill %d 70 8 %d 70 12 minecraft:end_stone".formatted(GAP_X + 1, GAP_X + 7));
			run(session, "execute in minecraft:the_end run tp @a %d 79 0".formatted(GAP_X - 2));
			session.waitTicks(20);

			hangsOverTheVoid(session);
			biteIsTheVoids(session);
			fallsToAFloor(session);
			rarerFishKeepToTheirPlaces(session);
			nothingHangsInTheOverworld(session);

			if (!this.failures.isEmpty()) {
				throw new AssertionError("void fishing: " + String.join("; ", this.failures));
			}
		});
	}

	/**
	 * A command from the server's own source: the test world gives its player no commands, and a
	 * refused one fails silently, leaving a test to run on a world nobody set up.
	 */
	private static void run(Smoke.Session session, String command) {
		session.onServer(server -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command));
	}

	private void check(boolean ok, String failure) {
		if (!ok) this.failures.add(failure);
	}

	/** A line let go over the void, at rest, from where a player's eye would be. */
	private static FishingHook cast(ServerLevel level, ServerPlayer player, double x, double y, double z) {
		FishingHook hook = new FishingHook(player, level, 0, 0);
		hook.setPos(x, y, z);
		hook.setDeltaMovement(Vec3.ZERO);
		level.addFreshEntity(hook);
		return hook;
	}

	private static double surface(double castY) {
		return Mth.floor(castY) - TheVoid.HANG_DROP + 8.0 / 9.0;
	}

	private void hangsOverTheVoid(Smoke.Session session) {
		double castY = 80.62;
		session.onServer(server -> this.hung = cast(server.getLevel(Level.END), session.player(), GAP_X + 4.5, castY, 0.5));
		// Falling six blocks and settling takes about a second
		session.waitTicks(40);
		double[] first = new double[1];
		session.onServer(server -> {
			check(!this.hung.isRemoved(), "a line over the void was removed instead of hanging");
			check(((MinedewFishingHookAccess) this.hung).minedew$overTheVoid(), "a line over the void did not hang");
			first[0] = this.hung.getY();
			check(Math.abs(first[0] - surface(castY)) < 0.6,
				"a line over the void hung at " + first[0] + ", not " + TheVoid.HANG_DROP + " under its cast (" + surface(castY) + ")");
		});
		// And it stays there: still bobbing at the same height three seconds on. Short of the
		// soonest vanilla bite (100 ticks lured and 20 hooked), which would start a fight
		session.waitTicks(60);
		session.onServer(server -> {
			check(!this.hung.isRemoved(), "a hung line was removed after a while");
			check(Math.abs(this.hung.getY() - surface(castY)) < 0.6,
				"a hung line drifted to " + this.hung.getY() + " from " + surface(castY));
		});
	}

	/** Off the edge, only the void's fish, and its junk and treasure. */
	private void biteIsTheVoids(Smoke.Session session) {
		session.onServer(server -> {
			ServerLevel level = server.getLevel(Level.END);
			ServerPlayer player = session.player();
			ItemStack rod = new ItemStack(Items.FISHING_ROD);
			Set<net.minecraft.world.item.Item> side = Set.of(Items.CHORUS_FRUIT, Items.POPPED_CHORUS_FRUIT,
				Items.ENDER_PEARL, Items.SHULKER_SHELL);
			Map<String, Integer> seen = new HashMap<>();
			int fish = 0;
			for (int i = 0; i < 400; i++) {
				HookedCatch caught = HookedCatch.roll(level, player, this.hung, rod);
				Quarry quarry = caught.species();
				seen.merge(quarry.getDisplayName(), 1, Integer::sum);
				if (quarry instanceof VoidFish each) {
					fish++;
					check(each.livesIn(new TheVoid(GAP_X + 4, false)), each + " bit in the gap, where it does not live");
				} else if (quarry == FishSpecies.JUNK) {
					check(!caught.loot().isEmpty() && side.contains(caught.loot().getFirst().getItem()),
						"the void threw up " + caught.loot());
				} else {
					check(false, "the void bit with " + quarry.getDisplayName() + ", which is not the void's");
				}
			}
			// 85 in 100 are fish, at vanilla's proportions; 400 rolls land well inside this
			check(fish > 280 && fish < 400, "the void gave " + fish + " fish in 400 bites: " + seen);
		});
		session.onServer(server -> {
			if (!this.hung.isRemoved()) this.hung.discard();
		});
	}

	private void fallsToAFloor(Smoke.Session session) {
		double castY = 80.62;
		FishingHook[] hook = new FishingHook[1];
		session.onServer(server -> hook[0] = cast(server.getLevel(Level.END), session.player(), GAP_X + 4.5, castY, 10.5));
		session.waitTicks(60);
		session.onServer(server -> {
			check(!((MinedewFishingHookAccess) hook[0]).minedew$overTheVoid(), "a line over a floor hung in the air");
			double y = hook[0].getY();
			check(y > 70.9 && y < 71.5, "a line over a floor came to rest at " + y + ", not on the floor at 71");
			hook[0].discard();
		});
	}

	/** Further out, the rarer fish; only near a city, the koi. */
	private void rarerFishKeepToTheirPlaces(Smoke.Session session) {
		RandomSource random = RandomSource.create(5);
		Set<VoidFish> gap = bites(new TheVoid(GAP_X, false), random);
		check(gap.equals(EnumSet.of(VoidFish.PALE_VOID_EEL, VoidFish.CHORUSFIN)), "in the gap round the main island bit " + gap);
		Set<VoidFish> outer = bites(new TheVoid(1500, false), random);
		check(outer.equals(EnumSet.of(VoidFish.PALE_VOID_EEL, VoidFish.CHORUSFIN, VoidFish.SHULKER_SHELLBACK, VoidFish.ENDER_GAZER)),
			"among the outer islands, away from a city, bit " + outer);
		Set<VoidFish> city = bites(new TheVoid(1500, true), random);
		check(city.equals(EnumSet.allOf(VoidFish.class)), "beside a city bit " + city);

		// Where the void is read off the world: how far out, and whether a city is near, from the
		// references a generated city leaves in the chunks it stands in
		session.onServer(server -> {
			ServerLevel level = server.getLevel(Level.END);
			BlockPos at = new BlockPos(GAP_X + 4, 74, 0);
			TheVoid here = TheVoid.at(level, at);
			check(!here.outer() && Math.abs(here.distance() - (GAP_X + 4)) < 1, "the gap read as " + here);
			check(!here.nearCity(), "the gap read as near a city with none there");

			Structure endCity = level.registryAccess().lookupOrThrow(Registries.STRUCTURE).getValue(BuiltinStructures.END_CITY);
			LevelChunk chunk = level.getChunkAt(at.offset(2 * 16, 0, 0));
			var before = new HashMap<>(chunk.getAllReferences());
			chunk.addReferenceForStructure(endCity, new ChunkPos(chunk.getPos().x() + 1, chunk.getPos().z()).pack());
			check(TheVoid.at(level, at).nearCity(), "a city two chunks off did not read as near");
			chunk.setAllReferences(before);
			check(!TheVoid.at(level, at).nearCity(), "a city taken away still read as near");
		});
	}

	private static Set<VoidFish> bites(TheVoid where, RandomSource random) {
		Set<VoidFish> seen = EnumSet.noneOf(VoidFish.class);
		for (int i = 0; i < 2000; i++) seen.add(VoidFish.bite(where, random));
		return seen;
	}

	/** A drop as bottomless as the End's, dug in the overworld: the line falls down it. */
	private void nothingHangsInTheOverworld(Smoke.Session session) {
		run(session, "execute in minecraft:overworld run tp @a 0 201 0");
		session.waitTicks(80);
		run(session, "execute in minecraft:overworld run fill -2 200 -2 2 200 2 minecraft:stone");
		session.onServer(server -> {
			ServerLevel level = server.overworld();
			int bottom = level.getMinY();
			// Every block from the top of the shaft to the bottom of the world, in slices under the
			// fill limit
			for (int y = bottom; y < 200; y += 64) {
				server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),
					"execute in minecraft:overworld run fill 3 %d -2 7 %d 2 minecraft:air".formatted(y, Math.min(199, y + 63)));
			}
		});
		run(session, "execute in minecraft:overworld run tp @a 0 201 0");
		session.waitTicks(10);
		double castY = 202.62;
		FishingHook[] hook = new FishingHook[1];
		session.onServer(server -> hook[0] = cast(server.overworld(), session.player(), 5.5, castY, 0.5));
		session.waitTicks(60);
		session.onServer(server -> {
			check(!((MinedewFishingHookAccess) hook[0]).minedew$overTheVoid(), "a line hung over a drop in the overworld");
			check(hook[0].getY() < surface(castY) - 2, "a line over a drop in the overworld stopped falling at " + hook[0].getY());
			if (!hook[0].isRemoved()) hook[0].discard();
		});
	}
}
