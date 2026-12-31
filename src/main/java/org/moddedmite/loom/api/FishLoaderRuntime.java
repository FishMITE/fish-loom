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

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Immutable schema 1 descriptor from the resolved FishLoader JAR. */
public record FishLoaderRuntime(int schemaVersion, String loaderVersion, int javaVersion, Game game,
		Mappings mappings, String accessWidener, MainClass mainClass, List<String> libraries,
		List<String> bundledLibraries, List<String> legacyLibraries, Lwjgl3 lwjgl3,
		Capabilities capabilities, Graphics graphics, Mixin mixin, List<Game> compatibleGames, Datagen datagen, Vulkan vulkan) {
	public FishLoaderRuntime {
		compatibleGames = compatibleGames == null ? List.of() : List.copyOf(compatibleGames);
		libraries = List.copyOf(libraries);
		bundledLibraries = List.copyOf(bundledLibraries);
		legacyLibraries = List.copyOf(legacyLibraries);
	}

	/** Optional additions to schema 1. Older descriptors have no capability declarations. */
	public record Capabilities(boolean namedDevelopment, boolean intermediaryAccessWidener, boolean headlessServer) {
	}

	public record Datagen(int version, String mainClass, String registrationMain, String publicationMain) {
	}

	public record Graphics(String backend, String windowSystem) {
	}

	public record Mixin(String group, String version) {
	}

	public record Game(String version, String minecraft, int release) {
	}

	public record Mappings(String path, String namespace) {
	}

	public record MainClass(String client, String server) {
	}

	public record Lwjgl3(String compatibility, List<String> libraries, Map<String, List<String>> natives) {
		public Lwjgl3 {
			libraries = List.copyOf(libraries);
			natives = natives.entrySet().stream().collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, entry -> List.copyOf(entry.getValue())));
		}
	}

	public record Vulkan(List<String> libraries, Map<String, List<String>> natives) {
		public Vulkan {
			libraries = List.copyOf(libraries);
			natives = natives.entrySet().stream().collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, entry -> List.copyOf(entry.getValue())));
		}
	}
}
