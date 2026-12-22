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

package net.fabricmc.loom.test.integration

import java.nio.file.Files

import org.apache.commons.io.FileUtils
import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner
import spock.lang.Shared
import spock.lang.Specification
import spock.lang.TempDir

abstract class FishIntegrationSpec extends Specification {
	@Shared @TempDir
	File projectDir
	@Shared
	File home = new File(System.getProperty("fish.test.home"))
	@Shared
	File loaderRepo = new File(System.getProperty("fish.test.loaderRepo"))
	@Shared
	File bridge = new File(loaderRepo, "org/moddedmite/FishLoader/4.0.1/FishLoader-4.0.1-lwjgl3.jar")
	@Shared
	File cache = new File(home, "caches/fabric-loom")
	@Shared
	File game = new File(cache, "MITE-196/minecraft-mite.jar")
	@Shared
	File vanilla = new File(game.parentFile, "minecraft-client.jar")
	@Shared
	File saved = new File(home, "client-backup.jar")

	def setupSpec() {
		assert bridge.isFile(): "Publish FishLoader 4.0.1 with the lwjgl3 classifier to the test repository: $loaderRepo"
		FileUtils.copyDirectory(new File("src/test/resources/projects/fishRuntime"), projectDir)
		new File(projectDir, "settings.gradle").text = "rootProject.name = 'fish-runtime-test'"
		def repo = new File(System.getProperty("fish.test.mappings"))
		assert repo.isDirectory(): "Run publishAllPublicationsToTestRepository in mite-mappings first: $repo"
		def modules = [
			"intermediary/MITE-196",
			"yarn/MITE-196+build.1"
		]

		for (String module : modules) {
			def path = "org/moddedmite/$module"
			FileUtils.copyDirectory(new File(repo, path), new File(projectDir, "mappings/$path"))
		}

		// Keep the private download cache for --offline runs, but exercise assembly and both remaps every time.
		assert cache.canonicalFile == new File(new File(".").canonicalFile, "build/fish-runtime-test/gradle-home/caches/fabric-loom")
		restoreClient()
		Files.deleteIfExists(game.toPath())
		Files.deleteIfExists(new File(game.parentFile, "mite-mcp-v2.tiny").toPath())
		if (game.parentFile.isDirectory()) {
			game.parentFile.eachDirMatch(~/org\.moddedmite\.yarn\..*/) {
				FileUtils.deleteDirectory(it)
			}
		}
		FileUtils.deleteDirectory(new File(cache, "minecraftMaven"))
	}

	protected void restoreClient() {
		if (saved.exists()) {
			Files.move(saved.toPath(), vanilla.toPath())
		}
	}

	protected GradleRunner runner(String... args) {
		return consumerRunner(*args).withPluginClasspath()
	}

	protected GradleRunner consumerRunner(String... args) {
		def options = [
			"--gradle-user-home",
			home.absolutePath,
			"-PfishMappingsRepo=mappings",
			"--stacktrace"
		] + args.toList()

		def customLoader = options.any { it.startsWith("-PfishLoaderRepo=") }

		if (!options.contains("-Poriginal") && !customLoader) {
			options.add("-PfishLoaderRepo=" + loaderRepo.absolutePath)
		}

		if (Boolean.getBoolean("fish.test.offline") && !options.contains("--offline")) {
			options.add("--offline")
		}

		return GradleRunner.create().withProjectDir(projectDir).withArguments(options)
	}

	protected BuildResult runBuild(String... args) {
		return runner(*args).build()
	}
}
