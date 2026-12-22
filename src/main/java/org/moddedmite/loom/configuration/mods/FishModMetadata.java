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

package org.moddedmite.loom.configuration.mods;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.jar.Manifest;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.gradle.api.Project;
import org.gradle.api.tasks.SourceSet;
import org.jspecify.annotations.Nullable;
import org.moddedmite.loom.FishLoomGradlePlugin;
import org.moddedmite.loom.configuration.accesswidener.FishAccessWidener;
import org.objectweb.asm.commons.Remapper;

import net.fabricmc.loom.util.Constants;
import net.fabricmc.loom.util.FileSystemUtil;
import net.fabricmc.loom.util.ZipUtils;
import net.fabricmc.loom.util.fmj.FabricModJson;
import net.fabricmc.loom.util.fmj.FabricModJsonFactory;
import net.fabricmc.loom.util.fmj.FabricModJsonSource;
import net.fabricmc.loom.util.gradle.SourceSetHelper;

/** Select exactly one descriptor, in the same order as FishLoader's ModMetadataFiles. */
public record FishModMetadata(String file, JsonObject json) {
	public static final List<String> FILES = List.of("fish.mod.json", "fml.mod.json", FabricModJsonFactory.FABRIC_MOD_JSON);

	public static @Nullable File find(Project project, SourceSet... sets) {
		if (project.getPlugins().hasPlugin(FishLoomGradlePlugin.class)) {
			for (String name : FILES) {
				File file = SourceSetHelper.findFirstFileInResource(name, project, sets);

				if (file != null) {
					return file;
				}
			}

			return null;
		}

		return SourceSetHelper.findFirstFileInResource(FabricModJsonFactory.FABRIC_MOD_JSON, project, sets);
	}

	public static @Nullable String entry(Path jar, boolean fish) {
		if (fish) {
			for (String name : FILES) {
				if (ZipUtils.contains(jar, name)) {
					return name;
				}
			}

			return null;
		}

		return FabricModJsonFactory.isModJar(jar) ? FabricModJsonFactory.FABRIC_MOD_JSON : null;
	}

	public static @Nullable FishModMetadata read(FileSystemUtil.Delegate fs) throws IOException {
		for (String name : FILES) {
			var path = fs.getPath(name);

			if (Files.isRegularFile(path)) {
				try (var reader = Files.newBufferedReader(path)) {
					var json = JsonParser.parseReader(reader).getAsJsonObject();

					if (!json.has("id") || !json.has("version") || json.get("id").getAsString().isBlank() || json.get("version").getAsString().isBlank()) {
						throw new IOException("Missing id or version in " + name);
					}

					return new FishModMetadata(name, json);
				}
			}
		}

		return null;
	}

	public static Optional<FabricModJson> dependency(Path jar, boolean fish) {
		if (!fish) {
			return FabricModJsonFactory.createFromZipOptional(jar);
		}

		try (var fs = FileSystemUtil.getJarFileSystem(jar)) {
			var meta = read(fs);

			if (meta == null) {
				return Optional.empty();
			}

			var manifest = fs.getPath(Constants.Manifest.PATH);
			boolean named = false;

			if (Files.exists(manifest)) {
				try (var input = Files.newInputStream(manifest)) {
					named = "named".equals(new Manifest(input).getMainAttributes().getValue(Constants.Manifest.MAPPING_NAMESPACE));
				}
			}

			FabricModJsonSource source = !named && meta.json.has("accessWidener") && !meta.file.equals(FabricModJsonFactory.FABRIC_MOD_JSON)
					? new ProductionSource(jar, meta.json.get("accessWidener").getAsString()) : new FabricModJsonSource.ZipSource(jar);
			return Optional.of(FabricModJsonFactory.create(meta.json, source));
		} catch (IOException e) {
			throw new UncheckedIOException("Failed to read Fish metadata in " + jar, e);
		}
	}

	public static void remapInterfaces(Path jar, String file, Remapper remapper) throws IOException {
		ZipUtils.transformJson(JsonObject.class, jar, file, json -> {
			var custom = json.getAsJsonObject("custom");
			String key = "loom:injected_interfaces";

			if (custom != null && custom.has(key)) {
				var mapped = new JsonObject();

				for (var entry : custom.getAsJsonObject(key).entrySet()) {
					var values = new JsonArray();

					for (var iface : entry.getValue().getAsJsonArray()) {
						String signature = remapper.mapSignature("L" + iface.getAsString() + ";", true);
						values.add(signature.substring(1, signature.length() - 1));
					}

					mapped.add(remapper.mapType(entry.getKey()), values);
				}

				custom.add(key, mapped);
			}

			return json;
		});
	}

	public record ProductionSource(Path jar, String widener) implements FabricModJsonSource {
		@Override
		public byte[] read(String path) throws IOException {
			byte[] data = ZipUtils.unpack(jar, path);
			return path.equals(widener) ? FishAccessWidener.production(data) : data;
		}
	}
}
