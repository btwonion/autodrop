# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project

AutoDrop is a client-side Minecraft mod (Kotlin, mixins in Java) that drops unwanted items from the player's
inventory. One source tree targets several Minecraft versions and both loaders (Fabric/Quilt and NeoForge) via
[Stonecutter](https://stonecutter.kikugie.dev/). [Modstitch Toolkit](https://github.com/isXander/modstitch-toolkit)
picks Fabric Loom or ModDevGradle per target (`propapply`) and sets the Minecraft/loader version and jar-in-jar for
either (`commonconf`). Targets are declared in `settings.gradle.kts` (`26.1` to `26.4` × fabric/neoforge).

## Commands

Requires JDK 25 (same as CI).

```bash
./gradlew build                          # all targets; what CI runs. Jars land in versions/<target>/build/libs/
./gradlew :26.3-fabric:build             # a single target
./gradlew :26.3-fabric:runClient         # dev client (game dir: versions/<target>/run/)
./gradlew :26.3-neoforge:runClient
./gradlew "Set active project to 26.1-fabric"   # switch the version the src/ comments are written for
```

There are no tests and no linter; formatting follows `.editorconfig` (4 spaces, 120 columns).

## Stonecutter

- Version- and loader-specific code lives in comments such as `//? if >26.1`, `/*? if fabric {*/ … /*?} else {*/ … /*?}*/`
  and `client.gui/*? if >26.1 {*/.hud/*?}*/`. Code for inactive versions is commented out in `src/`.
- Each `//? if` directive must stay on its own line, directly above the line it guards. An IDE reformat that moves
  it to the end of the previous code line still builds, but switching the active version then leaves both branches
  uncommented. After touching directives, switch to another target and back and check `git diff` is empty.
- The repo is committed with `26.3-fabric` active (`stonecutter.gradle.kts`); `./gradlew "Reset active project"`
  switches back to it (`vcsVersion` in `settings.gradle.kts`) before committing.
- Edit only `src/`; `versions/*/build/generated/stonecutter` is generated.
- Shared mod properties (`mod.major-version`, `mod.beta`, ...) are in `gradle.properties`; per-target Minecraft
  version, version range and dependency versions (`vers.deps.*`, `modstitch.platform`) are in
  `versions/<target>/gradle.properties`.
- Only the latest target's `vers.mcVersionRange` is open-ended (`>=26.4` on Fabric, `[26.4,)` on NeoForge). When adding
  a target, limit the previous one to its own version (`~26.3`, `[26.3,26.4)`). NeoForge needs Maven range syntax; it
  reads anything without brackets as "any version".

## Build

- `build.gradle.kts` runs once per target. `modstitch.platform` (`fabric-loom` or `moddevgradle`) decides which
  loader plugin `propapply` applies, and the script derives `isFabric` and the `fabric`/`neoforge` Stonecutter
  constants from it. Loom and ModDevGradle versions come from `gradle/libs.versions.toml`; both are declared with
  `apply false` so `propapply` can apply either.
- Loader-specific setup goes in `extensions.configure<LoomGradleExtensionAPI>` or `<ModDevExtension>`. ModDevGradle
  has no default runs, so the NeoForge `client` run is registered there. `mods.register("main")` groups the main
  source set into one mod; without it the run starts without autodrop.
- `src/main/resources/fabric.mod.json` and `META-INF/neoforge.mods.toml` are templates: `processResources` expands
  their `${...}` placeholders from the map in `build.gradle.kts` and leaves out the other loader's file. Mixin
  configs are listed in them directly. `neoforge.mods.toml` declares both `logoFile` (read up to 26.2) and
  `iconFile` (26.3+); dropping either brings back a missing icon or NeoForge's deprecation warning screen.
- Read properties with the script's `prop()`, which fails on a missing key instead of expanding to an empty string.
- Dependency scopes: Fabric API, Fabric Language Kotlin and KotlinLangForge are `implementation` (compiled against,
  installed by players); Mod Menu is `compileOnly` + `localRuntime` (optional); konfig is `implementation` +
  `ccJarInJar`, which bundles it on both loaders (Loom `include`, ModDevGradle `jarJar`).
- `postUpdate` (in `stonecutter.gradle.kts`) posts the Discord announcement when it runs and needs
  `DISCORD_WEBHOOK` and `DISCORD_ROLE_ID`.

## Architecture

**Hooks.** The mixins in `src/main/java/dev/nyon/autodrop/mixins` only forward events into Kotlin:
`MinecraftClientMixin` runs `KeyBindings.handleKeybindings` and `AutoDrop.tick()` every client tick,
`InventoryMixin` reports inventory writes, `PlayerMixin` reports the start of crouching, and
`AbstractContainerScreenMixin` fires the keybindings while a container screen has focus.
`AutoDropEntrypoint.kt` (loader-specific via Stonecutter) registers keybindings and loads the config;
`ModMenuImpl` / NeoForge's `IConfigScreenFactory` open `ProfileWorkspaceScreen`.

**Dropping (`AutoDrop.kt`).** The pickup trigger fires only when both an inventory mixin event happened and the
per-tick inventory snapshot changed; `planning/DropTriggerState` absorbs AutoDrop's own predicted result so its
drops never retrigger it. Triggers coalesce into one coroutine on the client thread (`mcScope` dispatches onto
`Minecraft`), which waits `dropDelay`, takes a fresh snapshot, plans and then sends container clicks through
`gameMode.handleContainerInput` (throw a whole stack, right-click + click outside for half, otherwise one throw
per item). Nothing runs while a config screen (`DraftScreen`) is open.

**Planning (`planning/`).** `DropPlanner` is pure Kotlin with no Minecraft imports and is shared by execution and
the config screen's preview. Drop semantics belong there, so the preview never disagrees with what is dropped.
`MinecraftPlanner` adapts the game state: it snapshots only player-owned slots, keyed by InventoryMenu index
(5–8 armor, 9–35 main, 36–44 hotbar, 45 offhand; the same indices `Profile.protectedSlots` stores), remaps them
to the currently open menu by container identity, and compiles item-predicate filters via `PredicateCache`
(server registries in a world, `VanillaRegistries` outside one).

**Config (`config/`).** `Config` → `Profile` (DROP or KEEP mode, protected slots) → `ProfileRule` (item ID or `null`
for any item, predicate, `QuantityMode`, inventory-wide minimum). The live config is the top-level `config` var
in `ConfigHandler.kt`. Konfig stores `{"version", "config"}` and decodes without looking at the version; it calls
`migrate` only when decoding fails and the stored version differs from `CONFIG_VERSION`, and resets to defaults
when decoding fails at the current version. So a format change must bump `CONFIG_VERSION` and add a migration
branch, and unknown keys must keep failing (don't enable `ignoreUnknownKeys`): that is how old `archives` configs
reach `migrateArchives`.

**Screens (`config/screen/`).** Built from vanilla widgets on the 26.x render-state API (`GuiGraphicsExtractor`,
`extract*` methods). Every screen extends `DraftScreen` and edits one shared `ConfigDraft` (a deep copy); only
`ProfileWorkspaceScreen.save()` validates (`validateConfig`), writes with `saveConfig` and replaces `config`.

**Translations.** `assets/autodrop/lang/en_us.json` and `de_de.json` must keep the same keys. Screen strings use
`screenComponent("key")`, which prefixes `menu.autodrop.screen.`.

## Releases

`changelog.md` holds only the notes for the upcoming release; publishing and the Discord post read it.
Releases run from the manually dispatched `release.yml` workflow (`./gradlew releaseMod`). Every target uploads to
Modrinth and CurseForge on its own. GitHub gets one release per mod version (tagged e.g. `3.0.1` or `3.0.1-beta1`):
the root project's `publishGithub` in `stonecutter.gradle.kts` creates it and each target's `publishGithub` attaches
its jar. `README.md` is synced to the Modrinth and CurseForge descriptions on pushes to `main`.
