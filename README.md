# Fish Loom

Fish Loom is a Gradle plugin for developing [FishLoader](https://github.com/MinecraftIsTooEasy/FishModLoader) mods for MITE R195 and R196 on Minecraft 1.6.4. Built on [Fabric Loom](https://github.com/FabricMC/fabric-loom), it assembles the game, applies mappings, and sets up client and dedicated server runs.

## Quick start

Use **JDK 25** and start with [Fish Example Mod](https://github.com/MinecraftIsTooEasy/fish-example-mod), or add Fish Loom to an existing Gradle project.

Configure plugin repositories in `settings.gradle`.

```groovy
pluginManagement {
    repositories {
        maven {
            url = 'https://maven.limingzxc.top/repository/maven-public/'
            content {
                includeModule 'fish-loom', 'fish-loom.gradle.plugin'
                includeModule 'org.moddedmite', 'fish-loom'
            }
        }
        maven { url = 'https://maven.fabricmc.net/' }
        mavenCentral()
        gradlePluginPortal()
    }
}
```

Apply the plugin and select your game version, mappings, and loader in `build.gradle`.

```groovy
plugins {
    id 'fish-loom' version '1.1.0'
}

dependencies {
    minecraft 'org.moddedmite:minecraft:196'
    fishloader 'org.moddedmite:fishloader:4.0.1'

    // fish4 mcp-mapping
    mappings "org.moddedmite:intermediary:196:v2"

    // fish3 mcp-mapping
    //mappings "org.moddedmite:intermediary:196:v2"
    // yarn mapping
    //mappings "org.moddedmite:yarn:196+build.1:v2"
}
```

For **R195**, change the Minecraft version to `195` and the MCP version to `195+build.1`. Fish Loom keeps R195 worlds in separate `run-195/` and `run-server-195/` directories.

## Develop a mod

Run these commands from your mod project. The first run requires an internet connection.

| Command | Purpose |
| --- | --- |
| `./gradlew genSources` | Generate mapped game sources for your IDE |
| `./gradlew runClient` | Launch the MITE client with LWJGL 3 and SDL3 |
| `./gradlew runServer` | Launch a dedicated server |
| `./gradlew build` | Build the remapped mod JAR in `build/libs/` |

## Generate mod resources

With a loader that declares datagen protocol 3, enable the separate source set in the mod build:

```groovy
fishLoom {
    dataGeneration {
        modId = 'example'
    }
}
```

Implement `org.moddedmite.fishloader.builtin.highway.game.datagen.DataEntrypoint` in `src/datagen/java`. Under `src/datagen/resources/META-INF/services/`, create a file named after the fully qualified interface containing the implementation class name.

Run `./gradlew checkDataRegistration` with a loader that declares `datagen.registrationMain` to compare item IDs, block IDs and item forms in separate client and server JVMs. It uses compiled main classes and raw `src/main/resources` without generating packs. Set `modId` to the ID declared in your mod descriptor.

Run `./gradlew runData` for both sides, or use `runServerData` and `runClientData` separately. Each side loads the compiled mod, raw main resources and runtime dependencies through Knot before gathering data. Register custom conditions in the mod registration event. Each side runs in a separate JVM under `build/datagen-workers`. The publish task combines identical files and rejects conflicting bytes. Run `checkGeneratedResources` separately to regenerate in isolated directories and compare without changing the published files. The build generates and includes only `data/` and `assets/` from `build/generated/datagen`. Use `-PdataMod` or `-PdataOutput` for standalone runs, and `-PdataExisting` for another resource root.

## Develop Fish Loom

To test a local checkout, add `includeBuild('../fish-loom')` inside the mod project's `pluginManagement` block and omit the version from `id 'fish-loom'`. Adjust the path if the two projects are in different parent directories.

## License

[MIT](LICENSE)
