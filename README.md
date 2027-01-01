<h1 align="center">
  <img src="docs/branding/icon.png" alt="Smogfront logo" width="160">
  <br>
  Smogfront
</h1>

<p align="center">A real-time strategy game on a planet under smog, as an SC4J mod.</p>

<p align="center">
  <a href="https://github.com/fogofwarlabs/sc4j-smogfront/releases"><img src="https://img.shields.io/github/v/release/fogofwarlabs/sc4j-smogfront" alt="Release"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-Apache--2.0-blue" alt="License: Apache-2.0"></a>
</p>

<p align="center"><b>English</b> | <a href="README.ko.md">한국어</a></p>

---

![A Seren base](docs/images/base.png)

![Faber machines around a Stack in the smog](docs/images/smog.png)

Smogfront runs on [SC4J](https://github.com/fogofwarlabs/sc4j) and needs no other game. Its mod id is `smogfront`, its jar `smogfront.jar`.

- [Game](#game)
- [Install](#install)
- [Build from source](#build-from-source)
- [Tests](#tests)
- [Repository layout](#repository-layout)
- [Documentation](#documentation)
- [Contributing](#contributing)
- [Releases](#releases)
- [Licence](#licence)

## Game

Stacks and Vents spread smog over the map. Smog hides ground units from enemies that are not close, and Seren units see half as far in it. The smog of a Stack that is shut down recedes.

| Faction | Way to play |
|---|---|
| Seren | domes, walkers and aircraft; clears smog |
| Faber | vehicles that drive to a place and deploy into buildings |
| Caligo | bands and beasts that fight from inside the smog |

| Mode | Content |
|---|---|
| Campaign | four Seren missions |
| Skirmish | one person and computer players on seven maps for two to eight players |
| Multiplayer | LAN and Beacon.Link rooms with teams, computer players and observers |
| Custom games | five maps with rules of their own |
| Map editor | ground, objects, locations, triggers and texts of a map |

The game is in English and Korean.

## Install

In the SC4J launcher, install the mod from the repository `fogofwarlabs/sc4j-smogfront`.

## Build from source

Building needs JDK 25. Run the commands from the repository root; on Linux and macOS use `./gradlew` instead of `.\gradlew.bat` and `/` in paths.

```powershell
git clone https://github.com/fogofwarlabs/sc4j-smogfront.git
cd sc4j-smogfront
.\gradlew.bat build
```

The engine version is `sc4jVersion` in `gradle.properties`, resolved from Maven Central (snapshot versions from its snapshot repository). An engine checkout at `-Psc4j.engine.dir=<folder>` takes its place.

| Command | Result |
|---|---|
| `.\gradlew.bat jar` | `build/libs/smogfront.jar` |
| `.\gradlew.bat run` | runs the game with the user data of `build/sc4j-run/`, or of the SC4J install that `-Psc4j.install=<folder>` names |
| `.\gradlew.bat installMod -Psc4j.install=<folder>` | copies `smogfront.jar` into `mods/` of an SC4J install |

## Tests

| Command | Runs |
|---|---|
| `.\gradlew.bat run --args="--tool check-pack"` | reads the sprites, tiles and pictures of the pack and checks the muzzles of the units and the campaigns |
| `.\gradlew.bat run --args="--task simulate -- --ticks 6000"` | a game of computer players without a window |
| `.\gradlew.bat run --args="--task scenario -- --name <scenario>"` | a scenario of the game rules without a window; without `--name` all of them |

## Repository layout

| Path | Contents |
|---|---|
| `src/main/java` | game rules, computer players, client, map editor, scenarios |
| `src/main/resources/smogfront/pack` | sprites, tiles, interface, sounds, music and the content tables (`content.json`) |
| `src/main/resources/smogfront/maps`, `campaigns` | maps and campaigns |
| `src/main/resources/smogfront/text` | texts in English and Korean |
| `assets/` | models, source pictures and the scripts that build the pictures, fonts and some of the maps of the game |
| `docs/` | asset guide, launcher art, screenshots |
| `licenses/` | third-party licence texts |

## Documentation

| Document | Topic |
|---|---|
| [Assets](docs/assets.md) | building sprites, tiles, pictures, fonts and maps |
| [Branding](docs/branding/README.md) | launcher icon and banners |
| [Mod author guide](https://github.com/fogofwarlabs/sc4j/blob/main/docs/mod-guide.md) | making an SC4J mod |

## Contributing

Follow the engine's [contributing guide](https://github.com/fogofwarlabs/sc4j/blob/main/CONTRIBUTING.md). Run the scenarios when you change the rules.

## Releases

On `develop`, set `version=X.Y.Z` and a released `sc4jVersion` in `gradle.properties`. Merge a pull request from `develop` into `main` titled ``Release version `X.Y.Z` `` with a merge commit. The push to `main` creates the GitHub release `vX.Y.Z` with `smogfront.jar` and `smogfront.jar.sha256`.

## Licence

[Apache License 2.0](LICENSE). Third-party material: [NOTICE](NOTICE), [`licenses/`](licenses/).
