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
import org.objectweb.asm.ClassReader
import org.objectweb.asm.tree.ClassNode
import spock.lang.Stepwise
import spock.lang.Tag

import net.fabricmc.loom.util.Checksum
import net.fabricmc.loom.util.ZipUtils

@Tag("fish-runtime")
@Stepwise
class FishMappingsIntegrationTest extends FishIntegrationSpec {
	private static final String TINY = "mappings/mappings.tiny"
	private static final String YARN = "mappings/org/moddedmite/yarn/196+build.1/yarn-196+build.1-v2.jar"

	def "Maven mappings preserve the MCP API and link the Yarn constructor across packages"() {
		given:
		def reference = new File(System.getProperty("fish.test.reference"))
		assert reference.isFile(): "Build the FishLoader MCP reference JAR first: $reference"

		when:
		def result = runBuild("probeServer")
		def jars = FileUtils.listFiles(new File(cache, "minecraftMaven/net/minecraft"), ["jar"] as String[], true)
		def mcp = jars.find { it.name.contains("-intermediary-") }
		def merged = mergedFiles().first().readLines()

		then:
		result.output.contains("Server classpath OK")
		new File(game.parentFile, "mite-mcp-v2.tiny").readLines().first() == "tiny\t2\t0\tofficial\tintermediary"
		merged.first() == "tiny\t2\t0\tofficial\tintermediary\tnamed"
		merged.count { it.startsWith("c\t") } == 1868
		merged.any { it.startsWith("\tf\t") }
		merged.any { it.startsWith("\t\tp\t") }
		merged.any { it.startsWith("\t\tc\t") }
		merged.contains("\tm\t()Latv;\tw\tgetMinecraft\tgetInstance")
		compareApi(reference, mcp)
	}

	def "consume local development and merged Tiny files and reject a modified runtime name"() {
		given:
		def build = new File(projectDir, "build.gradle")
		def original = build.text
		def input = new File(projectDir, "custom.tiny")
		def merged = mergedFiles().first().text
		build.text = original.replace("'org.moddedmite:yarn:196+build.1:v2'", "files('custom.tiny')")

		when:
		input.bytes = ZipUtils.unpack(new File(projectDir, YARN).toPath(), TINY)

		then:
		runBuild("probeServer", "--offline", "--configuration-cache").output.contains("Server classpath OK")

		when:
		input.text = merged

		then:
		runBuild("probeServer", "--offline", "--configuration-cache").output.contains("Server classpath OK")

		when:
		input.text = merged.replace("\tgetMinecraft\tgetInstance", "\tbadName\tgetInstance")

		then:
		runner("help", "--offline", "--configuration-cache").buildAndFail().output.contains("Intermediary member mismatch")

		cleanup:
		build.text = original
	}

	def "offline reuse repairs damaged merged mappings even with configuration caching"() {
		given:
		def args = [
			"prepareFishServerRuntime",
			"--offline",
			"--configuration-cache"
		]
		runBuild(*args)
		def merged = mergedFiles().first()
		def expected = Checksum.of(merged).sha256().hex()
		def archive = new File(merged.parentFile, "mappings.jar")

		when:
		merged.text = "damaged"
		archive.text = "damaged"
		runBuild(*args)

		then:
		Checksum.of(merged).sha256().hex() == expected
		Checksum.of(ZipUtils.unpack(archive.toPath(), TINY)).sha256().hex() == expected
	}

	def "a local Yarn edit at the same version selects fresh mappings and named bytecode offline"() {
		given:
		def archive = new File(projectDir, YARN).toPath()
		def tiny = new String(ZipUtils.unpack(archive, TINY), "UTF-8")
		def previous = mergedFiles().first()

		when:
		ZipUtils.replace(archive, TINY, tiny.replace("\tnet/minecraft/BlockBedrock\n", "\tnet/minecraft/EditedBedrock\n").getBytes("UTF-8"))
		runBuild("prepareFishServerRuntime", "--offline", "--configuration-cache")
		def changed = mergedFiles().find { it != previous }

		then:
		changed != null
		changed.text.contains("\tnet/minecraft/EditedBedrock\n")
		FileUtils.listFiles(new File(cache, "minecraftMaven/net/minecraft"), ["jar"] as String[], true).any { file ->
			new JarFile(file).withCloseable {
				it.getEntry("net/minecraft/EditedBedrock.class") != null
			}
		}
	}

	def "reject intermediary mappings that disagree with the FishLoader MCP names"() {
		given:
		def archive = new File(projectDir, "mappings/org/moddedmite/intermediary/196/intermediary-196-v2.jar").toPath()
		def original = Files.readAllBytes(archive)
		def tiny = new String(ZipUtils.unpack(archive, TINY), "UTF-8")

		when:
		ZipUtils.replace(archive, TINY, tiny.replace("\tatv\tnet/minecraft/Minecraft\n", "\tatv\tnet/minecraft/OtherClient\n").getBytes("UTF-8"))
		def result = runner("probeServer", "--offline").buildAndFail()

		then:
		result.output.contains("Intermediary class disagrees with FishLoader MCP: atv")

		cleanup:
		Files.write(archive, original)
	}

	def "reject incompatible namespaces before using an existing game cache"() {
		given:
		def archive = new File(projectDir, YARN).toPath()
		def tiny = new String(ZipUtils.unpack(archive, TINY), "UTF-8")

		when:
		ZipUtils.replace(archive, TINY, tiny.replace("intermediary\tnamed", "official\tnamed").getBytes("UTF-8"))
		def result = runner("probeServer", "--offline").buildAndFail()

		then:
		result.output.contains("Expected Tiny v2 intermediary -> named")
	}

	def "develop against MCP after Yarn without a Yarn artifact"() {
		given:
		FileUtils.deleteDirectory(new File(projectDir, "mappings/org/moddedmite/yarn"))
		def build = new File(projectDir, "build.gradle")
		build.text = build.text.replace("yarn:196+build.1", "intermediary:196")
		new File(projectDir, "src/main/java/probe/RuntimeProbe.java").text = """
			package probe;
			import net.minecraft.Minecraft;
			import net.minecraft.EntityPlayer;
			import net.xiaoyu233.fml.reload.event.HandleChatCommandEvent;

			public class RuntimeProbe {
				public static Minecraft client() { return Minecraft.getMinecraft(); }
				public static void main(String[] args) throws Exception {
					if (HandleChatCommandEvent.class.getMethod("getPlayer").getReturnType() != EntityPlayer.class)
						throw new AssertionError();
					System.out.println("MCP " + args[0]);
				}
			}
		"""
		def resources = new File(projectDir, "src/main/resources")
		resources.mkdirs()
		new File(resources, "fish.mod.json").text = '{"schemaVersion":1,"id":"probe","version":"1.0.0","name":"Probe"}'

		when:
		def result = runBuild("probeClient", "probeServer", "remapJar", "--offline", "--configuration-cache")

		then:
		result.output.contains("MCP Client")
		result.output.contains("MCP Server")
		new JarFile(new File(projectDir, "build/libs/fish-runtime-test.jar")).withCloseable { jar ->
			assert jar.manifest.mainAttributes.getValue("Fabric-Mapping-Namespace") == "intermediary"
			assert jar.getEntry("probe/RuntimeProbe.class") != null
			true
		}
	}

	private List<File> mergedFiles() {
		return game.parentFile.listFiles().findAll {
			it.name.startsWith("org.moddedmite.yarn.")
		}.collect {
			new File(it, "mappings.tiny")
		}
	}

	private static void compareApi(File reference, File mapped) {
		def expected = api(reference)
		def actual = api(mapped)
		assert expected.keySet() == actual.keySet()
		expected.each { name, members ->
			assert members == actual[name]: "MCP declaration mismatch in $name"
		}
	}

	private static Map api(File file) {
		new JarFile(file).withCloseable { jar ->
			jar.entries().findAll {
				it.name.endsWith(".class")
			}.collectEntries { entry ->
				def node = new ClassNode()
				new ClassReader(jar.getInputStream(entry)).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES)
				def members = (node.fields + node.methods).collect {
					it.name + it.desc + " " + it.access
				}.toSet()
				members.add("class " + node.access)
				[(node.name): members]
			}
		}
	}
}
