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

import org.gradle.api.InvalidUserDataException;
import org.gradle.api.Project;
import org.gradle.api.file.DuplicatesStrategy;
import org.gradle.api.plugins.JavaPluginExtension;
import org.gradle.api.tasks.JavaExec;
import org.gradle.language.jvm.tasks.ProcessResources;
import org.moddedmite.loom.FishLoomGradlePlugin;

final class FishDataGeneration {
	private FishDataGeneration() {
	}

	static void configure(Project project, FishLoomExtension fish, FishDataGenerationSettings settings) {
		var sources = project.getExtensions().getByType(JavaPluginExtension.class).getSourceSets();
		var main = sources.getByName("main");
		var data = sources.create("datagen");
		var configs = project.getConfigurations();
		var shared = project.files(main.getOutput().getClassesDirs(),
				configs.named(FishLoomGradlePlugin.FISH_LOADER_NAMED), configs.named(FishLoomGradlePlugin.RUNTIME_LIBRARIES));
		data.setCompileClasspath(data.getCompileClasspath().plus(shared));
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

			if (info == null || info.version() != 1 || info.mainClass() == null || info.mainClass().isBlank()) {
				throw new InvalidUserDataException("FishLoader " + runtime.loaderVersion() + " requires datagen protocol 1 for runData");
			}

			return info.mainClass();
		});
		tasks.named(data.getCompileJavaTaskName(), task -> task.getInputs().property("dataMain", entry));
		var target = props.gradleProperty("dataOutput").map(project::file).orElse(output.map(dir -> dir.getAsFile()));

		for (String name : new String[]{"checkGeneratedResources", "runServerData", "runClientData", "runData"}) {
			tasks.register(name, JavaExec.class, task -> {
				task.setGroup("datagen");
				task.getMainClass().set(entry);
				task.setClasspath(data.getRuntimeClasspath());
				task.systemProperty("java.awt.headless", "true");
				task.args(switch (name) {
				case "runServerData" -> "--server";
				case "runClientData" -> "--client";
				default -> "--all";
				}, "--output", target.get().getAbsolutePath());

				for (File root : existing) {
					task.args("--existing", root.getAbsolutePath());
				}

				if (mod.isPresent()) {
					task.args("--mod", mod.get());
				}

				if (name.equals("checkGeneratedResources")) {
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
}
