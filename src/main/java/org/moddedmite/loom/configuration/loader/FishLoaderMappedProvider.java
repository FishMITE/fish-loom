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

package org.moddedmite.loom.configuration.loader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Objects;

import org.moddedmite.loom.FishLoomGradlePlugin;
import org.moddedmite.loom.api.FishLoomExtension;
import org.moddedmite.loom.configuration.mappings.MiteMappingFingerprint;

import net.fabricmc.loom.api.mappings.layered.MappingsNamespace;
import net.fabricmc.loom.configuration.ConfigContext;
import net.fabricmc.loom.configuration.providers.minecraft.MinecraftCacheLocks;
import net.fabricmc.loom.util.Checksum;
import net.fabricmc.tinyremapper.TinyRemapper;

/** Supply the named loader to Loom's development classpaths, independently of Mod dependencies. */
public final class FishLoaderMappedProvider {
	private FishLoaderMappedProvider() {
	}

	public static void setup(ConfigContext context) throws IOException {
		var project = context.project();
		var loom = context.extension();
		var mappings = loom.getMappingConfiguration();
		String version = project.getExtensions().getByType(FishLoomExtension.class).getLoaderVersion().get();
		Path loader = project.getConfigurations().getByName(FishLoomGradlePlugin.FISH_LOADER).getSingleFile().toPath();
		Path game = loom.getMinecraftJars(MappingsNamespace.INTERMEDIARY).getSingleFile().toPath();
		String tools = Objects.toString(TinyRemapper.class.getPackage().getImplementationVersion(), "unknown");
		// The MCP archive can have different ZIP timestamps after an identical game rebuild.
		Path official = loom.getMinecraftJars(MappingsNamespace.OFFICIAL).getSingleFile().toPath();
		String inputs = MiteMappingFingerprint.of(project, loader, mappings.tinyMappings, official);
		String key = Checksum.of("loader-v2:" + tools + ":" + inputs).sha256().hex(32);
		Path dir = loom.getMinecraftProvider().workingDir().toPath().resolve("fish-loader").resolve(version).resolve(key);
		Path output = dir.resolve(loader.getFileName().toString().replaceFirst("[.]jar$", "-named.jar"));
		Path marker = dir.resolve("loader.sha256");

		synchronized (MinecraftCacheLocks.getCacheLock(dir)) {
			if (loom.refreshDeps() || !Files.isRegularFile(output) || !Files.isRegularFile(marker)
					|| !MiteMappingFingerprint.of(project, output).equals(Files.readString(marker))) {
				Files.createDirectories(dir);
				Path temp = Files.createTempFile(dir, "remap-", ".jar");

				try {
					project.getLogger().lifecycle(":remapping FishLoader {} to named", version);
					var tree = mappings.getMappingsService(project, context.serviceFactory()).getMappingTree();
					FishLoaderRemapper.remap(loader, game, tree, project.getExtensions().getByType(FishLoomExtension.class).getRuntime().get().accessWidener(), temp);
					Files.move(temp, output, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
					Files.writeString(marker, MiteMappingFingerprint.of(project, output));
				} finally {
					Files.deleteIfExists(temp);
				}
			}
		}

		project.getDependencies().add(FishLoomGradlePlugin.FISH_LOADER_NAMED, project.files(output));
	}
}
