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

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

import org.gradle.api.InvalidUserDataException;
import org.gradle.api.Project;
import org.gradle.api.artifacts.Dependency;
import org.gradle.api.artifacts.ExternalModuleDependency;
import org.moddedmite.loom.FishLoomGradlePlugin;
import org.moddedmite.loom.api.FishLoaderRuntime;
import org.moddedmite.loom.api.FishLoomExtension;

import net.fabricmc.loom.LoomGradleExtension;

/** Installs locked FishLoader libraries and keeps graphics off the shared game classpath. */
public final class FishRuntimeLibraries {
	private FishRuntimeLibraries() {
	}

	public static void configure(Project project, FishLoaderRuntime runtime) {
		var configurations = project.getConfigurations();
		var graphics = runtime.lwjgl3();
		var properties = project.getProviders();
		var platform = properties.systemProperty("os.name").zip(properties.systemProperty("os.arch"), FishRuntimeLibraries::nativePlatform);

		configurations.named(FishLoomGradlePlugin.RUNTIME_LIBRARIES, config -> {
			config.exclude(Map.of("group", "org.lwjgl"));
			config.getDependencies().addAll(modules(project, runtime.libraries()));
			// Older FishLoader descriptors omit FastUtil, which legacy mods expect at runtime.
			if (runtime.libraries().stream().noneMatch(module -> module.startsWith("it.unimi.dsi:fastutil:"))
					&& runtime.bundledLibraries().stream().noneMatch(module -> module.startsWith("it.unimi.dsi:fastutil:"))) {
				config.getDependencies().addAll(modules(project, List.of("it.unimi.dsi:fastutil:8.5.12")));
			}
		});
		configurations.named(FishLoomGradlePlugin.LEGACY_LIBRARIES, config ->
				config.getDependencies().addAll(modules(project, runtime.legacyLibraries())));
		var lwjgl = configurations.named(FishLoomGradlePlugin.LWJGL3, config -> {
			config.getDependencies().addAll(modules(project, graphics.libraries()));

			if (runtime.vulkan() != null) {
				var bundled = runtime.bundledLibraries().stream()
						.map(coord -> coord.substring(0, coord.lastIndexOf(':')))
						.collect(Collectors.toUnmodifiableSet());
				var extra = runtime.vulkan().libraries().stream()
						.filter(coord -> !bundled.contains(coord.substring(0, coord.lastIndexOf(':'))))
						.toList();
				config.getDependencies().addAllLater(platform.map(key -> {
					var vkNatives = runtime.vulkan().natives().get(key);
					return vkNatives != null && !vkNatives.isEmpty() ? modules(project, extra) : List.of();
				}));
			}
		});
		var natives = configurations.named(FishLoomGradlePlugin.LWJGL3_NATIVES, config -> {
			config.getDependencies().addAllLater(platform.map(key -> modules(project, graphics.natives().get(key))));

			if (runtime.vulkan() != null) {
				config.getDependencies().addAllLater(platform.map(key -> {
					var vkNatives = runtime.vulkan().natives().get(key);
					return vkNatives != null && !vkNatives.isEmpty() ? modules(project, vkNatives) : List.of();
				}));
			}
		});

		// Reuse the validated bridge and Java bindings without adding natives to compilation.
		var extension = project.getExtensions().getByType(FishLoomExtension.class);
		boolean legacyCompile = extension.getLegacyLwjglCompile().get();

		if (legacyCompile || extension.getClientCompileLibraries().get()) {
			configurations.named("compileOnly", config -> {
				if (legacyCompile) {
					config.getDependencies().addAll(modules(project, List.of("org.lwjgl.lwjgl:lwjgl:2.9.3", "org.lwjgl.lwjgl:lwjgl_util:2.9.3")));
				} else {
					config.getDependencies().add(project.getDependencies().create(project.files(lwjgl)));
				}

				config.getDependencies().addAll(modules(project, runtime.libraries().stream()
						.filter(coordinate -> coordinate.startsWith("com.paulscode:soundsystem:")).toList()));
			});
		}

		// Loom combines the standard client and server library configurations for merged games.
		for (var run : LoomGradleExtension.get(project).getRuns()) {
			if ("client".equalsIgnoreCase(run.getRuntimeEnvironment().getOrNull())) {
				run.task(task -> task.classpath(lwjgl, natives));
				run.getJvmArguments().addAll("--enable-native-access=ALL-UNNAMED", "--sun-misc-unsafe-memory-access=allow");

				run.getJvmArguments().addAll(platform.map(key -> key.startsWith("macos")
						? List.of("-XstartOnFirstThread", "-Djava.awt.headless=true") : List.<String>of()));
			}
		}
	}

	private static List<Dependency> modules(Project project, List<String> coordinates) {
		return coordinates.stream().<Dependency>map(coordinate -> {
			var dependency = (ExternalModuleDependency) project.getDependencies().create(coordinate);
			// runtimeClasspath is transitive even when its parent configuration is not.
			dependency.setTransitive(false);
			String version = dependency.getVersion();
			dependency.version(constraint -> constraint.strictly(version));
			return dependency;
		}).toList();
	}

	public static String nativePlatform(String osName, String architecture) {
		String os = osName.toLowerCase(Locale.ROOT);
		String platform;

		if (os.startsWith("windows")) {
			platform = "windows";
		} else if (os.startsWith("mac") || os.equals("darwin")) {
			platform = "macos";
		} else if (os.equals("linux")) {
			platform = "linux";
		} else {
			throw new InvalidUserDataException("Unsupported FishLoader client operating system: " + osName);
		}

		return switch (architecture.toLowerCase(Locale.ROOT)) {
		case "amd64", "x86_64", "x64" -> platform;
		case "aarch64", "arm64" -> platform + "-arm64";
		default -> throw new InvalidUserDataException("Unsupported FishLoader client architecture: " + architecture + ". Use an x86-64 or ARM64 JVM.");
		};
	}
}
