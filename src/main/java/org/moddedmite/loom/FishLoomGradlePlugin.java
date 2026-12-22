/*
 * This file is part of fabric-loom, licensed under the MIT License (MIT).
 *
 * Copyright (c) 2026 FabricMC
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */

package org.moddedmite.loom;

import java.util.Map;

import org.gradle.api.InvalidUserDataException;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.plugins.JavaPluginExtension;
import org.gradle.jvm.toolchain.JavaLanguageVersion;
import org.moddedmite.loom.api.FishLoomExtension;
import org.moddedmite.loom.configuration.launch.FishLaunchConfiguration;
import org.moddedmite.loom.configuration.loader.FishLoaderProvider;
import org.moddedmite.loom.configuration.loader.FishRuntimeLibraries;
import org.moddedmite.loom.configuration.mappings.MiteIntermediaryMappingsProvider;
import org.moddedmite.loom.configuration.mappings.MiteMappings;
import org.moddedmite.loom.configuration.minecraft.MiteGameVersion;
import org.moddedmite.loom.task.PrepareFishRuntimeTask;

import net.fabricmc.loom.LoomGradleExtension;
import net.fabricmc.loom.LoomRemapGradlePlugin;
import net.fabricmc.loom.LoomRepositoryPlugin;
import net.fabricmc.loom.api.mappings.layered.MappingsNamespace;
import net.fabricmc.loom.build.nesting.NestableJarGenerationTask;
import net.fabricmc.loom.configuration.DependencyInfo;
import net.fabricmc.loom.configuration.LoomConfigurations;
import net.fabricmc.loom.configuration.providers.minecraft.MinecraftJarConfiguration;
import net.fabricmc.loom.task.RemapJarTask;
import net.fabricmc.loom.util.Constants;

/** Configures the remapping variant of Loom for FishLoader mod development. */
public class FishLoomGradlePlugin implements Plugin<Project> {
	public static final String FISH_LOADER = "fishLoader";
	public static final String FISH_LOADER_NAMED = "fishLoaderNamed";
	public static final String INSTALLER = "miteInstaller";
	public static final String INTERMEDIARY = "miteIntermediary";
	public static final String RUNTIME_LIBRARIES = "fishRuntimeLibraries";
	public static final String LEGACY_LIBRARIES = "fishLegacyLibraries";
	public static final String LWJGL3 = "fishLwjgl3";
	public static final String LWJGL3_COMPATIBILITY = "fishLwjgl3Compatibility";
	public static final String LWJGL3_NATIVES = "fishLwjgl3Natives";

	@Override
	public void apply(Project project) {
		project.getPluginManager().apply(LoomRemapGradlePlugin.NAME);
		var loom = LoomGradleExtension.get(project);

		if (loom.disableObfuscation() || loom.dontRemapOutputs()) {
			throw new InvalidUserDataException("fish-loom requires remapping. Remove the no-remap plugin and disableObfuscation or dontRemap flags.");
		}

		var fish = project.getExtensions().create("fishLoom", FishLoomExtension.class, project);
		loom.getMinecraftJarConfiguration().set(MinecraftJarConfiguration.MERGED);
		loom.getMinecraftJarConfiguration().finalizeValue();
		loom.getUseIntermediateMappings().set(true);
		loom.getUseIntermediateMappings().finalizeValue();
		loom.getProductionNamespace().set(MappingsNamespace.INTERMEDIARY.toString());
		loom.getProductionNamespace().finalizeValue();
		loom.getRuns().configureEach(run -> {
			run.getSystemProperties().put("fabric.development", "true");
			run.getSystemProperties().put("fish.runtimeNamespace", "named");
			run.getSystemProperties().putAll(run.getRuntimeEnvironment()
					.map(side -> "client".equalsIgnoreCase(side) ? Map.of("fish.lwjgl3", "true") : Map.<String, String>of()));
		});
		project.getExtensions().getByType(JavaPluginExtension.class).getToolchain().getLanguageVersion().convention(JavaLanguageVersion.of(25));

		var configurations = project.getConfigurations();
		// The original loader and installer are inputs, never dependencies of the published mod.
		configurations.register(FISH_LOADER, FishLoomGradlePlugin::configureInput);
		var namedLoader = configurations.register(FISH_LOADER_NAMED, FishLoomGradlePlugin::configureInput);
		configurations.named(Constants.Configurations.LOADER_DEPENDENCIES, config -> config.extendsFrom(namedLoader.get()));
		var intermediary = configurations.register(INTERMEDIARY, config -> {
			configureInput(config);
			config.getDependencies().addLater(fish.getGameVersion().map(game -> project.getDependencies().create("org.moddedmite:intermediary:" + game.id() + ":v2")));
		});
		loom.setIntermediateMappingsProvider(MiteIntermediaryMappingsProvider.class, provider -> {
			provider.getArchive().set(project.getLayout().file(intermediary.map(config -> {
				String expected = "org.moddedmite:intermediary:" + fish.getGameVersion().get().id();
				var dependency = DependencyInfo.create(project, config.getName());

				if (!expected.equals(dependency.getDepString())) {
					throw new InvalidUserDataException("Expected " + expected + ":v2");
				}

				return dependency.resolveFile().orElseThrow(() -> new InvalidUserDataException("Cannot resolve " + expected + ":v2"));
			})));
			provider.getArchive().disallowChanges();
		});
		configurations.register(INSTALLER, config -> {
			configureInput(config);
			config.defaultDependencies(deps -> {
				var game = fish.getGameVersion().get();
				deps.add(project.getDependencies().create("org.moddedmite:mite-installer:" + game.installerVersion() + "@zip"));
			});
		});

		if (!project.getPlugins().hasPlugin(LoomRepositoryPlugin.RepositoryManagementPlugin.class)) {
			var repositories = project.getRepositories();
			// Mojang's mirror lacks some ARM64 native classifiers.
			LoomRepositoryPlugin.forceLWJGLFromMavenCentral(repositories);
			repositories.maven(repo -> {
				repo.setName("ModdedMITEFishLoader");
				repo.setUrl("https://maven.limingzxc.top/repository/maven-public/");
				repo.content(content -> {
					content.includeModule("org.moddedmite", "FishLoader");
					content.includeModule("org.moddedmite", "intermediary");
					content.includeModule("org.moddedmite", "yarn");
				});
			});
			var installers = repositories.maven(repo -> {
				repo.setName("ModdedMITEInstallers");
				repo.setUrl("https://maven.limingzxc.top/repository/maven-releases/");
				repo.metadataSources(sources -> sources.artifact());
			});
			repositories.exclusiveContent(content -> {
				content.forRepositories(installers);
				content.filter(filter -> filter.includeModule("org.moddedmite", "mite-installer"));
			});
		}

		configurations.register(RUNTIME_LIBRARIES, FishLoomGradlePlugin::configureLibrary);
		configurations.register(LEGACY_LIBRARIES, FishLoomGradlePlugin::configureLibrary);
		var compatibility = configurations.register(LWJGL3_COMPATIBILITY, config -> {
			configureInput(config);
			config.defaultDependencies(deps -> deps.add(project.getDependencies().create(fish.getRuntime().get().lwjgl3().compatibility())));
		});
		configurations.register(LWJGL3, config -> {
			configureLibrary(config);
			var bridge = project.files(compatibility.map(FishLoaderProvider::compatibilityJar));
			config.getDependencies().add(project.getDependencies().create(bridge));
		});
		configurations.register(LWJGL3_NATIVES, FishLoomGradlePlugin::configureLibrary);

		// Keep client graphics and natives out of the shared server runtime.
		configurations.named(Constants.Configurations.MINECRAFT_RUNTIME_LIBRARIES, config -> config.extendsFrom(configurations.getByName(RUNTIME_LIBRARIES)));
		project.getTasks().withType(NestableJarGenerationTask.class).configureEach(task -> task.getFish().set(true));
		project.getTasks().withType(RemapJarTask.class).configureEach(task -> {
			task.getFish().set(true);
			task.getLegacyAccessWidenerHeader().set(project.getExtensions().getByType(FishLoomExtension.class).getLegacyAccessWidenerHeader());
		});

		FishLaunchConfiguration.defaults(project, fish);
		registerPrepareTask(project, true);
		registerPrepareTask(project, false);
	}

	private static void registerPrepareTask(Project project, boolean client) {
		var side = client ? "Client" : "Server";
		var configurations = project.getConfigurations();
		var loom = LoomGradleExtension.get(project);
		project.getTasks().register("prepareFish" + side + "Runtime", PrepareFishRuntimeTask.class, task -> {
			task.setGroup("Fish Loom");
			task.setDescription("Prepare the FishLoader " + side + " runtime for offline development.");
			task.getArtifacts().from(configurations.named(FISH_LOADER), configurations.named(FISH_LOADER_NAMED), configurations.named(RUNTIME_LIBRARIES),
					configurations.named(Constants.Configurations.LOOM_DEVELOPMENT_DEPENDENCIES),
					configurations.named(Constants.Configurations.MAPPINGS_FINAL),
					loom.getMinecraftJars(MappingsNamespace.OFFICIAL), loom.getMinecraftJars(MappingsNamespace.INTERMEDIARY),
					loom.getMinecraftJars(MappingsNamespace.NAMED));

			if (client) {
				task.getArtifacts().from(configurations.named(LWJGL3), configurations.named(LWJGL3_NATIVES));
			}

			task.getReport().set(project.getLayout().getBuildDirectory().file("reports/fish-loom/" + task.getName() + ".sha256"));
		});
	}

	/** Resolve the main loader before entering Loom's game cache lock. Client artifacts stay lazy. */
	public static MiteGameVersion setup(Project project) {
		var game = prepare(project);
		MiteMappings.checkYarn(project.getConfigurations().getByName(Constants.Configurations.MAPPINGS), game.id());
		var runtime = project.getExtensions().getByType(FishLoomExtension.class).getRuntime().get();
		FishRuntimeLibraries.configure(project, runtime);
		FishLaunchConfiguration.configure(project, runtime);
		return game;
	}

	/** Run inside Loom's setup callback so invalid inputs stop setup before taking a cache lock. */
	public static MiteGameVersion prepare(Project project) {
		var fish = project.getExtensions().getByType(FishLoomExtension.class);
		var game = fish.getGameVersion().get();
		fish.getLoaderVersion().get();
		var javaVersion = project.getExtensions().getByType(JavaPluginExtension.class).getToolchain().getLanguageVersion().get();

		if (javaVersion.asInt() < 25) {
			throw new InvalidUserDataException("FishLoader requires a Java 25 or newer toolchain.");
		}

		for (var run : LoomGradleExtension.get(project).getRuns()) {
			var properties = run.getSystemProperties().get();

			if (!"true".equals(properties.get("fabric.development")) || !"named".equals(properties.get("fish.runtimeNamespace"))) {
				throw new InvalidUserDataException("Fish Loom requires fabric.development=true and fish.runtimeNamespace=named for " + run.getName());
			}

			if ("client".equalsIgnoreCase(run.getRuntimeEnvironment().getOrNull())
					&& !"true".equals(run.getSystemProperties().get().get("fish.lwjgl3"))) {
				throw new InvalidUserDataException("Fish Loom requires LWJGL 3 with SDL3. Keep fish.lwjgl3 enabled for " + run.getName() + ".");
			}
		}

		if (fish.getUseLegacyLibraries().get()) {
			var configurations = project.getConfigurations();
			configurations.named(RUNTIME_LIBRARIES, config -> config.extendsFrom(configurations.getByName(LEGACY_LIBRARIES)));
		}

		return game;
	}

	private static void configureInput(Configuration configuration) {
		LoomConfigurations.Role.RESOLVABLE.apply(configuration);
		configuration.setTransitive(false);
	}

	private static void configureLibrary(Configuration configuration) {
		configureInput(configuration);
		configuration.exclude(Map.of("group", "org.lwjgl.lwjgl"));
		configuration.exclude(Map.of("group", "net.java.jinput"));
	}
}
