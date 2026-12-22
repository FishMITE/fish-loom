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

package org.moddedmite.loom.configuration.launch;

import java.io.File;
import java.util.HashMap;
import java.util.List;

import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.tasks.TaskProvider;
import org.moddedmite.loom.FishLoomGradlePlugin;
import org.moddedmite.loom.api.FishLoaderRuntime;
import org.moddedmite.loom.api.FishLoomExtension;
import org.moddedmite.loom.task.PrepareFishResourcePackTask;

import net.fabricmc.loom.LoomGradleExtension;
import net.fabricmc.loom.api.RunConfiguration;
import net.fabricmc.loom.task.DownloadAssetsTask;

public final class FishLaunchConfiguration {
	private FishLaunchConfiguration() {
	}

	public static void defaults(Project project, FishLoomExtension fish) {
		var loom = LoomGradleExtension.get(project);
		loom.getRuns().configureEach(run -> {
			run.getMainClass().convention(run.getRuntimeEnvironment().zip(fish.getRuntime(), (side, runtime) ->
					"client".equalsIgnoreCase(side) ? runtime.mainClass().client() : runtime.mainClass().server()));
			run.getDisplayName().convention("MITE " + Character.toUpperCase(run.getName().charAt(0)) + run.getName().substring(1));

			if ("server".equals(run.getName()) || "client".equals(run.getName())) {
				String base = "server".equals(run.getName()) ? "run-server" : "run";
				var root = project.getLayout().getProjectDirectory();
				run.getRunDirectory().set(fish.getGameVersion().map(game ->
						root.dir(game.release() == 196 ? base : base + "-" + game.release())));
			}

			run.task(task -> task.getMicrosoftAuthenticationEnabled().set(false));
		});
	}

	public static void configure(Project project, FishLoaderRuntime runtime) {
		var loom = LoomGradleExtension.get(project);

		if (loom.getMods().isEmpty()) {
			loom.getMods().create(project.getName(), mod -> mod.sourceSet("main"));
		}

		var tasks = project.getTasks();
		var assets = tasks.register("prepareFishAssets", task -> {
			task.setGroup("Fish Loom");
			task.dependsOn("downloadAssets");
		});
		tasks.named(name -> name.equals("configureClientLaunch")).configureEach(task -> task.dependsOn(assets));
		var local = project.getProviders().gradleProperty("legacyAssetsDir").map(project::file);

		if (local.isPresent()) {
			var directory = local.get();
			tasks.withType(DownloadAssetsTask.class).configureEach(task -> task.onlyIf("Using local legacy assets", ignored -> false));
			assets.configure(task -> task.doLast(ignored -> {
				if (!new File(directory, "sound/random/click.ogg").isFile()) {
					throw new GradleException("Expected 1.6.4 sound/random/click.ogg under legacyAssetsDir: " + directory);
				}
			}));
		}

		var packs = new HashMap<File, TaskProvider<PrepareFishResourcePackTask>>();

		for (var run : loom.getRuns()) {
			if ("client".equalsIgnoreCase(run.getRuntimeEnvironment().getOrNull())) {
				File dir = run.getRunDirectory().getAsFile().get();
				var pack = packs.computeIfAbsent(dir, key -> {
					String suffix = "client".equals(run.getName()) ? "" : "For" + Character.toUpperCase(run.getName().charAt(0)) + run.getName().substring(1);
					return tasks.register("prepareFishResourcePack" + suffix, PrepareFishResourcePackTask.class, task -> {
						task.setGroup("Fish Loom");
						task.getInstaller().from(project.getConfigurations().named(FishLoomGradlePlugin.INSTALLER));
						task.getDirectory().fileValue(new File(key, "resourcepacks"));
					});
				});
				run.task(task -> task.dependsOn(pack));

				if (!run.getPreferGradleTask().get()) {
					tasks.named(name -> name.equals("ideaSyncTask")).configureEach(task -> task.dependsOn(pack));
				}

				tasks.named(name -> name.equals("vscode") || name.equals("genEclipseRuns")).configureEach(task -> task.dependsOn(pack));
				argument(run, "--version", runtime.game().minecraft());
				argument(run, "--gameDir", dir.getAbsolutePath());
				argument(run, "--resourcePackDir", new File(dir, "resourcepacks").getAbsolutePath());
				argument(run, "--username", "Developer");
				argument(run, "--session", "token:0:00000000000000000000000000000000");
				argument(run, "--width", "854");
				argument(run, "--height", "480");
			} else {
				run.getSystemProperties().put("java.awt.headless", "true");
			}
		}
	}

	private static void argument(RunConfiguration run, String key, String value) {
		if (run.getProgramArguments().get().stream().noneMatch(arg -> arg.equals(key) || arg.startsWith(key + "="))) {
			run.getProgramArguments().addAll(List.of(key, value));
		}
	}
}
