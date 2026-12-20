package com.minedew.fishing.derby;

import com.minedew.fishing.MinedewFishing;
import com.minedew.fishing.api.MinedewFishingApi;
import com.minedew.fishing.fish.HookedCatch;
import com.minedew.fishing.hud.MinigameHud;
import justfatlard.pvp_dimensions.api.ArenaGame;
import justfatlard.pvp_dimensions.api.GameRun;
import justfatlard.pvp_dimensions.api.Setting;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Fishing derby: everyone fishes the same water against the clock, each fish landed on the bar
 * scores, and whoever has the most when time runs out wins. Bigger fish and rarer ones score more,
 * unless the preset counts every fish as one. With teams on, each team fishes a pond of its own and
 * scores together.
 *
 * <p>A game of PvP Dimensions, loaded only where that mod is, by its {@code pvp-dimensions-game}
 * entrypoint. It hears a catch through {@link MinedewFishingApi#addLanding}, so only a fight won on
 * the bar scores: a player whose client cannot show the bar fishes the vanilla way and scores
 * nothing, and is told so on arrival.
 */
public final class FishingDerby implements ArenaGame {
	public static final String ID = MinedewFishing.MOD_ID + ":fishing_derby";
	/** What the run keeps in its saved data, under one key of this game's own. */
	public static final String DATA = MinedewFishing.MOD_ID + ".derby";

	public static final Setting.Choice SCORING = new Setting.Choice(MinedewFishing.MOD_ID + ":scoring", "What scores",
		"Whether a big or rare fish is worth more than a small common one", "harder", List.of(
			new Setting.Choice.Option("harder", "Harder fights score more"),
			new Setting.Choice.Option("each", "Each fish counts one")));
	public static final Setting.Number TARGET = new Setting.Number(MinedewFishing.MOD_ID + ":catch_target", "Points to win",
		"The first to this many wins on the spot; 0 plays to the end of the time", 0, 0, 200, 5, "");

	/** How far the middle pond reaches, and a team's own. */
	public static final int POND_REACH = 8;
	public static final int TEAM_POND_REACH = 5;

	/** One player's derby. */
	static final class Angler {
		String name = "";
		int team = -1;
		int points;
		int catches;
		String best = "";
		int bestWorth;
	}

	/** A run's derby, rebuilt from its saved data the first time it is asked for after a restart. */
	static final class State {
		final Map<UUID, Angler> anglers = new LinkedHashMap<>();
		final Map<Integer, Integer> teams = new HashMap<>();
		/** Who was last told to lead: a player's id, {@code team:<n>}, or empty. */
		String leader = "";
		final Map<String, Pond> ponds = new LinkedHashMap<>();
	}

	private static final Map<String, State> STATES = new HashMap<>();
	/** The runs seen live, for a catch to find which one it was made in. */
	private static final Map<String, GameRun> RUNS = new HashMap<>();
	private static boolean listening;

	public FishingDerby() {
		if (listening) return;
		listening = true;
		MinedewFishingApi.addLanding(FishingDerby::landed);
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			STATES.clear();
			RUNS.clear();
		});
	}

	@Override
	public String id() {
		return ID;
	}

	@Override
	public String name() {
		return "Fishing derby";
	}

	@Override
	public String icon() {
		return "minecraft:fishing_rod";
	}

	@Override
	public String about() {
		return "Cast into the pond and land fish on the bar. Whoever has scored the most when time runs out wins";
	}

	@Override
	public List<Setting> settings() {
		return List.of(SCORING, TARGET);
	}

	// --- The run ---

	@Override
	public void begin(GameRun run) {
		RUNS.put(run.id(), run);
		State state = new State();
		STATES.put(run.id(), state);
		run.data().remove(DATA);
		ponds(run, state);
	}

	@Override
	public void joined(GameRun run, ServerPlayer player) {
		RUNS.put(run.id(), run);
		State state = state(run);
		Pond pond = state.ponds.get(pondName(run.team(player)));
		if (pond != null && pond.holds(player.blockPosition())) {
			BlockPos bank = pond.bank();
			player.teleportTo(run.level(), bank.getX() + 0.5, bank.getY(), bank.getZ() + 0.5, java.util.Set.of(), 90F, 30F, true);
		}
		Angler angler = state.anglers.computeIfAbsent(player.getUUID(), id -> new Angler());
		angler.name = player.getName().getString();
		if (!MinigameHud.canRender(player)) {
			player.sendSystemMessage(net.minecraft.network.chat.Component.literal(
				"Only a fish fought on the bar scores here, and the bar needs Pandorical on your side. You can still fish for fun"));
		}
	}

	@Override
	public void tick(GameRun run) {
		RUNS.put(run.id(), run);
		ponds(run, state(run));
	}

	@Override
	public @Nullable String status(GameRun run, ServerPlayer player) {
		State state = state(run);
		Angler angler = state.anglers.get(player.getUUID());
		int team = run.team(player);
		String own = angler == null || angler.catches == 0 ? "No fish yet" : count(run, angler.points);
		if (team >= 0) own += ", your team " + count(run, state.teams.getOrDefault(team, 0));
		if (angler != null && !angler.best.isEmpty()) own += ". Best: " + angler.best;
		return own;
	}

	@Override
	public boolean timeUp(GameRun run) {
		State state = state(run);
		String top = top(state);
		if (top == null) return false;
		String how = "the most " + (each(run) ? "fish" : "points") + " when time ran out";
		return crown(run, state, top, how);
	}

	@Override
	public void end(GameRun run) {
		STATES.remove(run.id());
		RUNS.remove(run.id());
	}

	// --- Scoring ---

	/** What a catch is worth when harder fights score more: its size, from one to four, and two more for a rare fish. */
	public static int worth(HookedCatch caught) {
		return caught.size().difficulty() + (caught.species().rare() ? 2 : 0);
	}

	private static boolean each(GameRun run) {
		return "each".equals(run.choice(SCORING));
	}

	private static String count(GameRun run, int score) {
		return score + (each(run) ? " fish" : score == 1 ? " point" : " points");
	}

	private static void landed(ServerPlayer player, HookedCatch caught) {
		for (GameRun run : RUNS.values()) {
			if (!run.players().contains(player)) continue;
			score(run, player, caught);
			return;
		}
	}

	/** A catch made in this run: scored, said to its angler, and the lead told if it changed hands. */
	static void score(GameRun run, ServerPlayer player, HookedCatch caught) {
		if (caught.species().isJunk()) {
			player.sendSystemMessage(net.minecraft.network.chat.Component.literal(caught.label() + " does not count"));
			return;
		}
		State state = state(run);
		Angler angler = state.anglers.computeIfAbsent(player.getUUID(), id -> new Angler());
		angler.name = player.getName().getString();
		int team = run.team(player);
		angler.team = team;
		int worth = worth(caught);
		int scored = each(run) ? 1 : worth;
		angler.points += scored;
		angler.catches++;
		if (worth > angler.bestWorth) {
			angler.bestWorth = worth;
			angler.best = caught.label();
		}
		if (team >= 0) state.teams.merge(team, scored, Integer::sum);
		save(run, state);

		player.sendSystemMessage(net.minecraft.network.chat.Component.literal(
			caught.label() + ": " + (each(run) ? "that's " + count(run, angler.points) : "+" + count(run, scored) + ", " + angler.points + " in all")));

		String top = top(state);
		if (top != null && !top.equals(state.leader)) {
			state.leader = top;
			save(run, state);
			run.tell(who(run, state, top) + " leads with " + count(run, scoreOf(state, top)));
		}

		int target = run.number(TARGET);
		int mine = team >= 0 ? state.teams.getOrDefault(team, 0) : angler.points;
		if (target > 0 && mine >= target) {
			crown(run, state, team >= 0 ? "team:" + team : player.getUUID().toString(), "first to " + count(run, target));
		}
	}

	/** The one ahead of everyone, a player or with teams a team, or null where nobody has scored or the top is shared. */
	static @Nullable String top(State state) {
		boolean teams = !state.teams.isEmpty();
		String best = null;
		int most = 0;
		boolean shared = false;
		if (teams) {
			for (var entry : state.teams.entrySet()) {
				if (entry.getValue() > most) {
					best = "team:" + entry.getKey();
					most = entry.getValue();
					shared = false;
				} else if (entry.getValue() == most && most > 0) {
					shared = true;
				}
			}
		} else {
			for (var entry : state.anglers.entrySet()) {
				int points = entry.getValue().points;
				if (points > most) {
					best = entry.getKey().toString();
					most = points;
					shared = false;
				} else if (points == most && most > 0) {
					shared = true;
				}
			}
		}
		return shared ? null : best;
	}

	private static int scoreOf(State state, String who) {
		if (who.startsWith("team:")) return state.teams.getOrDefault(Integer.parseInt(who.substring(5)), 0);
		Angler angler = state.anglers.get(UUID.fromString(who));
		return angler == null ? 0 : angler.points;
	}

	private static String who(GameRun run, State state, String who) {
		if (who.startsWith("team:")) return run.teamName(Integer.parseInt(who.substring(5)));
		Angler angler = state.anglers.get(UUID.fromString(who));
		return angler == null ? "Someone" : angler.name;
	}

	/** The win, to a team or to a player still inside; false where the player has gone. */
	private static boolean crown(GameRun run, State state, String who, String how) {
		if (who.startsWith("team:")) {
			run.winTeam(Integer.parseInt(who.substring(5)), how);
			return true;
		}
		UUID id = UUID.fromString(who);
		for (ServerPlayer player : run.players()) {
			if (!player.getUUID().equals(id)) continue;
			run.winPlayer(player, how);
			return true;
		}
		return false;
	}

	// --- Ponds ---

	private static String pondName(int team) {
		return team < 0 ? "pond" : "pond_" + team;
	}

	/** Every side's pond not dug yet: all of them as the derby begins, and again for one that would not dig. */
	private static void ponds(GameRun run, State state) {
		if (run.teams() == 0) pondFor(run, state, -1);
		for (int team = 0; team < run.teams(); team++) pondFor(run, state, team);
	}

	/**
	 * The pond a side fishes: the middle one without teams, and with them one of the team's own,
	 * between its ground and the middle.
	 */
	private static void pondFor(GameRun run, State state, int team) {
		String name = pondName(team);
		if (state.ponds.containsKey(name)) return;
		int middle = run.width() / 2;
		int east = middle;
		int south = middle;
		int reach = POND_REACH;
		if (team >= 0) {
			reach = TEAM_POND_REACH;
			BlockPos corner = run.at(0, 0, 0);
			BlockPos start = run.start(team);
			int fromEast = start.getX() - corner.getX();
			int fromSouth = start.getZ() - corner.getZ();
			east = fromEast + (middle - fromEast) / 3;
			south = fromSouth + (middle - fromSouth) / 3;
		}
		BlockPos at = run.place(MinedewFishing.MOD_ID + ":" + name, east, south, reach, 3, true);
		if (at == null) {
			if (reach > TEAM_POND_REACH) at = run.place(MinedewFishing.MOD_ID + ":" + name, east, south, reach = TEAM_POND_REACH, 3, true);
			if (at == null) {
				state.ponds.put(name, new Pond(run.center(), 0));
				run.tell("There's no room on this ground for a pond. Look for water");
				return;
			}
		}
		Pond pond = new Pond(at, reach);
		if (!pond.dig(run.level())) {
			// Its ground not loaded yet: let the square go, for the next second to claim afresh.
			run.release(MinedewFishing.MOD_ID + ":" + name);
			return;
		}
		state.ponds.put(name, pond);
		save(run, state);
		for (ServerPlayer standing : run.players()) {
			if (!pond.holds(standing.blockPosition())) continue;
			BlockPos bank = pond.bank();
			standing.teleportTo(run.level(), bank.getX() + 0.5, bank.getY(), bank.getZ() + 0.5, java.util.Set.of(), 90F, 30F, true);
		}
	}

	/** The ponds dug for this run so far, by name: {@code pond}, or {@code pond_<team>}. */
	public static Map<String, Pond> ponds(GameRun run) {
		return Map.copyOf(state(run).ponds);
	}

	// --- Saved ---

	private static State state(GameRun run) {
		return STATES.computeIfAbsent(run.id(), id -> read(run.data().getCompoundOrEmpty(DATA)));
	}

	static State read(CompoundTag tag) {
		State state = new State();
		CompoundTag anglers = tag.getCompoundOrEmpty("anglers");
		for (String key : anglers.keySet()) {
			UUID id;
			try {
				id = UUID.fromString(key);
			} catch (IllegalArgumentException notAnId) {
				continue;
			}
			CompoundTag one = anglers.getCompoundOrEmpty(key);
			Angler angler = new Angler();
			angler.name = one.getStringOr("name", "");
			angler.team = one.getIntOr("team", -1);
			angler.points = one.getIntOr("points", 0);
			angler.catches = one.getIntOr("catches", 0);
			angler.best = one.getStringOr("best", "");
			angler.bestWorth = one.getIntOr("best_worth", 0);
			state.anglers.put(id, angler);
		}
		CompoundTag teams = tag.getCompoundOrEmpty("teams");
		for (String key : teams.keySet()) {
			try {
				state.teams.put(Integer.parseInt(key), teams.getIntOr(key, 0));
			} catch (NumberFormatException notATeam) {
				// Not one this game wrote.
			}
		}
		state.leader = tag.getStringOr("leader", "");
		CompoundTag ponds = tag.getCompoundOrEmpty("ponds");
		for (String key : ponds.keySet()) {
			int[] at = ponds.getIntArray(key).orElse(new int[0]);
			if (at.length == 4) state.ponds.put(key, new Pond(new BlockPos(at[0], at[1], at[2]), at[3]));
		}
		return state;
	}

	private static void save(GameRun run, State state) {
		CompoundTag tag = new CompoundTag();
		CompoundTag anglers = new CompoundTag();
		for (var entry : state.anglers.entrySet()) {
			Angler angler = entry.getValue();
			CompoundTag one = new CompoundTag();
			one.putString("name", angler.name);
			one.putInt("team", angler.team);
			one.putInt("points", angler.points);
			one.putInt("catches", angler.catches);
			one.putString("best", angler.best);
			one.putInt("best_worth", angler.bestWorth);
			anglers.put(entry.getKey().toString(), one);
		}
		tag.put("anglers", anglers);
		CompoundTag teams = new CompoundTag();
		for (var entry : state.teams.entrySet()) teams.putInt(Integer.toString(entry.getKey()), entry.getValue());
		tag.put("teams", teams);
		tag.putString("leader", state.leader);
		CompoundTag ponds = new CompoundTag();
		for (var entry : state.ponds.entrySet()) {
			Pond pond = entry.getValue();
			ponds.putIntArray(entry.getKey(), new int[] {pond.middle().getX(), pond.middle().getY(), pond.middle().getZ(), pond.reach()});
		}
		tag.put("ponds", ponds);
		run.data().put(DATA, tag);
	}
}
