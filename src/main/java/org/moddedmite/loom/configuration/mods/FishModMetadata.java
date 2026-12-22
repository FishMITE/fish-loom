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

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;

import com.google.gson.JsonParser;
import org.jspecify.annotations.Nullable;

import net.fabricmc.loom.util.FileSystemUtil;

/** FishLoader selects the first matching metadata file. Loom handles the fabric.mod.json fallback. */
public record FishModMetadata(String file, String id, String version) {
	public static @Nullable FishModMetadata read(FileSystemUtil.Delegate fs) throws IOException {
		for (String name : List.of("fish.mod.json", "fml.mod.json")) {
			var path = fs.getPath(name);

			if (Files.isRegularFile(path)) {
				try (var reader = Files.newBufferedReader(path)) {
					var json = JsonParser.parseReader(reader).getAsJsonObject();

					if (!json.has("id") || !json.has("version") || json.get("id").getAsString().isBlank() || json.get("version").getAsString().isBlank()) {
						throw new IOException("Missing id or version in " + name);
					}

					return new FishModMetadata(name, json.get("id").getAsString(), json.get("version").getAsString());
				}
			}
		}

		return null;
	}
}
