# Fish Loom

Fish Loom supports MITE `195` and `196` on Minecraft 1.6.4. Use the same release for
Minecraft and intermediary, and append `+build.1` for the first MCP or Yarn build.
195 requires a loader declaring 195 support and resolves `mite-installer:195@zip`.
196 keeps the upstream `1.6.4-R196` installer. The default 195 run directories are
`run-195` and `run-server-195` to keep worlds and resource packs separate.

## Plugin development

Apply `fish-loom` on its own. It applies the remapping variant of Loom, keeps
`loom {}` available, selects a merged game JAR and uses `intermediary` for MCP
runtime names. The default Java toolchain is 25. Client runs require **LWJGL 3
with SDL3**. The extra libraries option does not enable LWJGL 2.

Fish Loom resolves the loader, reads its runtime descriptor and assembles the
game automatically. Use FishLoader 4.0.1 for both development modes. The original public 4.0.0 release cannot
launch in the named namespace.

```groovy
plugins {
    id 'fish-loom'
}

dependencies {
    minecraft 'org.moddedmite:minecraft:196'
    mappings 'org.moddedmite:mcp:196+build.1:v2'
    fishloader 'org.moddedmite:fishloader:4.0.1'
}
```

Declare one [mapping dependency](#mite-mappings). The example uses packaged MCP
names with MCP 8.11 comments and parameter names.

For local plugin discovery, add `pluginManagement { includeBuild('../fish-loom') }`
to the consuming project's `settings.gradle`. The `fishLoom.gameVersion` and
`fishLoom.loaderVersion` providers read the declared versions without resolving
the game or loader.

### Dependency repositories

Fish Loom registers the ModdedMITE public repository for FishLoader and both
mapping layers. It obtains the installer ZIP from ModdedMITE releases and
LWJGL 3 from Maven Central. A standard mod build only needs the three dependencies above. Declare a fixed FishLoader version without a classifier.
For FishLoader 4.0.1 and newer, Fish Loom adds the matching `:lwjgl3` bridge,
LWJGL Java bindings and Paulscode SoundSystem to `compileOnly`. Native
libraries stay on the client runtime. Server-only projects can set
`fishLoom.clientCompileLibraries = false` to compile without client artifacts.

To override the published toolchain, prepare the [local repositories](#mapping-and-runtime-integration-tests)
and set these properties in the mod's `gradle.properties`.

```properties
fishLoaderRepo=../FishModLoader/build/test-maven-lowercase
fishMappingsRepo=../mite-mappings/build/test-maven
```

Each property accepts a directory relative to the consuming project, an
absolute path, a file URI or an HTTPS Maven URL. Use `-P` for a one-off override.
`fishLoaderRepo` supplies the main and client JARs together. `fishMappingsRepo`
supplies intermediary and the selected MCP or Yarn artifact. The optional `fishInstallerRepo` selects
a Maven repository containing the installer ZIP. Overrides are exclusive to
their modules, so missing artifacts fail the build. Remove a property to use
the default source again. Plugin resolution in `settings.gradle` is separate.

These properties apply to project repositories. Builds that manage repositories
centrally through the Loom settings plugin must configure the corresponding
repositories in settings, as shown below.

### Test the published plugin locally

Fish Loom uses its own Maven version (`org.moddedmite:fish-loom:1.0.4`).
The plugin marker is `fish-loom:fish-loom.gradle.plugin:1.0.4`. The upstream
Fabric Loom version stays separate so that the static Mixin compatibility
check still accepts mods built with the previous `1.20.local` fork.

Run `./gradlew stageFishPublication` in this checkout with JDK 25. The task
publishes to `build/test-maven/`, validates the POMs, Gradle module metadata
and JARs, then writes the five files and `SHA256SUMS` to `build/fish-publication/`.
No game files or sibling projects are needed for staging. The patcher is
embedded. Only the Fish plugin marker is published. Pushes run checks, and
manually dispatched CI runs also save the staged files as a workflow artifact.
Pushes and branch builds never publish to the remote Maven repository.

To consume the staged plugin, replace the composite build in `settings.gradle`
with the following configuration. Keep the local Loader and mappings
repositories in the consuming project's build until those releases are available.

```groovy
pluginManagement {
    repositories {
        maven { url = uri('../fish-loom/build/fish-publication') }
        maven { url = 'https://maven.fabricmc.net/' }
        mavenCentral()
        gradlePluginPortal()
    }
    plugins { id 'fish-loom' version '1.0.4' }
}
```

Run `./gradlew verifyFishPublication` with the same Loader and mappings inputs
as the runtime tests. A separate Gradle project resolves the staged marker
without a composite build or TestKit plugin injection. It assembles MITE 196,
compiles a Yarn consumer, probes both classpaths, remaps the mod and repeats
the build offline. It also tests packaged MCP on both 195 and 196.

### Publish the MITE 196 toolchain

Run the [Fish Loom release workflow](.github/workflows/release.yml) on a
branch to build, test and rehearse a local deployment. Remote publication is
available only on a manually selected tag matching `v` plus the Fish Loom
version in `gradle.properties`. The tag must point to a commit merged into
`dev/1.20`. Configure the GitHub environment `maven-release` with
`MAVEN_USERNAME` and `MAVEN_PASSWORD`. Use an approval rule for deployments
and disable release overwrites on the repository server.

| Order | Repository | Tag | Verification |
| --- | --- | --- | --- |
| 1 | [mite-mappings](https://github.com/FishMITE/mite-mappings) | `196+build.1` | Intermediary and MCP for 195 and 196, plus Yarn for 196 |
| 2 | [FishLoader](https://github.com/FishMITE/FishLoader) | `v4.0.1` | Main and LWJGL 3 JARs, both sources and POM |
| 3 | Fish Loom | `v1.0.4` | Implementation, sources, POM, Gradle metadata and plugin marker |
| 4 | [fish-example-mod](https://github.com/FishMITE/fish-example-mod) | Main branch | Build with public Maven defaults, then verify a clean offline rebuild |

Use the manual workflow in each of the first three repositories. Wait for the
first two publications to appear through `maven-public` before running the
Fish Loom tag workflow. Its Gradle TestKit consumer builds against these
releases and the locally deployed plugin. Only the candidate from that run
is eligible for publication. The deployment job checks the tag and manifest,
publishes the implementation, reads back all four files, then publishes and
checks the marker POM. A retry skips identical modules and may finish a
missing marker after a complete implementation. Conflicting or partial
modules and orphan markers stop publication.

To rehearse locally with Python 3 and Maven 3.9, use the same directory for
all three file repositories. From this checkout, after staging each project,
run the following commands with JDK 25.

```sh
repo="$PWD/build/rehearsal"
for file in intermediary/{195/intermediary-195,196/intermediary-196}{.pom,-v2.jar} \
            mcp/{195+build.1/mcp-195+build.1,196+build.1/mcp-196+build.1}{.pom,-v2.jar} \
            yarn/196+build.1/yarn-196+build.1{.pom,-v2.jar}; do
    curl -fsS --create-dirs "https://maven.limingzxc.top/repository/maven-public/org/moddedmite/$file" -o "$repo/org/moddedmite/$file"
done
(cd ../FishModLoader && python3 -B .github/scripts/publish.py 4.0.1 --local-repository "$repo")
./gradlew stageFishPublication
python3 -B .github/scripts/test_publication.py 1.0.4
python3 -B .github/scripts/publish.py 1.0.4 --local-repository "$repo"
./gradlew verifyFishPublication -PfishPluginRepo="$repo" -PfishLoaderRepo="$repo" -PfishMappingsRepo="$repo"
(cd ../fish-example-mod && ./gradlew build verifyExampleRuntime -Ploom_version=1.0.4 -PfishLoomRepo="$repo" -PfishLoaderRepo="$repo" -PfishMappingsRepo="$repo")
```

### MITE mappings

Use `196` for new projects. Existing `MITE-196` projects can retain the old
game ID together with their matching mapping coordinates. Both formats share
the same release number, with separate game caches. The release and Minecraft
version in the loader descriptor must still match.

Declare exactly one mapping dependency. For 195, replace 196 in both the game and
mapping coordinates. The example mod uses the first option.

| Development names | Gradle dependency | Client accessor |
| --- | --- | --- |
| Packaged MCP | `mappings 'org.moddedmite:mcp:196+build.1:v2'` | `net.minecraft.client.Minecraft.getMinecraft()` |
| Yarn | `mappings 'org.moddedmite:yarn:196+build.1:v2'` | `net.minecraft.client.MinecraftClient.getInstance()` |
| Flat MCP | `mappings 'org.moddedmite:intermediary:196:v2'` | `net.minecraft.Minecraft.getMinecraft()` |

For a custom mapping, use `mappings files('mappings/custom.tiny')`, a local
mapping JAR or a Maven dependency from a configured repository. JARs must
contain `mappings/mappings.tiny`. Supported Tiny v2 columns are
`intermediary → named`, `official → intermediary` and
`official → intermediary → named`. Include all game classes. An intermediary
column must agree with the selected game's runtime names. Raw Tiny files have
no version manifest, so select the matching release yourself.

Use the selected names in Java, Mixins and access wideners. Keep the access
widener header `accessWidener v2 named`. After switching mappings, update source
references and run `./gradlew genSources` before refreshing the IDE. The published
mod JAR uses intermediary names in every mode.

Loom merges `official → intermediary` with `intermediary → named`. Fish Loom
checks the game version, namespaces, class correspondence and shared member
names against FishLoader's MCP mappings. The named game uses Tiny Remapper's
package access repair for classes moved by the development mapping. The official and MCP game
JARs retain their original access flags.

Each mode has a separate cache key based on its mapping inputs. Replacing a local artifact
at the same coordinate selects a fresh set of mapped JARs. Loom checks the
merged Tiny file and its JAR on configuration cache reuse and can regenerate
them offline while the original inputs remain available.

### FishLoader resolution

Use `fishloader 'org.moddedmite:fishloader:4.0.1'` with the local lowercase build.
The original public release still uses `fishLoader 'org.moddedmite:FishLoader:4.0.1'`.
Both configuration names are supported. Declare the loader once. For custom
tasks, read `configurations.fishloader` to include either declaration. The module
name must match the Maven publication, including the case of the client bridge.
Keep both publications in separate directories on case-insensitive filesystems.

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

### Developing against FishLoader and other Mods

Fish Loom creates a private `fishLoaderNamed` copy after mapping the game.
Loom's loader dependency classpath includes this copy for compilation and
development runs. The original MCP JAR remains an input for remapping.
The loader's own Mixin classes and access widener use the selected development names in this copy.
Bundled dependencies, services, multi-release classes and other resources
are copied unchanged. The cache under `196/fish-loader/` uses the original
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

FishLoader 4.0.1 advertises named launch support in its runtime descriptor.
Fish Loom uses that declaration for launch configuration and records the
loader and embedded Mixin versions in the Mod manifest. The original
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

Use the selected development names in source and an `accessWidener v2 named` header. Loom finds
the local widener automatically, applies the loader rules and the local
rules to the development game, and includes only transitive rules from
compile/runtime dependencies. Run `validateAccessWidener` to check members.
`remapJar` also validates the declared file.

Fish Loom reads `capabilities.intermediaryAccessWidener` from the loader.
FishLoader 4.0.1 selects the standard `intermediary` header automatically.
The original 4.0.0 release and older descriptors default to the legacy
`named` header. Both production formats contain MCP names. To build a Mod
for an older loader, set `fishLoom.legacyAccessWidenerHeader = true` and
check that the Mod only uses APIs provided by that loader.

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
dependencies for each entry. For older descriptors that omit FastUtil, Fish Loom
adds it.unimi.dsi:fastutil:8.5.12 to both client and server runtimes. Set `fishLoom.useLegacyLibraries = true` to add the six
optional compatibility libraries. Libraries bundled in the loader stay out of
the external dependency list.

For legacy mod sources, set `fishLoom.legacyLwjglCompile = true` to compile
against LWJGL 2.9.3 and lwjgl_util. The client still runs on LWJGL 3 and needs
a matching FishLoader and bridge with third-party mod transformation support.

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

In 1.0.3, run `./gradlew tasks --group fish` to list the unified tasks.
Use `downloadAssets` in place of `prepareFishAssets` in existing scripts.

The first client run downloads the Mojang legacy assets and installs
`MITE Resource Pack 1.6.4.zip` from the MITE 196 installer. To prepare these
before going offline, run `downloadAssets prepareFishResourcePack`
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

The public installer still uses `1.6.4-R196`. To use numeric coordinates locally,
run `sh gradlew stageMiteInstaller` in FishLoader and pass
`-PfishInstallerRepo=../FishModLoader/build/installer-maven`. This copies the
verified original ZIP unchanged.

The `minecraft` declaration selects the game version. For `196` with a local installer override, Loom
reads Mojang's 1.6.4 metadata and downloads only the vanilla client. It resolves
`org.moddedmite:mite-installer:196@zip` through `miteInstaller` and
calls the bundled offline patcher. The result contains both client and server
classes in the official namespace. Fish Loom skips the vanilla library list,
including LWJGL 2 and its natives.

The cache entry is `$GRADLE_USER_HOME/caches/fabric-loom/196/minecraft-mite.jar`.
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
        includeModule 'org.moddedmite', 'fishloader'
        includeModule 'org.moddedmite', 'FishLoader'
        includeModule 'org.moddedmite', 'intermediary'
        includeModule 'org.moddedmite', 'mcp'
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
local FishLoader 4.0.1 publication including the `lwjgl3` classifier and publish
the two Tiny v2 mapping JARs to the local test repository.

```sh
(cd ../FishModLoader && sh gradlew -Dmaven.repo.local="$PWD/build/test-maven-lowercase" publishToMavenLocal)
# Use JDK 21 for the mite-mappings build.
(cd ../mite-mappings && ./gradlew build publishAllPublicationsToTestRepository)
```

Override the defaults with `-PfishLoaderRepo=/path/to/test-maven-lowercase`,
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

The first run downloads the vanilla client, MITE 196 installer, original Maven
release of FishLoader and runtime dependencies into a separate Gradle home
under `build/fish-runtime-test/gradle-home`. Keep the local inputs and this
cache for offline reruns. Running `clean` removes the cache.

The runtime suite assembles MITE 196, checks both remaps, compiles a Yarn consumer and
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
