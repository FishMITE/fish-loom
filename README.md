# Fish Loom

Fish Loom is under development for FishLoader and MITE. The first supported game ID is
`MITE-196`. It selects the Minecraft `1.6.4` client and the `1.6.4-R196` installer.
Intermediary uses `MITE-196` and Yarn uses `MITE-196+build.1` for its first mapping build.

## Plugin development

Apply `fish-loom` on its own. It applies the remapping variant of Loom, keeps
`loom {}` available, selects a merged game JAR and uses `intermediary` for MCP
runtime names. The default Java toolchain is 25. Client runs require **LWJGL 3
with SDL3**. The extra libraries option does not enable LWJGL 2.

Fish Loom resolves the loader, reads its runtime descriptor and assembles the
game automatically. For Yarn development, use the updated local FishLoader publication and both
mapping artifacts described below. The original public 4.0.0 release cannot
launch in the named namespace.

```groovy
plugins {
    id 'fish-loom'
}

dependencies {
    minecraft 'org.moddedmite:minecraft:MITE-196'
    mappings 'org.moddedmite:yarn:MITE-196+build.1:v2'
    fishLoader 'org.moddedmite:FishLoader:4.0.0'
}

fishLoom {
    useLegacyLibraries = false
}
```

For local plugin discovery, add `pluginManagement { includeBuild('../fish-loom') }`
to the consuming project's `settings.gradle`. The `fishLoom.gameVersion` and
`fishLoom.loaderVersion` providers read the declared versions without resolving
the game or loader.

### MITE mappings

Declare a single Tiny v2 Yarn dependency for the selected game. For `MITE-196`,
Fish Loom resolves `org.moddedmite:intermediary:MITE-196:v2` automatically.
Yarn build numbers can change independently. Until the mappings are published
remotely, prepare the local repository below and add it to the consuming project.

```groovy
repositories {
    exclusiveContent {
        forRepository { maven { url = uri('../mite-mappings/build/test-maven') } }
        filter {
            includeModule 'org.moddedmite', 'intermediary'
            includeModule 'org.moddedmite', 'yarn'
        }
    }
}
```

Loom merges `official → intermediary` with `intermediary → named`. Fish Loom
checks the game version, namespaces, class correspondence and shared member
names against FishLoader's MCP mappings. The named game uses Tiny Remapper's
package access repair for classes moved by Yarn. The official and MCP game
JARs retain their original access flags.

Both mapping artifacts contribute to the cache key. Replacing a local artifact
at the same coordinate selects a fresh set of mapped JARs. Loom checks the
merged Tiny file and its JAR on configuration cache reuse and can regenerate
them offline while the original inputs remain available.

### FishLoader resolution

`fishLoom.runtime.get()` returns the validated schema 1 descriptor. Loom checks
the loader version, Java toolchain, game, entry points, MCP mapping and access
widener paths, library coordinates and native classifiers before game setup.
The raw loader stays separate from the mod classpath. Resolving `fishLwjgl3`
requests the matching `:lwjgl3` classifier on demand. Server setup uses only
the main loader artifact.

The original Maven release of 4.0.0 lacks both the descriptor and the classifier.
Fish Loom supplies a descriptor only for that exact JAR, identified by SHA-256.
To use its client with a locally built compatibility JAR, add the following
dependency alongside `fishLoader`.

```groovy
dependencies {
    fishLwjgl3Compatibility files('../FishModLoader/build/libs/FishLoader-4.0.0-lwjgl3.jar')
}
```

For a local publication containing both artifacts, give that repository
exclusive access to the loader coordinate so it takes precedence over the
original release. No file override is needed in this case.

```groovy
repositories {
    exclusiveContent {
        forRepository { maven { url = uri('../FishModLoader/build/test-maven') } }
        filter { includeModule 'org.moddedmite', 'FishLoader' }
    }
}
```

### Developing against FishLoader and other Mods

Fish Loom creates a private `fishLoaderNamed` copy after mapping the game.
Loom's loader dependency classpath includes this copy for compilation and
development runs. The original MCP JAR remains an input for remapping.
The loader's own Mixin classes and access widener use Yarn in this copy.
Bundled dependencies, services, multi-release classes and other resources
are copied unchanged. The cache under `MITE-196/fish-loader/` uses the original
loader, game, mappings and remapper version to distinguish local builds.

Use `modImplementation`, `modApi`, `modCompileOnly` or `modRuntimeOnly` for
MCP Mods. Use `implementation` for ordinary libraries. In Fish Loom projects
the metadata lookup order is `fish.mod.json`, `fml.mod.json`, then
`fabric.mod.json`. A dependency marked `Fabric-Mapping-Namespace: named`
already uses development names. Build the production Mod with `remapJar`.

For example, the development API returns a Yarn player type.

```java
import net.minecraft.entity.player.PlayerEntity;
import net.xiaoyu233.fml.reload.event.HandleChatCommandEvent;

class Example {
    PlayerEntity player(HandleChatCommandEvent event) {
        return event.getPlayer();
    }
}
```

The static helper `ModResourcePack.containsModResource(Identifier)` maps back
to `ModResourcePack.contains(ResourceLocation)` in production. This keeps it
distinct from the instance method Yarn calls `contains`.

Use the updated local loader for the named launch protocol. The original
4.0.0 release supports the API remapping tests but lacks this protocol.
The lightweight remapping probes run Knot without starting a world. Separate
opt-in launch tests run the actual client and server.

### Fish Mod resources

Declare the resources in `src/main/resources/fish.mod.json`. For example,

```json
{
  "schemaVersion": 1,
  "id": "example",
  "version": "1.0.0",
  "accessWidener": "example.accesswidener",
  "mixins": ["example.mixins.json"]
}
```

Use Yarn names in source and an `accessWidener v2 named` header. Loom finds
the local widener automatically, applies the loader rules and the local
rules to the development game, and includes only transitive rules from
compile/runtime dependencies. Run `validateAccessWidener` to check members.
`remapJar` also validates the declared file.

The published 4.0.0 loader expects the legacy `named` header on MCP rules.
Fish Loom writes this by default for Fish and FML descriptors. With the
updated loader, set `fishLoom.legacyAccessWidenerHeader = false` for the
standard `intermediary` header. Both production formats contain MCP names.

New Mods use static Mixin remapping. No annotation processor or refmap is
required. When importing a legacy Fish dependency, Loom inlines declared
refmap entries before translating selectors from MCP to Yarn. The development
copy drops the config's refmap reference to avoid applying it twice.
Literal game class resource paths passed directly to `getResource` or
`getResourceAsStream` are mapped in both directions. Use the loader's
mapping resolver for dynamically constructed names.

Use `custom.loom:injected_interfaces` for compile-time interfaces and a
Mixin for the corresponding runtime implementation. `include` writes
nested JARs to `META-INF/jars` and updates the selected descriptor. For
development, declare needed libraries and Mod dependencies on the Gradle
classpath as well. Loom removes nested JAR declarations from remapped
development dependencies to prevent duplicate loading.

### Runtime libraries and offline preparation

Fish Loom uses the versions in the loader descriptor and disables transitive
dependencies for each entry. The shared runtime includes the 12 base libraries
of FishLoader 4.0.0. Set `fishLoom.useLegacyLibraries = true` to add the six
optional compatibility libraries. Libraries bundled in the loader stay out of
the external dependency list.

Gradle client runs also receive the compatibility JAR, LWJGL 3, SDL3, OpenGL,
OpenAL and one set of natives for the Gradle JVM's OS and architecture. Windows,
macOS and Linux are supported on x86-64 and ARM64. Server runs skip these
client configurations. Unsupported client platforms fail explicitly.

In the consuming project, prepare the side you need before going offline.

```sh
./gradlew prepareFishClientRuntime
./gradlew --offline prepareFishClientRuntime
./gradlew prepareFishServerRuntime
```

These tasks resolve the loader, Loom development dependencies, mappings, game
JARs and selected runtime libraries. They check that archives open and record
SHA-256 digests in `build/reports/fish-loom/`. The reports are inventories of
the local files. The tasks do not start the game or download game assets.
Keep the same Gradle user home and any local Maven repository available.

### Running and debugging MITE

After setting up the local repositories above, run these tasks in the Mod project.

```sh
./gradlew genSources
./gradlew runClient
./gradlew runServer
```

The client uses a local development session in `run/`. The dedicated server
uses `run-server/` and defaults to `nogui`. Both use the standard Loom dev
launch injector with the side's entry point from the loader descriptor.
Loom supplies the named game path and groups the main classes and resources
unless you define your own `loom.mods`. Keep `fish.mod.json` in
`src/main/resources`. To use another working directory or local username,
configure the run before launching.

```groovy
loom {
    runs {
        client {
            runDir 'dev/client'
            programArgs '--username', 'TestPlayer'
        }
        server {
            runDir 'dev/server'
        }
    }
}
```

The first client run downloads the Mojang legacy assets and installs
`MITE Resource Pack 1.6.4.zip` from the R196 installer. To prepare these
before going offline, run `prepareFishAssets prepareFishResourcePack`
in addition to `prepareFishClientRuntime`. An existing ZIP or unpacked pack
is left in place. To reuse an existing 1.6.4 assets directory, set
`legacyAssetsDir` in Gradle properties or pass
`-PlegacyAssetsDir=/path/to/assets/virtual/legacy`. This directory must
contain `sound/random/click.ogg`. Server runs skip all three client tasks.

Import the Gradle project with JDK 25 in IntelliJ IDEA. The default
**MITE Client** and **MITE Server** configurations delegate to Gradle.
Run `ideaSyncTask` to regenerate them, `vscode` for VS Code, or
`genEclipseRuns` for Eclipse. `genSources` uses Vineflower and
`genSourcesWithCfr` selects CFR. Refresh the Gradle project after generating
the sources JAR next to the named game JAR. The first invocation of each
decompiler needs network access unless its dependencies are already cached.

### Game assembly

The `minecraft` declaration selects the game version. For `MITE-196`, Loom
reads Mojang's 1.6.4 metadata and downloads only the vanilla client. It resolves
`org.moddedmite:mite-installer:1.6.4-R196@zip` through `miteInstaller` and
calls the bundled offline patcher. The result contains both client and server
classes in the official namespace. Fish Loom skips the vanilla library list,
including LWJGL 2 and its natives.

The cache entry is `$GRADLE_USER_HOME/caches/fabric-loom/MITE-196/minecraft-mite.jar`.
Loom verifies its SHA-256 even when reusing Gradle's configuration cache.
A valid game needs neither input again
unless dependencies are refreshed. Offline builds still need cached version
metadata and mappings. Rebuilding a damaged game offline requires both inputs.

Fish Loom registers Maven repositories for the installer, loader and mappings. Projects
using Loom's settings-level repository management should add these repositories
to `dependencyResolutionManagement.repositories` in `settings.gradle`.

```groovy
maven {
    url = 'https://maven.limingzxc.top/repository/maven-releases/'
    metadataSources { artifact() }
    content { includeModule 'org.moddedmite', 'mite-installer' }
}
maven {
    url = 'https://maven.limingzxc.top/repository/maven-public/'
    content {
        includeModule 'org.moddedmite', 'FishLoader'
        includeModule 'org.moddedmite', 'intermediary'
        includeModule 'org.moddedmite', 'yarn'
    }
}
exclusiveContent {
    forRepository { mavenCentral { name = 'MavenCentralLWJGL' } }
    filter { includeGroup 'org.lwjgl' }
}
```

Run `./gradlew :test --tests '*FishLoomPluginTest' --tests '*MiteGameVersionTest' --tests '*MiteMinecraftProviderTest' --tests '*FishLoaderProviderTest' --tests '*FishRuntimeLibrariesTest'`
to check plugin registration, input validation and game setup without a game download.

### Mapping and runtime integration tests

Run the Fish integration tasks explicitly with JDK 25.
The regular `test` task skips these suites. With sibling checkouts, prepare a
local FishLoader 4.0.0 publication including the `lwjgl3` classifier and publish
the two Tiny v2 mapping JARs to the local test repository.

```sh
(cd ../FishModLoader && sh gradlew -Dmaven.repo.local="$PWD/build/test-maven" publishToMavenLocal)
# Use JDK 21 for the mite-mappings build.
(cd ../mite-mappings && ./gradlew build publishAllPublicationsToTestRepository)
```

Override the defaults with `-PfishLoaderRepo=/path/to/test-maven`,
`-PfishMappingsRepo=/path/to/test-maven` and `-PfishMcpJar=/path/to/mcp.jar`
if needed. The mapping suite compares class names, members, descriptors and
access flags with `../FishModLoader/build/generated/mite/1.6.4-MITE.jar`.
It edits temporary copies of the Maven inputs to exercise cache invalidation
and error handling. See `build/reports/tests/verifyFishMappings/index.html`.

```sh
./gradlew :verifyFishRuntime :verifyFishMappings :verifyFishRemap
./gradlew --offline :verifyFishRuntime :verifyFishMappings :verifyFishRemap
./gradlew --offline :verifyFishAccessWidener :verifyFishMixin :verifyFishMetadata
```

The first run downloads the vanilla client, R196 installer, original Maven
release of FishLoader and runtime dependencies into a separate Gradle home
under `build/fish-runtime-test/gradle-home`. Keep the local inputs and this
cache for offline reruns. Running `clean` removes the cache.

The runtime suite assembles MITE-196, checks both remaps, compiles a Yarn consumer and
probes the client and server classpaths without starting the game. It resolves
native JARs for all six platforms and loads SDL3 on the host. It also checks
the original loader fallback, offline reuse and recovery from a corrupted game
JAR with Gradle's configuration cache enabled. See
`build/reports/tests/verifyFishRuntime/index.html` for the results.

The remapping suite builds a small API Mod, consumes its MCP JAR as a
dependency, then runs both Mods on named and MCP classpaths. Pass
`-PfishRicJar=/path/to/rustedironcore-1.6.2.1.jar` to also check the legacy
`fml.mod.json` and the mapped return type of `IRepairableMaterial.getRepairItem()`.
The resource suites check both widener formats, cache invalidation, Mixin
injection in Knot, AP refmap conversion, interface injection and nesting.
With `-PfishRicJar`, the Mixin suite also exercises RIC discovery in Knot.
Reports are under `build/reports/tests/<task>/index.html`.

### Launch integration tests

Run from the Fish Loom checkout with the same local inputs. The client test
opens a real SDL3 window and needs a graphical desktop. Both sides use
temporary projects. The server binds to loopback on a dynamic port, saves a
temporary world and stops after three ticks. The client visits the title
screen, joins a new single-player world and requests a normal shutdown.

```sh
./gradlew :verifyFishLaunch :verifyFishAssets :verifyFishIde :verifyFishSources
./gradlew :verifyFishServer :verifyFishClient
```

Pass `-PfishRicJar=/path/to/rustedironcore.jar` to load RustedIronCore in
both launch tests. Pass `-PfishAssetsDir=/path/to/assets/virtual/legacy`
to reuse local assets in the client test. After priming the cache, the
same tasks support `--offline`. Reports are in `build/reports/tests/<task>/`.

# Fabric Loom

A [Gradle](https://gradle.org/) plugin to setup a deobfuscated development environment for Minecraft mods. Primarily used in the Fabric toolchain.

* Has built in support for tiny mappings (Used by [Yarn](https://github.com/FabricMC/yarn))
* Utilises the Fernflower and CFR decompilers to generate source code with comments.
* Designed to support modern versions of Minecraft (Tested with 1.14.4 and upwards)
* Built in support for IntelliJ IDEA, Eclipse and Visual Studio Code to generate run configurations for Minecraft.
* Loom targets the latest version of Gradle 7 or newer 
* Supports Java 16 upwards

## Use Loom to develop mods

To get started developing your own mods please follow the guide on [Setting up a mod development environment](https://fabricmc.net/wiki/tutorial:setup).

## Debugging Loom (Only needed if you want to work on Loom itself)

_This guide assumes you are using IntelliJ IDEA, other IDE's have not been tested; your experience may vary._

1. Import as a Gradle project by opening the build.gradle
2. Create a Gradle run configuration to run the following tasks `build publishToMavenLocal -x test`. This will build Loom and publish to a local maven repo without running the test suite. You can run it now.
3. Prepare a project for using the local version of Loom:
   * A good starting point is to clone the [fabric-example-mod](https://github.com/FabricMC/fabric-example-mod) into your working directory
   * Add `mavenLocal()` to the repositories:
     * If you're using `id 'fabric-loom'` inside `plugins`, the correct `repositories` block is inside `pluginManagement` in settings.gradle
     * If you're using `apply plugin:` for Loom, the correct `repositories` block is inside `buildscript` in build.gradle
   * Change the loom version to `0.6.local`. For example `id 'fabric-loom' version '0.6.local'`
4. Create a Gradle run configuration:
   * Set the Gradle project path to the project you have just configured above
   * Set some tasks to run, such as `clean build` you can change these to suit your needs.
   * Add the run configuration you created earlier to the "Before Launch" section to rebuild loom each time you debug
5. You should now be able to run the configuration in debug mode, with working breakpoints.
