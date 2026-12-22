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

package org.moddedmite.loom.configuration.minecraft;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.gradle.api.JavaVersion;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.ValueSource;
import org.gradle.api.provider.ValueSourceParameters;
import org.moddedmite.loom.FishLoomGradlePlugin;
import org.moddedmite.loom.FishRepositories;
import org.moddedmite.patcher.MitePatcher;

import net.fabricmc.loom.configuration.ConfigContext;
import net.fabricmc.loom.configuration.providers.minecraft.MergedMinecraftProvider;
import net.fabricmc.loom.configuration.providers.minecraft.MinecraftCacheLocks;
import net.fabricmc.loom.configuration.providers.minecraft.MinecraftMetadataProvider;
import net.fabricmc.loom.configuration.providers.minecraft.MinecraftVersionMeta;

/** Supplies a single official MITE JAR to Loom's merged mapping and decompilation pipeline. */
public final class MiteMinecraftProvider extends MergedMinecraftProvider {
	private final MiteGameVersion game;

	public MiteMinecraftProvider(MinecraftMetadataProvider metadata, ConfigContext context, MiteGameVersion game) {
		super(metadata, context);
		this.game = game;

		if (!game.minecraftVersion().equals(metadata.getVersionMeta().id()) || !metadata.getVersionMeta().hasClient()) {
			throw new IllegalArgumentException(game.id() + " requires Minecraft " + game.minecraftVersion() + " client metadata");
		}
	}

	@Override
	public String minecraftVersion() {
		return game.id();
	}

	@Override
	public MinecraftVersionMeta getVersionInfo() {
		// Preserve the original downloads and assets, but never schedule vanilla LWJGL 2 natives.
		return super.getVersionInfo().withLibraries(List.of());
	}

	@Override
	public void provideLibraries() {
		// FishLoader supplies the runtime libraries independently of the vanilla manifest.
	}

	@Override
	protected boolean provideServer() {
		return false;
	}

	@Override
	public Path getMergedJar() {
		return path("minecraft-mite.jar");
	}

	@Override
	public File getMinecraftClientJar() {
		return getMergedJar().toFile();
	}

	@Override
	public void provide() throws Exception {
		provideJars();
	}

	@Override
	public void provideJars(JavaVersion javaVersion) throws Exception {
		final Path output = getMergedJar();

		synchronized (MinecraftCacheLocks.getCacheLock(workingDir().toPath())) {
			if (!refreshDeps() && Files.isRegularFile(output)) {
				try {
					verifyCache(output);
					return;
				} catch (IOException e) {
					getProject().getLogger().warn("Rebuilding invalid {} cache entry: {}", game.id(), e.getMessage());
				}
			}

			// Only download the vanilla client. The installer already adds the dedicated server classes.
			super.provideJars(javaVersion);
			final Path client = super.getMinecraftClientJar().toPath();
			final var installers = getProject().getConfigurations().getByName(FishLoomGradlePlugin.INSTALLER);
			final String installerVersion = game.installerVersion(getProject().getProviders().gradleProperty("fishInstallerRepo").isPresent());
			final Path installer = FishRepositories.resolve("Cannot resolve org.moddedmite:mite-installer:" + installerVersion
					+ "@zip. Check fishInstallerRepo for the MITE installer ZIP.", installers::getSingleFile).toPath();
			getProject().getLogger().lifecycle(":assembling {}", game.id());
			MitePatcher.patch(client, installer, output, game.release());

			if (getExtension().isConfigurationCacheActive()) {
				verifyCache(output);
			}
		}
	}

	private void verifyCache(Path output) throws IOException {
		var error = getProject().getProviders().of(GameVerification.class, spec -> {
			spec.getParameters().getJar().fileValue(output.toFile());
			spec.getParameters().getRelease().set(game.release());
		}).get();

		if (!error.isEmpty()) {
			throw new IOException(error);
		}
	}

	/** Gradle treats files under its user cache as immutable. Recheck the game on configuration cache reuse. */
	public abstract static class GameVerification implements ValueSource<String, GameVerification.Parameters> {
		public interface Parameters extends ValueSourceParameters {
			RegularFileProperty getJar();
			org.gradle.api.provider.Property<Integer> getRelease();
		}

		@Override
		public String obtain() {
			try {
				MitePatcher.verify(getParameters().getJar().get().getAsFile().toPath(), getParameters().getRelease().get());
				return "";
			} catch (IOException e) {
				return e.toString();
			}
		}
	}
}
