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
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import com.google.gson.JsonObject;

import net.fabricmc.loom.configuration.mods.dependency.refmap.MixinReferenceRemapperImpl;
import net.fabricmc.loom.configuration.mods.dependency.refmap.MixinRefmapInlinerApplyVisitorProvider;
import net.fabricmc.loom.util.ZipUtils;
import net.fabricmc.loom.util.fmj.FabricModJsonFactory;
import net.fabricmc.loom.util.fmj.mixin.MixinRefmap;
import net.fabricmc.tinyremapper.InputTag;
import net.fabricmc.tinyremapper.TinyRemapper;

public final class FishMixinRefmaps {
	private FishMixinRefmaps() {
	}

	// Resolve AP references to MCP before the static Mixin extension maps MCP to Yarn.
	// Keep each reference map scoped to its own input, including mods with identical class names.
	public static List<String> inline(TinyRemapper.Builder builder, Path jar, Predicate<InputTag> filter) throws IOException {
		String file = FishModMetadata.entry(jar, true);

		if (file == null || file.equals(FabricModJsonFactory.FABRIC_MOD_JSON)) {
			return List.of();
		}

		var mod = FishModMetadata.dependency(jar, true).orElseThrow();
		var configs = new ArrayList<String>();
		var maps = new ArrayList<MixinRefmap>();

		for (String config : mod.getMixinConfigurations()) {
			var json = ZipUtils.unpackGson(jar, config, JsonObject.class);

			if (json.has("refmap")) {
				String refmap = json.get("refmap").getAsString();
				maps.add(MixinRefmap.fromMod(refmap, mod.getSource()));
				configs.add(config);
			}
		}

		if (!maps.isEmpty()) {
			var references = MixinReferenceRemapperImpl.createFromRefmaps("named", "intermediary", maps.stream().distinct());
			builder.extension(new MixinRefmapInlinerApplyVisitorProvider(references, filter));
		}

		return configs;
	}

	public static void detach(Path jar, List<String> configs) throws IOException {
		for (String config : configs) {
			ZipUtils.transformJson(JsonObject.class, jar, config, json -> {
				json.remove("refmap");
				return json;
			});
		}
	}
}
