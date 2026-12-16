package com.minedew.fishing.gametest;

import com.minedew.fishing.FishingConfig;
import com.minedew.fishing.FishingDifficulty;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;

/**
 * A player makes the fight easier for themselves, with no op: the pick is made the way a player
 * makes it, through Pandorical's settings as the player, and read back as what the next fish is
 * fought at. Easier only: the server's level, or an op's for that player, is the most it can be.
 *
 * <p>Every check is made, and every failure reported together at the end.
 */
public final class OwnDifficulty implements FabricClientGameTest {

	private final List<String> failures = new ArrayList<>();

	@Override
	public void runTest(ClientGameTestContext context) {
		Smoke.run(context, "minedew-fishing", session -> {
			FishingDifficulty[] server = new FishingDifficulty[1];
			session.onServer(s -> server[0] = FishingConfig.difficulty());
			try {
				session.onServer(s -> FishingConfig.setDifficulty(FishingDifficulty.NORMAL));

				pick(session, "easiest");
				expect(session, FishingDifficulty.EASIEST, "a player's own Easiest on a Normal server");

				// Harder than the server's is no pick at all: they fish at the server's.
				session.onServer(s -> FishingConfig.setDifficulty(FishingDifficulty.EASY));
				pick(session, "normal");
				expect(session, FishingDifficulty.EASY, "a player's own Normal on an Easy server");

				// An op's level for them is the ceiling in the server's place, and their pick goes under it.
				session.onServer(s -> FishingDifficulty.choose(session.player(), FishingDifficulty.HARD));
				pick(session, "easy");
				expect(session, FishingDifficulty.EASY, "a player's own Easy under an op's Hard for them");
				session.onServer(s -> FishingDifficulty.choose(session.player(), FishingDifficulty.EASIEST));
				expect(session, FishingDifficulty.EASIEST, "a player's own Easy under an op's Easiest for them");

				// Back to the server's, which takes the pick away.
				session.onServer(s -> FishingDifficulty.choose(session.player(), null));
				pick(session, "server");
				expect(session, FishingDifficulty.EASY, "a player back on the server's Easy");
			} finally {
				session.onServer(s -> {
					FishingDifficulty.choose(session.player(), null);
					FishingDifficulty.chooseOwn(session.player(), null);
					FishingConfig.setDifficulty(server[0]);
				});
			}

			if (!this.failures.isEmpty()) {
				throw new AssertionError("own difficulty: " + String.join("; ", this.failures));
			}
		});
	}

	/** The pick, made as the player makes it: the settings command the mods menu's page stands for. */
	private static void pick(Smoke.Session session, String level) {
		session.command("pandorical settings minedew-fishing my_difficulty " + level);
	}

	private void expect(Smoke.Session session, FishingDifficulty want, String what) {
		FishingDifficulty[] got = new FishingDifficulty[1];
		session.onServer(s -> got[0] = FishingDifficulty.of(session.player()));
		if (got[0] != want) this.failures.add(what + " fished at " + got[0] + ", not " + want);
	}
}
