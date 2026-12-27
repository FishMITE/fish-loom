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

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import org.gradle.api.GradleException;
import org.gradle.api.Project;

import net.fabricmc.loom.LoomGradleExtension;
import net.fabricmc.loom.api.fabricapi.FabricApiExtension;

final class FishGameTests {
	private FishGameTests() {
	}

	static void configure(Project project, String modId) {
		var loom = LoomGradleExtension.get(project);

		if (loom.getMods().isEmpty()) {
			loom.getMods().create(project.getName(), mod -> mod.sourceSet("main"));
		}

		project.getExtensions().getByType(FabricApiExtension.class).configureTests(settings -> {
			settings.getModId().set(modId);
			settings.getCreateSourceSet().set(true);
			settings.getEnableClientGameTests().set(false);
		});
		var run = loom.getRunConfigs().getByName("gameTest");
		var dir = project.getLayout().getBuildDirectory().dir("gametest/" + UUID.randomUUID()).get().getAsFile();
		run.getRunDirectory().set(dir);
		run.getSystemProperties().put("fish.gametest", "true");
		run.getProgramArguments().add("nogui");

		for (String key : List.of("mod", "group", "id", "list")) {
			run.getSystemProperties().put("fish.gametest." + key, project.getProviders().gradleProperty("gameTest." + key).getOrElse(""));
		}

		run.task(task -> {
			task.getTimeout().set(Duration.ofMinutes(3));
			task.notCompatibleWithConfigurationCache("Each invocation requires a fresh server directory");
			task.doFirst(t -> prepare(dir.toPath()));
			task.doLast(t -> {
				if (!Files.isRegularFile(dir.toPath().resolve("passed")) || !Files.isRegularFile(dir.toPath().resolve("results.xml"))) {
					throw new GradleException("GameTest failed or incomplete: " + dir);
				}
			});
		});
	}

	private static void prepare(Path dir) {
		try (var socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
			Files.createDirectories(dir.getParent());
			Files.createDirectory(dir);
			Files.createFile(dir.resolve(".fish-gametest"));
			Files.writeString(dir.resolve("server.properties"), "server-ip=127.0.0.1\nserver-port=" + socket.getLocalPort()
					+ "\nonline-mode=false\nview-distance=3\nlevel-seed=196\n");
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}
}
