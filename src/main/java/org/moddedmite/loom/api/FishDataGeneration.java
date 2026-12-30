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

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;

import org.gradle.api.GradleException;
import org.gradle.api.InvalidUserDataException;
import org.gradle.api.Project;
import org.gradle.api.file.DuplicatesStrategy;
import org.gradle.api.plugins.JavaPluginExtension;
import org.gradle.api.tasks.JavaExec;
import org.gradle.api.tasks.SourceSet;
import org.gradle.language.jvm.tasks.ProcessResources;
import org.moddedmite.loom.FishLoomGradlePlugin;

import net.fabricmc.loom.LoomGradleExtension;
import net.fabricmc.loom.api.mappings.layered.MappingsNamespace;

final class FishDataGeneration {
	private FishDataGeneration() {
	}

	static void configure(Project project, FishLoomExtension fish, FishDataGenerationSettings settings) {
		var sources = project.getExtensions().getByType(JavaPluginExtension.class).getSourceSets();
		var main = sources.getByName("main");
		configureRegistration(project, fish, settings, main);
		var data = sources.create("datagen");
		var configs = project.getConfigurations();
		var shared = project.files(main.getOutput().getClassesDirs(),
				configs.named(FishLoomGradlePlugin.FISH_LOADER_NAMED), configs.named(FishLoomGradlePlugin.RUNTIME_LIBRARIES));
		data.setCompileClasspath(data.getCompileClasspath().plus(shared).plus(main.getCompileClasspath()));
		data.setRuntimeClasspath(data.getRuntimeClasspath().plus(shared));
		var props = project.getProviders();
		var output = project.getLayout().getBuildDirectory().dir("generated/datagen");
		var existing = project.files("src/main/resources", settings.getExistingResources());

		if (props.gradleProperty("dataExisting").isPresent()) {
			existing.from(props.gradleProperty("dataExisting"));
		}

		var mod = props.gradleProperty("dataMod").orElse(settings.getModId());
		var tasks = project.getTasks();
		var entry = fish.getRuntime().map(runtime -> {
			var info = runtime.datagen();

			if (info == null || info.version() != 3 || info.mainClass() == null || info.mainClass().isBlank()) {
				throw new InvalidUserDataException("FishLoader " + runtime.loaderVersion() + " requires datagen protocol 3 for runData");
			}

			if (info.publicationMain() == null || info.publicationMain().isBlank()) {
				throw new InvalidUserDataException("Missing datagen publicationMain");
			}

			return info;
		});
		tasks.named(data.getCompileJavaTaskName(), task -> task.getInputs().property("dataMain", entry.map(FishLoaderRuntime.Datagen::mainClass)));
		var target = props.gradleProperty("dataOutput").map(project::file).orElse(output.map(dir -> dir.getAsFile()));
		var workers = project.getLayout().getBuildDirectory().dir("datagen-workers").get();
		var workRoot = workers.getAsFile().toPath().toAbsolutePath().normalize();
		var destination = target.get().toPath().toAbsolutePath().normalize();

		if (destination.startsWith(workRoot) || workRoot.startsWith(destination)) {
			throw new InvalidUserDataException("Datagen output overlaps worker directories: " + destination);
		}

		for (String group : new String[]{"Main", "Check"}) {
			for (String side : new String[]{"Server", "Client"}) {
				var flag = side.equals("Server") ? "server" : "client";
				var work = workers.dir(group + "/" + flag);
				tasks.register("generate" + group + side + "Data", JavaExec.class, task -> {
					task.getMainClass().set(entry.map(FishLoaderRuntime.Datagen::mainClass));
					task.classpath(data.getRuntimeClasspath());
					configureWorker(project, fish, main, task, side.equals("Client"));
					task.setWorkingDir(work.getAsFile());
					task.args("--" + flag, "--output", work.dir("resources").getAsFile().getAbsolutePath());

					for (File root : existing) {
						task.args("--existing", root.getAbsolutePath());
					}

					if (mod.isPresent()) {
						task.args("--mod", mod.get());
					}

					if (group.equals("Check")) {
						task.args("--validate");
					}
				});
			}
		}

		for (String name : new String[]{"checkGeneratedResources", "runServerData", "runClientData", "runData"}) {
			tasks.register(name, JavaExec.class, task -> {
				task.setGroup("datagen");
				task.getMainClass().set(entry.map(FishLoaderRuntime.Datagen::publicationMain));
				task.setClasspath(data.getRuntimeClasspath());
				task.args("--output", destination.toString());
				boolean check = name.equals("checkGeneratedResources");
				String group = check ? "Check" : "Main";

				if (!name.equals("runClientData")) {
					task.dependsOn("generate" + group + "ServerData");
					task.args("--server", workers.dir(group + "/server/resources").getAsFile().getAbsolutePath());
				}

				if (!name.equals("runServerData")) {
					task.dependsOn("generate" + group + "ClientData");
					task.args("--client", workers.dir(group + "/client/resources").getAsFile().getAbsolutePath());
				}

				if (mod.isPresent()) {
					task.args("--mod", mod.get());
				}

				if (check) {
					task.args("--validate");
				} else {
					task.mustRunAfter("checkGeneratedResources");
				}
			});
		}

		tasks.named("runData", task -> task.mustRunAfter("runServerData", "runClientData"));
		tasks.named("runClientData", task -> task.mustRunAfter("runServerData"));
		boolean partial = props.gradleProperty("dataOutput").isPresent() || props.gradleProperty("dataMod").isPresent();
		tasks.named(main.getProcessResourcesTaskName(), ProcessResources.class, task -> {
			if (partial) {
				task.doFirst(ignored -> {
					throw new InvalidUserDataException("Run dataOutput/dataMod overrides separately from processResources");
				});
				return;
			}

			task.dependsOn("runData");
			task.from(output, spec -> {
				spec.include("data/**", "assets/**");
				spec.setDuplicatesStrategy(DuplicatesStrategy.FAIL);
			});
		});
	}

	// Load the mod from compiled classes and raw resources. processResources already depends on runData.
	private static void configureWorker(Project project, FishLoomExtension fish, SourceSet main, JavaExec task, boolean client) {
		var configs = project.getConfigurations();
		var game = LoomGradleExtension.get(project).getMinecraftJars(MappingsNamespace.NAMED);
		var mod = project.files(main.getOutput().getClassesDirs(), "src/main/resources");
		var runtime = configs.named(main.getRuntimeClasspathConfigurationName());
		task.classpath(mod, runtime, game);
		task.systemProperty("fabric.development", "true");
		task.systemProperty("fish.runtimeNamespace", "named");
		task.systemProperty("java.awt.headless", "true");

		if (client) {
			task.classpath(configs.named(FishLoomGradlePlugin.LWJGL3), configs.named(FishLoomGradlePlugin.LWJGL3_NATIVES));
			task.systemProperty("fish.lwjgl3", "true");
		}

		var release = fish.getGameVersion().map(version -> Integer.toString(version.release()));
		task.doFirst(t -> {
			task.getWorkingDir().mkdirs();
			task.systemProperty("fish.gameRelease", release.get());
			task.systemProperty("minecraft.path", game.getSingleFile().getAbsolutePath());
			task.systemProperty("fabric.classPathGroups", mod.getAsPath());
		});
	}

	private static void configureRegistration(Project project, FishLoomExtension fish, FishDataGenerationSettings settings, SourceSet main) {
		var tasks = project.getTasks();
		var root = project.getLayout().getBuildDirectory().dir("data-registration");
		var launcher = fish.getRuntime().map(metadata -> {
			var info = metadata.datagen();

			if (info == null || info.registrationMain() == null || info.registrationMain().isBlank()) {
				throw new InvalidUserDataException("FishLoader " + metadata.loaderVersion() + " does not provide a data registration check");
			}

			return info.registrationMain();
		});

		for (String side : new String[]{"server", "client"}) {
			boolean client = side.equals("client");
			tasks.register(client ? "checkClientDataRegistration" : "checkServerDataRegistration", JavaExec.class, task -> {
				task.setGroup("verification");
				task.getMainClass().set(launcher);
				configureWorker(project, fish, main, task, client);
				task.setWorkingDir(root.get().dir(side).getAsFile());
				task.args(side);

				if (settings.getModId().isPresent()) {
					task.args(settings.getModId().get());
				}
			});
		}

		tasks.register("checkDataRegistration", task -> {
			task.setGroup("verification");
			task.dependsOn("checkServerDataRegistration", "checkClientDataRegistration");
			task.doLast(t -> {
				var dir = root.get().getAsFile().toPath();

				try {
					long mismatch = Files.mismatch(dir.resolve("server/registration.txt"), dir.resolve("client/registration.txt"));

					if (mismatch != -1) {
						throw new GradleException("Different item or block registrations at byte " + mismatch + " in " + dir);
					}
				} catch (IOException e) {
					throw new UncheckedIOException(e);
				}
			});
		});
	}
}
