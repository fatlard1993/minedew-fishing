package com.minedew.fishing.gametest;

import com.minedew.fishing.api.MinedewFishingApi;
import com.minedew.fishing.derby.FishingDerby;
import com.minedew.fishing.encounter.FishingEncounter;
import com.minedew.fishing.encounter.FishingEncounterManager;
import com.minedew.fishing.encounter.MinigameTuning;
import com.minedew.fishing.fish.HookedCatch;
import justfatlard.pandorical.api.PandoricalApi;
import justfatlard.pandorical.gametest.Pictures;
import justfatlard.pandorical.gametest.Smoke;
import justfatlard.pvp_dimensions.api.ArenaGame;
import justfatlard.pvp_dimensions.arena.Arena;
import justfatlard.pvp_dimensions.arena.Arenas;
import justfatlard.pvp_dimensions.arena.Games;
import justfatlard.pvp_dimensions.arena.Goals;
import justfatlard.pvp_dimensions.preset.Preset;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerConnection;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluids;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

/**
 * A fishing derby, played: the starting preset found and started as an arena, its pond dug deep
 * enough to fish, and real fish caught in it the whole way a player catches one, cast, bite, strike
 * and fight, by a hand that keeps the bar under the fish. Played twice: free for all with harder
 * fights scoring more, its points checked against the fish caught and the win handed out when time
 * runs out; and with teams, each fish counting one, won the moment the team reaches the target.
 */
public final class DerbyPlays implements FabricClientGameTest {
	/** Long enough for a few fish at Lure II, with the odd one lost. */
	private static final int GIVE_UP = 6000;

	@Override
	public void runTest(ClientGameTestContext context) {
		Smoke.run(context, "minedew-fishing", session -> {
			// The player's own Easiest, so a hand that only chases the fish lands most of them.
			session.command("pandorical settings minedew-fishing my_difficulty easiest");
			Hand.start(ask(session, server -> session.player().getUUID()));
			try {
				timeUp(session);
				target(session);
			} finally {
				Hand.stop();
				session.command("pandorical settings minedew-fishing my_difficulty server");
			}
		});
		System.out.println("[minedew-fishing test] PASSED DerbyPlays");
	}

	/** Free for all, harder fights scoring more, played to two fish and then out of time. */
	private static void timeUp(Smoke.Session session) {
		start(session, preset -> {});
		BlockPos[] pond = pond(session, "pond", FishingDerby.POND_REACH);
		check("No fish yet".equals(status(session)), "the line before any catch is " + status(session));

		fish(session, pond, 2, () -> Hand.landed.size() >= 2);
		int worth = Hand.landed.stream().mapToInt(FishingDerby::worth).sum();
		String line = status(session);
		check(line != null && line.startsWith(worth + " points. Best: "), "after " + Hand.labels() + " worth " + worth + ", the line is " + line);
		if (Pictures.wanted()) picture(session, pond);

		boolean crowned = ask(session, server -> Goals.timeUp(server, arena(session)));
		check(crowned, "time ran out on a derby with one angler and " + worth + " points, and nobody won");
		check(ask(session, server -> arena(session).closesAt > 0), "the derby was won at time up but is not closing");
		home(session);
	}

	/** Teams, each fish counting one, to a target of two: won by the catch that reaches it. */
	private static void target(Smoke.Session session) {
		start(session, preset -> {
			preset.mode = Preset.Mode.TEAMS;
			preset.settings.put(FishingDerby.SCORING.key(), "each");
			preset.settings.put(FishingDerby.TARGET.key(), "2");
		});
		int team = ask(session, server -> arena(session).member(session.player().getUUID()).team);
		check(team >= 0, "a player in a teams derby is on no team");
		BlockPos[] pond = pond(session, "pond_" + team, FishingDerby.TEAM_POND_REACH);
		// Nobody is on the other team, and its pond is dug all the same, as the derby began.
		pond(session, "pond_" + (1 - team), FishingDerby.TEAM_POND_REACH);
		check(("No fish yet, your team 0 fish").equals(status(session)), "a team's line before any catch is " + status(session));

		fish(session, pond, 2, () -> ask(session, server -> {
			Arena arena = Arenas.of(session.player());
			return arena == null || arena.closesAt > 0;
		}));
		check(Hand.landed.size() == 2, "a derby to two fish ended after " + Hand.labels());
		check(ask(session, server -> {
			Arena arena = Arenas.of(session.player());
			return arena == null || arena.winners.contains(session.player().getUUID());
		}), "the team that reached the target did not win");
		home(session);
	}

	// --- The arena ---

	private static void start(Smoke.Session session, java.util.function.Consumer<Preset> tweak) {
		session.onServer(server -> {
			ArenaGame game = Games.game(FishingDerby.ID);
			check(game != null, "the fishing derby was not found: " + Games.games());
			Preset preset = Games.kind(game);
			check(preset.activeGoal() == Preset.Goal.GAME && preset.game.equals(FishingDerby.ID), "a new preset is not played for the derby");
			check("Fishing derby".equals(preset.name) && !preset.entryKit.isEmpty() && !preset.pvp,
				"the derby's starting preset was not read: " + preset.name);
			preset.waitingRoom = false;
			preset.lifeMinutes = 30;
			tweak.accept(preset);
			Arenas.Pending pending = Arenas.start(server, session.player(), "fishing-derby-test", preset,
				new Arenas.Start(Arenas.Invite.NOBODY, List.of(), false, true), complaint -> {
					throw new AssertionError("the derby would not start: " + complaint);
				});
			check(pending != null, "no arena");
		});
		waitFor(session, 2400, "the derby to start", () -> ask(session, server -> {
			Arena arena = Arenas.of(session.player());
			return arena != null && arena.phase == Arena.Phase.LIVE && session.player().level().dimension().equals(arena.dimension);
		}));
		Hand.landed.clear();
	}

	/** The pond this side fishes: dug, with water to the depth asked for, on a bed of sand. */
	private static BlockPos[] pond(Smoke.Session session, String name, int reach) {
		waitFor(session, 200, "the pond " + name, () -> ask(session, server -> ponds(session).contains(name)));
		return ask(session, server -> {
			int[] at = ponds(session).getIntArray(name).orElseThrow();
			check(at[3] == reach, name + " reaches " + at[3] + ", not " + reach);
			BlockPos middle = new BlockPos(at[0], at[1], at[2]);
			ServerLevel level = (ServerLevel) session.player().level();
			for (int down = 1; down <= 4; down++) {
				check(level.getFluidState(middle.below(down)).is(Fluids.WATER), name + " is not water " + down + " down in the middle");
			}
			check(level.getBlockState(middle.below(5)).is(Blocks.SAND), name + " has no sand bed under its middle");
			check(level.getFluidState(middle.offset(reach - 1, -1, 0)).is(Fluids.WATER), name + " has no water at its edge");
			check(!level.getFluidState(middle.offset(reach, -1, 0)).is(Fluids.WATER), name + " has no dry rim");
			check(level.getBlockState(middle).isAir(), name + " is covered over");
			return new BlockPos[] {middle, middle.offset(reach, 0, 0)};
		});
	}

	private static CompoundTag ponds(Smoke.Session session) {
		Arena arena = arena(session);
		return arena.gameData.getCompoundOrEmpty(FishingDerby.DATA).getCompoundOrEmpty("ponds");
	}

	/** Fishing from the bank until the derby says so. */
	private static void fish(Smoke.Session session, BlockPos[] pond, int fish, java.util.function.BooleanSupplier done) {
		Hand.bank = pond[1];
		Hand.fishing = true;
		try {
			waitFor(session, GIVE_UP, fish + " fish in the derby", done);
		} finally {
			Hand.fishing = false;
		}
	}

	/**
	 * The docs' picture: the next fish fought from the bank, the bar up and the derby's points in
	 * the corner. The hand holds the meter short of full until the shot is in, so the fish is still
	 * on the line however long the frame takes to settle.
	 */
	private static void picture(Smoke.Session session, BlockPos[] pond) {
		ClientGameTestContext context = session.context();
		TestServerConnection connection = connection(session);
		// The test client starts with the HUD hidden, and the bar and the scoreboard are the point.
		context.setScreen(() -> null);
		boolean hidden = context.computeOnClient(client -> client.gui.hud.isHidden());
		if (hidden) context.runOnClient(client -> client.gui.hud.toggle());
		Hand.holding = true;
		try {
			Hand.bank = pond[1];
			Hand.fishing = true;
			waitFor(session, GIVE_UP, "a fish on the line for the picture", () -> ask(session, server -> {
				FishingEncounter encounter = FishingEncounterManager.encounterOf(session.player().getUUID());
				return encounter != null && !encounter.finished && !encounter.inHookSet() && encounter.fightTicks >= 10;
			}));
			// Pandorical's badge for the notices the derby left waiting would sit over the corner.
			session.onServer(server -> PandoricalApi.hud().hide(session.player(), "pandorical:notices_badge"));
			Pictures.shoot(context, connection, "fishing-derby");
		} finally {
			Hand.holding = false;
			Hand.fishing = false;
			if (hidden) context.runOnClient(client -> client.gui.hud.toggle());
		}
	}

	/** The session's connection, which Pictures settles on and Smoke keeps to itself. */
	private static TestServerConnection connection(Smoke.Session session) {
		try {
			java.lang.reflect.Field field = Smoke.Session.class.getDeclaredField("connection");
			field.setAccessible(true);
			return (TestServerConnection) field.get(session);
		} catch (ReflectiveOperationException e) {
			throw new AssertionError("could not reach the session's connection for the picture", e);
		}
	}

	private static void home(Smoke.Session session) {
		waitFor(session, 1200, "the derby to close", () -> ask(session, server -> Arenas.of(session.player()) == null));
	}

	private static Arena arena(Smoke.Session session) {
		Arena arena = Arenas.of(session.player());
		check(arena != null, "the player is not in the derby");
		return arena;
	}

	private static String status(Smoke.Session session) {
		return ask(session, server -> Goals.status(arena(session), session.player().getUUID()));
	}

	// --- The hand ---

	/**
	 * A player at the rod, a tick at a time on the server, through the rod's own use: casts from the
	 * bank, strikes the moment a fish bites, and taps whenever the fish is above the middle of the bar.
	 */
	static final class Hand {
		static volatile UUID angler;
		static volatile boolean fishing;
		static volatile BlockPos bank;
		/** For a picture: the meter kept short of full, so the fight lasts until the shot is in. */
		static volatile boolean holding;
		static final List<HookedCatch> landed = new java.util.concurrent.CopyOnWriteArrayList<>();
		private static boolean registered;
		private static int idle;
		private static int waiting;

		static void start(UUID player) {
			angler = player;
			if (registered) return;
			registered = true;
			MinedewFishingApi.addLanding((who, caught) -> {
				if (who.getUUID().equals(angler) && fishing && !caught.species().isJunk()) landed.add(caught);
			});
			ServerTickEvents.END_SERVER_TICK.register(Hand::tick);
		}

		static void stop() {
			fishing = false;
			angler = null;
		}

		static String labels() {
			List<String> names = new ArrayList<>();
			for (HookedCatch caught : landed) names.add(caught.label());
			return names.toString();
		}

		private static void tick(MinecraftServer server) {
			UUID id = angler;
			if (id == null || !fishing || bank == null) return;
			ServerPlayer player = server.getPlayerList().getPlayer(id);
			if (player == null) return;
			FishingEncounter encounter = FishingEncounterManager.encounterOf(id);
			if (encounter != null && !encounter.finished) {
				idle = 0;
				waiting = 0;
				if (holding && encounter.progress > 0.7F) encounter.progress = 0.7F;
				if (encounter.inHookSet() || encounter.fish.position() > encounter.bobberPosition + encounter.bobberSize * 0.5F) use(player);
				return;
			}
			if (player.fishing != null) {
				// A line out a minute with nothing on it is reeled in and cast again.
				if (++waiting > 1200) {
					waiting = 0;
					use(player);
				}
				return;
			}
			if (++idle < MinigameTuning.RECAST_GUARD_TICKS + 20) return;
			idle = 0;
			player.teleportTo((ServerLevel) player.level(), bank.getX() + 0.5, bank.getY(), bank.getZ() + 0.5, java.util.Set.of(), 90F, 25F, true);
			use(player);
		}

		private static void use(ServerPlayer player) {
			player.gameMode.useItem(player, player.level(), player.getMainHandItem(), InteractionHand.MAIN_HAND);
		}
	}

	// --- Waiting ---

	private static void waitFor(Smoke.Session session, int ticks, String what, java.util.function.BooleanSupplier done) {
		for (int waited = 0; waited < ticks; waited += 10) {
			if (done.getAsBoolean()) return;
			session.waitTicks(10);
		}
		if (!done.getAsBoolean()) throw new AssertionError("waited " + ticks + " ticks for " + what);
	}

	private static <T> T ask(Smoke.Session session, Function<MinecraftServer, T> question) {
		AtomicReference<T> answer = new AtomicReference<>();
		session.onServer(server -> answer.set(question.apply(server)));
		return answer.get();
	}

	private static void check(boolean holds, String otherwise) {
		if (!holds) throw new AssertionError(otherwise);
	}
}
