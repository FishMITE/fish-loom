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

import java.util.jar.JarFile

import org.apache.commons.io.FileUtils
import spock.lang.Tag

import static org.gradle.testkit.runner.TaskOutcome.SUCCESS

@Tag("fish-runtime")
class FishPublicationIntegrationTest extends FishIntegrationSpec {
	def "resolve only the published plugin marker, assemble MITE and remap Yarn and MCP consumers"() {
		given:
		def version = System.getProperty("fish.test.pluginVersion")
		def upstream = System.getProperty("fish.test.fabricLoomVersion")
		def repository = new File(System.getProperty("fish.test.pluginRepo"))
		new File(projectDir, "settings.gradle").text = """
			pluginManagement {
				repositories {
					exclusiveContent {
						forRepository { maven { url = uri('${repository.toURI().toASCIIString()}') } }
						filter {
							includeModule 'fish-loom', 'fish-loom.gradle.plugin'
							includeModule 'org.moddedmite', 'fish-loom'
						}
					}
					maven { url = 'https://maven.fabricmc.net/' }
					mavenCentral()
				}
				plugins { id 'fish-loom' version '$version' }
			}
			rootProject.name = 'published-consumer'
		"""
		def resources = new File(projectDir, "src/main/resources")
		resources.mkdirs()
		new File(resources, "fish.mod.json").text = '{"schemaVersion":1,"id":"probe","version":"1.0.0","name":"Probe"}'
		// Exercise the actual FishLoader 4.0.1 startup guard before opening a game window.
		def probe = new File(projectDir, "src/main/java/probe/RuntimeProbe.java")
		probe.text = probe.text.replace("ClassLoader loader =", """
			System.setProperty("fabric.development", "true");
			System.setProperty("fish.runtimeNamespace", "named");
			System.setProperty("fish.gameRelease", args[1]);
			var game = java.nio.file.Path.of(MinecraftClient.class.getProtectionDomain().getCodeSource().getLocation().toURI());
			var guard = Class.forName("net.xiaoyu233.fml.relaunch.Launch").getDeclaredMethod("remapGame", java.nio.file.Path.class);
			guard.setAccessible(true);
			if (!game.equals(guard.invoke(null, game))) throw new AssertionError("Unexpected development game JAR");
			ClassLoader loader =""")
		def build = new File(projectDir, "build.gradle")
		build << """
			tasks.named('probeClient') { args '196' }
			tasks.named('probeServer') { args '196' }
		"""
		def args = [
			"prepareFishServerRuntime",
			"prepareFishClientRuntime",
			"probeServer",
			"probeClient",
			"remapJar",
			"--configuration-cache"
		]

		when:
		// No TestKit plugin injection or composite build. The marker must supply the entire classpath.
		def result = consumerRunner(*args).build()

		then:
		result.output.contains("Fish Loom: $version")
		result.output.contains("Fabric Loom: $upstream")
		result.output.contains(":assembling 196")
		result.output.contains("Server classpath OK")
		result.output.contains("linked with LWJGL 3.")
		result.task(":remapJar").outcome == SUCCESS
		new JarFile(new File(projectDir, "build/libs/published-consumer.jar")).withCloseable { jar ->
			def attributes = jar.manifest.mainAttributes
			assert attributes.getValue("Fish-Loom-Version") == version
			assert attributes.getValue("Fish-Loader-Version") == "4.0.1"
			assert attributes.getValue("Fabric-Mixin-Version") == "0.8.7"
			assert attributes.getValue("Fabric-Mixin-Group") == "org.spongepowered"
			assert attributes.getValue("Fabric-Loom-Version") == upstream
			assert attributes.getValue("Fabric-Mapping-Namespace") == "intermediary"
			assert jar.getEntry("fish.mod.json") != null
			assert jar.getEntry("probe/RuntimeProbe.class") != null
			true
		}

		when:
		def repeat = consumerRunner(*args, "--offline").build()

		then:
		!repeat.output.contains(":assembling 196")
		repeat.output.contains("Server classpath OK")
		repeat.output.contains("linked with LWJGL 3.")

		when:
		def repo = new File(System.getProperty("fish.test.mappings"))
		// In MCP, World reads LongHashMapEntry.key across packages. Yarn separates the boat constructor instead.
		probe.text = probe.text.replace("MinecraftClient", "Minecraft")
				.replace("getInstance()", "getMinecraft()")
				.replace("PlayerEntity", "EntityPlayer")
				.replace("block.dispenser.BoatDispenserBehavior", "util.LongHashMapEntry")
				.replace("findConstructor(behavior, MethodType.methodType(void.class))", 'findGetter(behavior, "key", long.class)')
		def template = build.text.replace("yarn:196+build.1", "mcp:196+build.1")

		then:
		for (String gameId : ["196", "195"]) {
			def modules = [
				"intermediary/$gameId",
				"mcp/${gameId}+build.1"
			]
			for (String module : modules) {
				def path = "org/moddedmite/$module"
				FileUtils.copyDirectory(new File(repo, path), new File(projectDir, "mappings/$path"))
			}
			build.text = template.replace("196", gameId)
			def mcp = consumerRunner(*args).build()
			assert mcp.output.contains("Server classpath OK")
			assert mcp.output.contains("net.minecraft.client.Minecraft linked with LWJGL 3.")
		}
	}
}
