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

package org.moddedmite.loom.api;

import javax.inject.Inject;

import org.gradle.api.Action;
import org.gradle.api.InvalidUserDataException;
import org.gradle.api.Project;
import org.gradle.api.artifacts.ExternalModuleDependency;
import org.gradle.api.plugins.JavaPluginExtension;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.moddedmite.loom.FishLoomGradlePlugin;
import org.moddedmite.loom.configuration.loader.FishLoaderProvider;
import org.moddedmite.loom.configuration.minecraft.MiteGameVersion;

import net.fabricmc.loom.util.Constants;

/** MITE-specific settings alongside the standard Loom extension. */
public abstract class FishLoomExtension {
	private final Project project;
	private final Provider<MiteGameVersion> gameVersion;
	private final Provider<String> loaderVersion;
	private final Property<FishLoaderRuntime> runtime;

	@Inject
	public FishLoomExtension(Project project) {
		this.project = project;
		gameVersion = declaredVersion(project, Constants.Configurations.MINECRAFT, "minecraft").map(MiteGameVersion::parse);
		loaderVersion = declaredVersion(project, FishLoomGradlePlugin.FISH_LOADER, "fishloader");
		runtime = project.getObjects().property(FishLoaderRuntime.class);
		runtime.set(project.provider(() -> FishLoaderProvider.resolve(
				project.getConfigurations().getByName(FishLoomGradlePlugin.FISH_LOADER), loaderVersion.get(), gameVersion.get(),
				project.getExtensions().getByType(JavaPluginExtension.class).getToolchain().getLanguageVersion().get().asInt())));
		runtime.finalizeValueOnRead();
		getLegacyAccessWidenerHeader().convention(runtime.map(loader ->
				loader.capabilities() == null || !loader.capabilities().intermediaryAccessWidener()));
		getLegacyLwjglCompile().convention(false).finalizeValueOnRead();
		getClientCompileLibraries().convention(loaderVersion.map(version -> !"4.0.0".equals(version))).finalizeValueOnRead();
		getUseLegacyLibraries().convention(false).finalizeValueOnRead();
	}

	public void gameTests(String modId) {
		FishGameTests.configure(project, modId);
	}

	public void dataGeneration(Action<? super FishDataGenerationSettings> action) {
		var settings = project.getObjects().newInstance(FishDataGenerationSettings.class);
		action.execute(settings);
		FishDataGeneration.configure(project, this, settings);
	}

	public Provider<MiteGameVersion> getGameVersion() {
		return gameVersion;
	}

	/** The version declared by the build script, before dependency resolution. */
	public Provider<String> getLoaderVersion() {
		return loaderVersion;
	}

	/** Validated loader metadata shared by game setup, remapping and client runs. */
	public Provider<FishLoaderRuntime> getRuntime() {
		return runtime;
	}

	/** Include the client Java APIs when compiling mods. The original 4.0.0 lacks the bridge. */
	public abstract Property<Boolean> getClientCompileLibraries();

	/** Compile old mod sources against LWJGL 2 without loading it at runtime. */
	public abstract Property<Boolean> getLegacyLwjglCompile();

	/** Extra compatibility libraries from runtime.json. The client always uses LWJGL 3. */
	public abstract Property<Boolean> getUseLegacyLibraries();

	/** Released 4.0.0 reads MCP rules only when their header says named. */
	public abstract Property<Boolean> getLegacyAccessWidenerHeader();

	private static Provider<String> declaredVersion(Project project, String configuration, String module) {
		return project.provider(() -> {
			var dependencies = project.getConfigurations().getByName(configuration).getAllDependencies();
			boolean loader = FishLoomGradlePlugin.FISH_LOADER.equals(configuration);

			if (dependencies.size() != 1 || !(dependencies.iterator().next() instanceof ExternalModuleDependency dependency)
					|| !"org.moddedmite".equals(dependency.getGroup())
					|| !(module.equals(dependency.getName()) || loader && "FishLoader".equals(dependency.getName()))
					|| dependency.getVersion() == null || dependency.getVersion().isBlank()) {
				throw new InvalidUserDataException("Declare exactly one " + configuration + " dependency on org.moddedmite:" + module + ":<version>"
						+ (loader ? " or org.moddedmite:FishLoader:<version>" : ""));
			}

			if (!dependency.getArtifacts().isEmpty()) {
				throw new InvalidUserDataException("Declare " + configuration + " without a classifier or extension. Fish Loom selects the artifacts automatically.");
			}

			String version = dependency.getVersion();

			if (version.startsWith("latest.") || !version.matches("[a-zA-Z0-9_.-]+")) {
				throw new InvalidUserDataException("Use a fixed " + module + " version instead of " + version);
			}

			return version;
		});
	}
}
