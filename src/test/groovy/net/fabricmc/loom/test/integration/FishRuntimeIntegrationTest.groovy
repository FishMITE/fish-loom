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
import java.util.jar.JarFile

import org.apache.commons.io.FileUtils
import spock.lang.Stepwise
import spock.lang.Tag

import net.fabricmc.loom.util.Checksum

import static org.gradle.testkit.runner.TaskOutcome.SUCCESS
import static org.gradle.testkit.runner.TaskOutcome.UP_TO_DATE

@Tag("fish-runtime")
@Stepwise
class FishRuntimeIntegrationTest extends FishIntegrationSpec {
	private static final String GAME_SHA256 = "93b5528d04e667dd6a172fd72d043a0e668c2e4777c31cce5140f0a016090459"
	private static final String SERVER = "prepareFishServerRuntime"
	private static final String CLIENT = "prepareFishClientRuntime"

	def "an explicit loader repository cannot silently fall back to a second repository"() {
		given:
		def script = new File(projectDir, "build.gradle")
		def original = script.text
		script << "\nrepositories { maven { url = uri('${loaderRepo.toURI().toASCIIString()}') } }\n"

		when:
		def result = runner(SERVER, "-PfishLoaderRepo=empty", "--offline").buildAndFail()

		then:
		result.output.contains("Cannot resolve org.moddedmite:FishLoader:4.0.1")
		result.output.contains("fishLoaderRepo")
		!game.exists()

		cleanup:
		script.text = original
	}

	def "report missing #module v2 before game assembly"() {
		given:
		def root = new File(projectDir, "mappings/org/moddedmite")
		def source = new File(root, module)
		def hidden = new File(root, module + "-backup")
		Files.move(source.toPath(), hidden.toPath())

		when:
		def result = runner(SERVER, "--offline").buildAndFail()

		then:
		result.output.contains("Cannot resolve org.moddedmite:${module}:${version}:v2")
		result.output.contains("fishMappingsRepo")
		!game.exists()

		cleanup:
		Files.move(hidden.toPath(), source.toPath())

		where:
		module         | version
		"intermediary" | "MITE-196"
		"yarn"         | "MITE-196+build.1"
	}

	def "an empty installer override identifies the exact R196 ZIP"() {
		when:
		def result = runner(SERVER, "-PfishInstallerRepo=empty").buildAndFail()

		then:
		result.output.contains("Cannot resolve org.moddedmite:mite-installer:1.6.4-R196@zip")
		result.output.contains("fishInstallerRepo")
		!game.exists()
	}

	def "assemble R196 and compile a Yarn consumer with no client configuration resolved on the server"() {
		when:
		def result = runBuild(SERVER, "probeServer", "-PserverOnly")

		then:
		result.task(":$SERVER").outcome == SUCCESS
		result.output.contains("Server classpath OK")
		Checksum.of(game).sha256().hex() == GAME_SHA256
		!new File(game.parentFile, "minecraft-server.jar").exists()
		!new File(game.parentFile, "minecraft-merged.jar").exists()
		report(SERVER).size() == 20
		report(SERVER).every {
			!it.startsWith("lwjgl-") && !it.contains("-lwjgl3") && !it.startsWith("jinput-")
		}
		verifyGameJars()
	}

	def "load host SDL3, resolve all native classifiers and opt into the six legacy libraries"() {
		when:
		def result = runBuild(CLIENT, SERVER, "probeClient", "verifyPlatforms", "-Plegacy")

		then:
		result.output.contains("net.minecraft.client.MinecraftClient linked with LWJGL 3.")
		result.task(":verifyPlatforms").outcome == SUCCESS
		report(SERVER).size() == 26
		report(CLIENT).size() == 35
		report(CLIENT).containsAll(report(SERVER))
		(report(CLIENT) - report(SERVER)).count { it.contains("-natives-") } == 4
		report(CLIENT).contains(bridge.name)
	}

	def "a missing 4.0.1 client classifier leaves server setup usable and identifies the exact missing publication"() {
		given:
		def repo = new File(projectDir, "server only")
		def path = "org/moddedmite/FishLoader/4.0.1"
		def input = new File(loaderRepo, path)
		def output = new File(repo, path)
		for (String extension : ["pom", "jar"]) {
			FileUtils.copyFileToDirectory(new File(input, "FishLoader-4.0.1." + extension), output)
		}
		def property = "-PfishLoaderRepo=" + repo.toURI().toASCIIString()

		when:
		runBuild(SERVER, property, "-PserverOnly", "--offline")
		def result = runner(CLIENT, property, "--offline").buildAndFail()

		then:
		result.output.contains("Fish Loom clients require org.moddedmite:FishLoader:4.0.1:lwjgl3")
		result.output.contains("fishLoaderRepo")
		!result.output.contains("FishLoader-4.0.0-lwjgl3.jar")
	}

	def "original Maven release supports server setup and requires a separate client bridge"() {
		when:
		def server = runBuild(SERVER, "-Poriginal", "-PserverOnly")
		def missing = runner(CLIENT, "-Poriginal", "--offline").buildAndFail()
		def client = runBuild(CLIENT, "probeClient", "-Poriginal", "--offline", "-PlocalBridge=" + bridge.absolutePath)

		then:
		server.task(":$SERVER").outcome == SUCCESS
		missing.output.contains("fishLwjgl3Compatibility")
		client.output.contains("linked with LWJGL 3.")
		report(CLIENT).size() == 29
	}

	def "offline reuse needs neither installer nor vanilla client"() {
		given:
		Files.move(vanilla.toPath(), saved.toPath())

		when:
		def result = runBuild(CLIENT, SERVER, "--offline", "-PcachedGame")

		then:
		!result.output.contains(":assembling MITE-196")
		!vanilla.exists()
		report(CLIENT).size() == 29
		report(SERVER).size() == 20
		report(CLIENT).containsAll(report(SERVER))

		cleanup:
		restoreClient()
	}

	def "configuration cache detects and repairs damaged game bytes offline"() {
		given:
		def args = [
			CLIENT,
			SERVER,
			"--offline",
			"--configuration-cache"
		]
		runBuild(*args)
		def baseline = new File(projectDir, "build/reports/fish-loom/${CLIENT}.sha256").text

		when:
		def cached = runBuild(*args)

		then:
		cached.output.contains("Configuration cache entry reused")
		cached.task(":$CLIENT").outcome == UP_TO_DATE

		when:
		new RandomAccessFile(game, "rw").withCloseable { file ->
			file.seek(1000)
			int value = file.readUnsignedByte()
			file.seek(1000)
			file.writeByte(value ^ 1)
		}
		def repaired = runBuild(*args)

		then:
		repaired.output.contains("Rebuilding invalid MITE-196")
		Checksum.of(game).sha256().hex() == GAME_SHA256
		new File(projectDir, "build/reports/fish-loom/${CLIENT}.sha256").text == baseline
	}

	private Set<String> report(String task) {
		return new File(projectDir, "build/reports/fish-loom/${task}.sha256").readLines().collect {
			it.split("  ", 2)[1]
		}.toSet()
	}

	private void verifyGameJars() {
		def mapped = FileUtils.listFiles(new File(cache, "minecraftMaven/net/minecraft"), ["jar"] as String[], true)
		assert mapped.size() == 2
		def jars = [game] + mapped
		def names = [] as Set

		for (File file : jars) {
			new JarFile(file).withCloseable { jar ->
				assert jar.stream().filter { it.name.endsWith(".class") }.count() == 1868
				assert jar.getEntry("net/minecraft/server/MinecraftServer.class")

				if (file != game) {
					assert file.name.contains("MITE-196")
					def type = file.name.contains("intermediary") ? "net/minecraft/Minecraft" : "net/minecraft/client/MinecraftClient"
					assert jar.getEntry(type + ".class")
					names.add(type)
				}
			}
		}

		assert names.size() == 2
	}
}
