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

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.jar.JarFile;
import java.util.regex.Pattern;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.Strictness;
import org.gradle.api.GradleException;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.artifacts.component.ModuleComponentIdentifier;
import org.moddedmite.loom.FishRepositories;
import org.moddedmite.loom.api.FishLoaderRuntime;
import org.moddedmite.loom.configuration.minecraft.MiteGameVersion;

import net.fabricmc.loom.util.Check;
import net.fabricmc.loom.util.Checksum;

/** Reads loader artifacts without loading their classes or adding MCP bytecode to the mod classpath. */
public final class FishLoaderProvider {
	private static final String METADATA = "META-INF/fishloader/runtime.json";
	private static final String ORIGINAL_4_0_0 = "9c18ecfc38b681c804e44f980e2a6d2ad7af2c2304c49bf9b65391c7bd7d8ddb";
	private static final Gson GSON = new GsonBuilder().setStrictness(Strictness.STRICT).create();
	private static final Pattern COORDINATE = Pattern.compile("[a-zA-Z0-9_.-]+:[a-zA-Z0-9_.-]+:[a-zA-Z0-9_.-]+");
	private static final Set<String> PLATFORMS = Set.of("linux", "linux-arm64", "macos", "macos-arm64", "windows", "windows-arm64");

	private FishLoaderProvider() {
	}

	public static FishLoaderRuntime resolve(Configuration loader, String version, MiteGameVersion game, int javaVersion) {
		String name = loader.getAllDependencies().iterator().next().getName();
		var artifacts = FishRepositories.resolve("Cannot resolve org.moddedmite:" + name + ":" + version
				+ ". Check fishLoaderRepo for the main JAR and POM.", () -> loader.getIncoming().getArtifacts().getArtifacts());
		Check.require(artifacts.size() == 1, "Expected one FishLoader main JAR");
		var artifact = artifacts.iterator().next();
		var file = artifact.getFile();
		var id = artifact.getId().getComponentIdentifier();

		if (!(id instanceof ModuleComponentIdentifier module) || !"org.moddedmite".equals(module.getGroup())
				|| !name.equals(module.getModule()) || !version.equals(module.getVersion())) {
			throw new GradleException("Expected org.moddedmite:" + name + ":" + version + ", resolved " + id);
		}

		try (var jar = new JarFile(file); var input = openMetadata(jar, file, version)) {
			var runtime = GSON.fromJson(new InputStreamReader(input, StandardCharsets.UTF_8), FishLoaderRuntime.class);
			Check.require(runtime != null && runtime.schemaVersion() == 1, "Expected FishLoader runtime schema 1");
			Check.require(version.equals(runtime.loaderVersion()), "Expected loaderVersion " + version);
			Check.require(runtime.javaVersion() >= 25 && javaVersion >= runtime.javaVersion(), "Incompatible FishLoader javaVersion " + runtime.javaVersion());
			var target = runtime.game();
			Check.require(target != null && java.util.stream.Stream.concat(java.util.stream.Stream.of(target), runtime.compatibleGames().stream())
					.anyMatch(candidate -> game.matches(candidate.version()) && game.minecraftVersion().equals(candidate.minecraft())
							&& candidate.release() == game.release()), "Expected game " + game.id());
			Check.require(runtime.mappings() != null && "mcp".equals(runtime.mappings().namespace()), "Expected MCP mappings");
			Check.require(runtime.mainClass() != null && runtime.mainClass().client() != null && runtime.mainClass().server() != null,
					"Missing FishLoader client or server mainClass");
			requireEntry(jar, runtime.mappings().path());
			requireEntry(jar, runtime.accessWidener());
			requireEntry(jar, runtime.mainClass().client().replace('.', '/') + ".class");
			requireEntry(jar, runtime.mainClass().server().replace('.', '/') + ".class");
			requireEntry(jar, "net/xiaoyu233/fml/classloading/Lwjgl3Transformer.class");

			if (runtime.datagen() != null && runtime.datagen().version() == 2) {
				String publisher = runtime.datagen().publicationMain();
				Check.require(publisher != null && !publisher.isBlank(), "Missing datagen publicationMain");
				requireEntry(jar, publisher.replace('.', '/') + ".class");
				String entry = runtime.datagen().mainClass();
				Check.require(entry != null && !entry.isBlank(), "Missing datagen mainClass");
				requireEntry(jar, entry.replace('.', '/') + ".class");

				if (runtime.datagen().registrationMain() != null) {
					requireEntry(jar, runtime.datagen().registrationMain().replace('.', '/') + ".class");
				}
			}

			if (runtime.graphics() != null) {
				Check.require(new FishLoaderRuntime.Graphics("lwjgl3", "sdl3").equals(runtime.graphics()), "Fish Loom requires LWJGL 3 with SDL3");
			}

			if (runtime.capabilities() != null && runtime.capabilities().namedDevelopment()) {
				requireEntry(jar, "net/xiaoyu233/fml/mapping/RuntimeNamespace.class");
				requireEntry(jar, "net/xiaoyu233/fml/mapping/FishMappingResolver.class");
			}

			if (runtime.mixin() != null) {
				Check.require(runtime.mixin().group() != null && !runtime.mixin().group().isBlank()
						&& runtime.mixin().version() != null && !runtime.mixin().version().isBlank(), "Missing embedded Mixin group or version");
			}

			validateLibraries(runtime, name);
			return runtime;
		} catch (IOException | RuntimeException e) {
			throw new GradleException("Cannot read " + METADATA + " from " + file + ": " + e.getMessage(), e);
		}
	}

	private static InputStream openMetadata(JarFile jar, File file, String version) throws IOException {
		var metadata = jar.getJarEntry(METADATA);

		if (metadata != null) {
			return jar.getInputStream(metadata);
		}

		// Only the original Maven binary has been compared with the descriptor-producing build.
		if ("4.0.0".equals(version) && Checksum.of(file).sha256().matchesStr(ORIGINAL_4_0_0)) {
			return FishLoaderProvider.class.getResourceAsStream("/org/moddedmite/loom/fishloader-4.0.0.json");
		}

		throw new IOException("Missing " + METADATA + ". Use FishLoader 4.0.1 or newer with runtime metadata for named development.");
	}

	private static void validateLibraries(FishLoaderRuntime runtime, String name) {
		var graphics = runtime.lwjgl3();
		Check.require(graphics != null && ("org.moddedmite:" + name + ":" + runtime.loaderVersion() + ":lwjgl3").equals(graphics.compatibility()),
				"Expected the matching FishLoader LWJGL 3 compatibility classifier");
		var modules = new HashSet<String>();

		validateModules(runtime.libraries(), modules, false);
		validateModules(runtime.legacyLibraries(), modules, false);
		validateModules(runtime.bundledLibraries(), modules, false);
		validateModules(graphics.libraries(), modules, true);

		Check.require(modules.containsAll(Set.of("org.lwjgl:lwjgl", "org.lwjgl:lwjgl-sdl", "org.lwjgl:lwjgl-opengl", "org.lwjgl:lwjgl-openal")), "Incomplete LWJGL 3 / SDL3 libraries");
		Check.require(graphics.natives().keySet().equals(PLATFORMS), "Incomplete or unsupported LWJGL 3 native platforms");
		graphics.natives().forEach((platform, natives) -> {
			var expected = graphics.libraries().stream().map(library -> library + ":natives-" + platform).toList();
			Check.require(natives.size() == expected.size() && natives.containsAll(expected), "Invalid LWJGL 3 natives for " + platform);
		});
	}

	private static void validateModules(List<String> coordinates, Set<String> modules, boolean graphics) {
		for (String coordinate : coordinates) {
			Check.require(COORDINATE.matcher(coordinate).matches(), "Invalid runtime coordinate " + coordinate);
			String[] parts = coordinate.split(":");
			String module = parts[0] + ":" + parts[1];
			Check.require(modules.add(module), "Duplicate runtime module " + module);
			Check.require(!parts[2].startsWith("latest."), "Expected a fixed library version for " + module);
			Check.require(!parts[0].equals("org.lwjgl.lwjgl") && !parts[0].equals("net.java.jinput"), "Unsupported legacy input or graphics library " + coordinate);

			if (graphics) {
				Check.require(parts[0].equals("org.lwjgl") && parts[2].startsWith("3."), "Expected LWJGL 3 library " + coordinate);
			} else {
				Check.require(!parts[0].equals("org.lwjgl"), "Client library outside lwjgl3 " + coordinate);
			}
		}
	}

	/** Invoked lazily when a client actually needs the compatibility JAR. */
	public static File compatibilityJar(Configuration compatibility, FishLoaderRuntime runtime) {
		String version = runtime.loaderVersion();
		String expected = runtime.lwjgl3().compatibility();
		String name = expected.split(":")[1];
		String help = "Fish Loom clients require " + expected + ". Check fishLoaderRepo for " + name + "-" + version + "-lwjgl3.jar."
				+ ("4.0.0".equals(version) ? " For the original release, supply fishLwjgl3Compatibility files('path/to/FishLoader-4.0.0-lwjgl3.jar')." : "");
		var artifacts = FishRepositories.resolve(help, () -> compatibility.getIncoming().getArtifacts().getArtifacts());

		try {
			Check.require(artifacts.size() == 1, "Expected one LWJGL 3 compatibility JAR");
			var artifact = artifacts.iterator().next();

			// Local file overrides have no Maven identity. Validate their contents below.
			if (artifact.getId().getComponentIdentifier() instanceof ModuleComponentIdentifier module) {
				Check.require("org.moddedmite".equals(module.getGroup()) && name.equals(module.getModule())
						&& version.equals(module.getVersion()), "Resolved " + module);
			}

			var file = artifact.getFile();

			try (var jar = new JarFile(file)) {
				for (var type : List.of("opengl/Display", "opengl/DisplayMode", "opengl/GL11Compat", "opengl/PixelFormat",
						"input/Keyboard", "input/Mouse", "openal/AL", "util/glu/GLU", "LWJGLException", "Sys")) {
					requireEntry(jar, "org/lwjglx/" + type + ".class");
				}

				Check.require(jar.stream().noneMatch(entry -> entry.getName().endsWith(".class") && !entry.getName().startsWith("org/lwjglx/")),
						"Only org.lwjglx classes are allowed in the compatibility JAR");
			}

			return file;
		} catch (IOException | RuntimeException e) {
			throw new GradleException(help + " " + e.getMessage(), e);
		}
	}

	private static void requireEntry(JarFile jar, String path) {
		Check.require(path != null && !path.startsWith("/") && !path.contains("..") && !path.contains("\\")
				&& jar.getJarEntry(path) != null && !jar.getJarEntry(path).isDirectory(), "Missing or invalid JAR entry " + path);
	}
}
