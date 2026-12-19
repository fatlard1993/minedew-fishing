# Minedew Fishing

<a href="https://fatlard1993.github.io/ender-index/mod/github/fatlard1993/minedew-fishing"><img src="https://fatlard1993.github.io/ender-index/badge.svg" alt="Get it on ender index"></a>

The moment a fish bites becomes a fight: set the hook, then hold the fish on a bar, Stardew Valley style.

![The fight: the fish on the water column, the catch meter beside it, and a clean strike's bonus](screenshots/the-fight.jpg)

## Good to know

- **Set the hook** exactly the way you already do it: the bobber splashes and goes under, so right-click.
- **Fight it on the bar.** Every right-click gives your bobber one kick upward; keep the marker inside it and the catch meter fills. Fill it and the fish is yours. Empty it and it is gone.
- **The first four seconds of a fight cannot lose it.**
- **Thirty-three fish, and junk, and five more off the edge of the End.** Where you cast is what you catch.
- **Difficulty comes from size**, not species. Every fish comes in Small, Medium, Large and Trophy.
- **Making it easier for yourself.** Pick **Your fishing difficulty** on Minedew Fishing's page of Pandorical's mods menu. No op needed.

## Fishing derby

With [PvP Dimensions](https://github.com/fatlard1993/pvp-dimensions) installed, a preset can play a fishing derby: everyone fishes a pond dug into the arena against the clock, each fish landed on the bar scores, more for a bigger or rarer one, and the most points when time runs out wins. Free for all, or in teams with a pond each.

## Learn more

- [The fight](docs/the-fight.md): setting the hook and the clean strike, the bar and the catch meter, and treasure.
- [What's on the line](docs/fish.md): which fish lives in which water, at which hour and depth, movement and size, a landed fish shown off, fillets, the fish swimming in the world, and sharks from Cobble Jaws.
- [Off the edge](docs/off-the-edge.md): fishing the End's void, and its five fish.
- [Tips](docs/tips.md): the hook set, rhythm, holding the use key, and finding a fish.
- [Getting better, getting paid, and difficulty](docs/progress.md): the Angler's Log, a bad run getting kinder, experience by the fish, and the four difficulties.
- [Fishing derby](docs/fishing-derby.md): the derby with PvP Dimensions, its ponds, what each fish scores and its settings.
- [In the village](docs/villages.md): the fisherman's lessons with Village Quests, and the fishing pier Village Builder builds.

## For server owners

### Pandorical

Minedew Fishing is server-authoritative and entirely server-side. The whole state machine (hook-set timing, fish motion, bobber physics, meter, treasure, outcome) runs on the server, and no minedew-fishing jar is ever needed on a client:

- The player's click is the ordinary rod right-click, which the server already receives as a vanilla use packet. The mod observes it server-side during an encounter and cancels vanilla reeling. There is no custom packet and no client-reported timing.
- The fight renders as a **Pandorical HUD overlay** driven entirely by declarative updates pushed from the server, including Pandorical's `particle_burst` component for the chest's capture ring, which the client animates itself off a phase clock rather than being fed per-tick. The hook set renders nothing at all: vanilla's own splash and dipped bobber are the prompt.

**[Pandorical](https://github.com/fatlard1993/pandorical) is required on the server, beside [Fabric API](https://modrinth.com/mod/fabric-api), and on the client for the minigame.** Vanilla clients can join: if a connecting player doesn't have Pandorical, this mod leaves their fishing hook alone entirely and vanilla's normal fishing behavior applies unmodified for that player. There is no fallback minigame or reduced-feature mode. A client without Pandorical also sees the vanilla cod and salmon rather than fillets, and the vanilla fish in the world rather than their new looks.

### Fishing difficulty

The server's difficulty is `difficulty` in `config/minedew-fishing.properties` (`easiest`, `easy`, `normal` or `hard`; default `normal`). Ops can also change it on the Minedew Fishing page of Pandorical's mods menu, which writes it back to the file. It is the hardest anyone fishes: each player can pick an easier one for themselves on the same page, never a harder one. Harder is not on offer because nothing rides on it, so a family server set to Easiest stays Easiest for everyone. An op can set one player's over the server's, which becomes that player's ceiling in its place:

- `/fishing difficulty` (anyone): says the server's difficulty, yours if an op set one for you, and your own easier pick. Ops also see every online player an op set one for
- `/fishing difficulty server <level>` (ops): sets the server's difficulty
- `/fishing difficulty player <players> <level>` (ops): sets it for those players, over the server's. It stays with the player across restarts and deaths
- `/fishing difficulty player <players> server` (ops): hands those players back to the server's

### Mods that do the same job

Tide changes fishing and adds fish too. It is listed as a conflict in this mod's manifest, so the loader says so at startup.

### Development

Installing is in [DEVELOPMENT.md](DEVELOPMENT.md).

### License

MIT, see [LICENSE](LICENSE).

### Credits

- Inspired by [Stardew Valley](https://www.stardewvalley.net/) by ConcernedApe
- Built with [Fabric](https://fabricmc.net/)
- Created by justfatlard
