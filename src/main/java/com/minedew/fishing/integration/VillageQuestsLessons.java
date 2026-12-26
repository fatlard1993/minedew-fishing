package com.minedew.fishing.integration;

import com.minedew.fishing.fish.Fish;
import com.minedew.fishing.fish.FishFamily;
import com.minedew.fishing.fish.Waters;
import com.minedew.fishing.fish.WildFish;
import java.util.List;
import justfatlard.village_quests.api.LessonApi;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * A fisherman teaching how to read what is on the line.
 *
 * <p>Registered with Village Quests when that mod is present. The minigame's
 * whole skill is recognising a fish from how it swims before the name is ever
 * shown, so the first lessons ask for one of the plain fish at a time and hand
 * back its signature -- which is a thing a player would otherwise learn by
 * losing a few hundred fish. The two after them are what the plain fish cannot
 * teach: that the water decides which fish bites, and that kin move alike. Both
 * ask for a fish alive in a bucket, because a bucket remembers which fish it
 * holds and a fillet does not.
 *
 * <p>Village Quests counts a student's progress in lessons done, so new lessons
 * go before the last: anyone part-way through meets them next, and anyone who
 * graduated stays graduated.
 *
 * <p>Every number quoted below is from {@code MinigameTuning} and the fish
 * enums rather than the README, including the two the README rounds off: the
 * free look before a fight is forty ticks, not indefinite, and the level-flight
 * tapping rate is about twice a second.
 *
 * <p>This class must only be touched behind a mod-loaded check. It refers to
 * Village Quests types directly, so loading it without that mod present throws.
 */
public final class VillageQuestsLessons {
	private VillageQuestsLessons() {}

	public static void register() {
		LessonApi.register(new LessonApi.Craft(
			"minedew-fishing:angling",
			"fisherman",
			LessonApi.Policy.standard(),
			lessons(),
			new LessonApi.Openings(
				LessonApi.lines(
					"{former} has died, and I'm sorry. They were teaching you to fish, and I can teach you the rest. ",
					"I know {former} was teaching you to fish. I can carry on now that they've died. ",
					"You were {former}'s student. I'll start from where they stopped. "),
				LessonApi.lines(
					"I've got your next fishing lesson ready. Ask me for work when you have time.",
					"I can teach you about another fish. Ask me for work when you're ready.",
					"There's another fishing lesson for you. Ask me for work whenever you like."),
				LessonApi.lines(
					"{former} has died. They were teaching you to fish, weren't they? I can teach you the rest if you ask me "
						+ "for work.",
					"I heard about {former}. I'm a fisherman too, so ask me for work if you want to finish your lessons."),
				LessonApi.lines(
					"You know how to land a fish! Somebody taught you well.",
					"I hear you tap instead of clicking as fast as you can. That's the right way to do it.",
					"{mentor} taught you to fish, didn't they? They're a good teacher.")),
			new LessonApi.Hooks() {
				@Override
				public void onGraduate(ServerPlayer player, ServerLevel world, LessonApi.Teacher teacher) {
					teacher.give(new ItemStack(Items.FISHING_ROD));
					teacher.says("Here's a fishing rod for you. There are a lot more kinds of fish out there, so go and see "
						+ "how many you can catch!");
					teacher.laterInTheVillage("I heard you finished all the fishing lessons. Well done!", 0);
				}
			}));
	}

	private static List<LessonApi.Lesson> lessons() {
		return List.of(
			new LessonApi.Lesson(
				"Let's start with cod, because it's the easiest fish to learn on. Go fishing in the sea and bring me one. You "
					+ "won't get a cod from a river, because rivers have their own fish.",
				"catch a cod in the sea for {name}",
				"Thank you! That's a cod.",
				"When the bobber goes under the water, click right away. If you click too early you catch nothing, and if you "
					+ "wait until it comes back up, the fish is gone. That's the only time you have to be quick.",
				"After that, you just have to keep up with the fish on the bar. Cod are easy: they stay near the middle and "
					+ "only make short, quick moves.",
				Items.COD, stack -> stack.is(Items.COD), 6),

			new LessonApi.Lesson(
				"Next, bring me a salmon. You'll find them in rivers and in cold seas. They're harder to follow than cod, so "
					+ "you may lose a few first.",
				"catch a salmon for {name}. They live in rivers and cold seas",
				"Thank you! That's a salmon.",
				"Each click pushes you up the bar a little, and then you sink again. If you click about twice a second, you "
					+ "stay level. Click a bit faster to go up, and a bit slower to go down.",
				"Clicking as fast as you can doesn't help. You just get stuck at the top. A salmon shoots up the bar and then "
					+ "glides back down while it rests, so let yourself sink when it does.",
				Items.SALMON, stack -> stack.is(Items.SALMON), 6),

			new LessonApi.Lesson(
				"Now would you catch me a pufferfish? They live in warm seas, in water that isn't very deep. They're hard to "
					+ "follow, so don't worry if you lose a few.",
				"catch a pufferfish for {name}. They live in warm, shallow seas",
				"Thank you! Careful, it's poisonous to eat.",
				"For the first few seconds after you hook a fish, the meter can't go below where it started. So use that time "
					+ "to watch how the fish moves.",
				"A pufferfish stays still for a long time, a little higher than other fish, and then it moves suddenly. If you "
					+ "see a fish doing that, get level with it and wait.",
				Items.PUFFERFISH, stack -> stack.is(Items.PUFFERFISH), 8),

			new LessonApi.Lesson(
				"Next, bring me a tropical fish. You'll find them in warm seas. It doesn't have to be alive, so you can catch "
					+ "it with your rod.",
				"catch a tropical fish for {name}. They live in warm seas",
				"Thank you! That's a pretty one.",
				"Tropical fish shake, and they change direction all the time. No other fish does that, so that's how you can "
					+ "tell. The game doesn't show you what you've hooked until you land it. There are about two dozen "
					+ "kinds of tropical fish to find.",
				"About one fish in five is a big one. You get more big ones when it's raining, at night, or in deep water, and "
					+ "most of all when it's all three.",
				Items.TROPICAL_FISH, stack -> stack.is(Items.TROPICAL_FISH), 8),

			new LessonApi.Lesson(
				"This time, bring me a live freshwater fish in a bucket. Find one swimming in a river, a lake or a swamp, and "
					+ "use a water bucket on it. It can't be a cod or a salmon.",
				"bring {name} a live fish from a river, lake or swamp in a bucket, but not a cod or a salmon",
				"Thank you! What a nice fish.",
				"The kind of fish you catch depends on where you're fishing. The same bite that gets you a cod in the sea gets "
					+ "you a perch in a cold river, or a bass in a sunny pond.",
				"So if you want a certain fish, try a different place. It matters how warm the water is, how deep it is, if "
					+ "it's day or night, and if it's raining. Pike and bass like shallow water, and catfish and "
					+ "walleye like it deep. If you see a fish swimming somewhere, you can catch it there.",
				Items.COD_BUCKET, VillageQuestsLessons::freshwaterFish, 8),

			new LessonApi.Lesson(
				"Now would you bring me a live herring in a bucket? They're small silver fish that swim in groups in cold "
					+ "seas. A sardine, an anchovy or a shad will do too, because they're all the same family.",
				"bring {name} a live herring, sardine, anchovy or shad in a bucket",
				"Thank you! That's one of the herring family.",
				"Fish in the same family move the same way on the bar. The herring family makes small, nervous turns. Bass "
					+ "jump. Carp keep swimming slowly. Pike and catfish stay still and then rush off. Eels never stop "
					+ "moving.",
				"Some fish have a habit of their own as well. A walleye stops still now and then, and a smallmouth bass makes "
					+ "a sudden run. None of them is harder to catch than a cod, but big ones always are.",
				Items.SALMON_BUCKET, VillageQuestsLessons::herringKin, 8),

			new LessonApi.Lesson(
				"This is the last lesson. Would you catch me a nautilus shell? You only find treasure like that in open water, "
					+ "so fish well away from the shore, with nothing above you. It may take a while.",
				"catch a nautilus shell for {name}. Fish in open water, with nothing above you",
				"Thank you! What a beautiful shell.",
				"When you hook something that isn't a fish, it's heavy, and it jerks and then stops. Old boots do that, but so "
					+ "do saddles and nautilus shells, so it's worth pulling in.",
				"About one time in five, a treasure chest shows up on the bar and stays in one place. Stay level with it for "
					+ "almost 2 seconds to pick it up. You only get to keep it if you land the fish too, so wait until "
					+ "the fish swims past the chest and get both at once.",
				Items.NAUTILUS_SHELL, stack -> stack.is(Items.NAUTILUS_SHELL), 12));
	}

	/** One of the water's own: a fish of a river, a pond or a swamp, and not just the plain one. */
	private static boolean freshwaterFish(ItemStack stack) {
		Fish fish = WildFish.inBucket(stack);
		return fish != null && fish != Fish.plain(fish.getRolledFrom())
			&& (fish.foundIn(Waters.Kind.RIVER) || fish.foundIn(Waters.Kind.LAKE) || fish.foundIn(Waters.Kind.SWAMP));
	}

	private static boolean herringKin(ItemStack stack) {
		Fish fish = WildFish.inBucket(stack);
		return fish != null && fish.getFamily() == FishFamily.HERRINGS;
	}
}
