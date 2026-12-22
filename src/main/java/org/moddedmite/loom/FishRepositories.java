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

import java.util.List;
import java.util.function.Supplier;

import org.gradle.api.InvalidUserDataException;
import org.gradle.api.Project;
import org.gradle.api.artifacts.ResolveException;
import org.slf4j.LoggerFactory;

import net.fabricmc.loom.LoomRepositoryPlugin;

/** Maven inputs for the game, kept separate from plugin discovery and mod dependencies. */
public final class FishRepositories {
	private static final String PUBLIC = "https://maven.limingzxc.top/repository/maven-public/";
	private static final String RELEASES = "https://maven.limingzxc.top/repository/maven-releases/";

	private FishRepositories() {
	}

	static void configure(Project project) {
		if (project.getPlugins().hasPlugin(LoomRepositoryPlugin.RepositoryManagementPlugin.class)) {
			return;
		}

		// Mojang's mirror lacks some ARM64 native classifiers.
		LoomRepositoryPlugin.forceLWJGLFromMavenCentral(project.getRepositories());
		register(project, "ModdedMITEFishLoader", "fishLoaderRepo", PUBLIC, List.of("fishloader", "FishLoader"), false);
		register(project, "ModdedMITEMappings", "fishMappingsRepo", PUBLIC, List.of("intermediary", "yarn", "mcp"), false);
		register(project, "ModdedMITEInstallers", "fishInstallerRepo", RELEASES, List.of("mite-installer"), true);
	}

	private static void register(Project project, String name, String property, String defaultUrl, List<String> modules, boolean artifactOnly) {
		var repositories = project.getRepositories();
		var override = project.getProviders().gradleProperty(property);
		String location = override.getOrElse(defaultUrl).strip();

		if (location.isEmpty()) {
			throw new InvalidUserDataException("Set " + property + " to a Maven repository directory or HTTPS URL, or remove the property.");
		}

		var repository = repositories.maven(repo -> {
			repo.setName(name);
			repo.setUrl(project.uri(location));
			repo.content(filter -> modules.forEach(module -> filter.includeModule("org.moddedmite", module)));

			if (artifactOnly) {
				repo.metadataSources(sources -> sources.artifact());
			}
		});

		// Keep existing builds with their own exclusive loader/mapping repositories working.
		// An explicit override must never fall back to another publication of the same version.
		if (override.isPresent() || artifactOnly) {
			repositories.exclusiveContent(content -> {
				content.forRepositories(repository);
				content.filter(filter -> modules.forEach(module -> filter.includeModule("org.moddedmite", module)));
			});
		}
	}

	public static <T> T resolve(String help, Supplier<T> resolver) {
		try {
			return resolver.get();
		} catch (ResolveException e) {
			// Gradle can display just the underlying resolution failure, dropping wrapper messages.
			LoggerFactory.getLogger(FishRepositories.class).error(help);
			throw e;
		}
	}
}
