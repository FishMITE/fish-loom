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
import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes
import spock.lang.Stepwise
import spock.lang.Tag

import net.fabricmc.loom.util.Checksum
import net.fabricmc.loom.util.ZipUtils

@Tag("fish-runtime")
@Stepwise
class FishRemapIntegrationTest extends FishIntegrationSpec {
	def setupSpec() {
		FileUtils.copyDirectory(new File("src/test/resources/projects/fishRemap"), projectDir)
		new File(projectDir, "build.gradle").append("\n" + new File(projectDir, "remap.gradle").text)
	}

	def "named loader keeps bundled libraries and resources and skips the second game remap"() {
		given:
		def original = new File(loaderRepo, "org/moddedmite/fishloader/4.0.1/fishloader-4.0.1.jar")
		def before = Checksum.of(original).sha256().hex()

		when:
		def result = runBuild("checkNamedLaunch", "prepareFishServerRuntime", "-PdevCheck")
		def named = namedLoader()

		then:
		result.output.contains("Named launch inputs verified")
		Checksum.of(original).sha256().hex() == before
		verifyCopy(original, named)
	}

	def "rebuild a corrupt named loader on configuration cache reuse"() {
		given:
		def args = [
			"prepareFishServerRuntime",
			"--offline",
			"--configuration-cache"
		]
		runBuild(*args)
		def named = namedLoader()
		def expected = Checksum.of(named).sha256().hex()

		when:
		named.text = "damaged"
		def repaired = runBuild(*args)

		then:
		repaired.output.contains(":remapping FishLoader")
		Checksum.of(named).sha256().hex() == expected
	}

	def "remap game types in builtin modules alongside the legacy loader package"() {
		given:
		// The compatibility fixture predates builtins. Extend a private copy only.
		def module = "org/moddedmite/fishloader/4.0.1"
		def copy = new File(projectDir, "builtin-repo/$module")
		FileUtils.copyDirectory(new File(loaderRepo, module), copy)
		def loader = new File(copy, "fishloader-4.0.1.jar")
		def name = "org/moddedmite/fishloader/builtin/probe/game/Player"
		def writer = new ClassWriter(0)
		writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, name, null, "net/minecraft/EntityPlayer", null)
		writer.visitEnd()
		ZipUtils.add(loader.toPath(), name + ".class", writer.toByteArray())

		when:
		runBuild("recordNamedLoader", "-PdevCheck", "-PfishLoaderRepo=builtin-repo", "--rerun-tasks", "--offline")
		def named = namedLoader()

		then:
		new ClassReader(ZipUtils.unpack(named.toPath(), name + ".class")).superName == "net/minecraft/entity/player/PlayerEntity"
		verifyCopy(loader, named)
	}

	def "compile a Yarn API and publish just its MCP bytecode and Fish metadata"() {
		when:
		runBuild("remapJar", "--offline")
		def api = new File(projectDir, "mod-api.jar")
		FileUtils.copyFile(new File(projectDir, "build/libs/api-1.0.0.jar"), api)
		def code = new String(ZipUtils.unpack(api.toPath(), "probe/ModApi.class"), "ISO-8859-1")

		then:
		code.contains("net/minecraft/EntityPlayer")
		!code.contains("net/minecraft/entity/player/PlayerEntity")
		!code.contains("containsModResource")
		new JarFile(api).withCloseable { jar ->
			assert jar.manifest.mainAttributes.getValue("Fabric-Mapping-Namespace") == "intermediary"
			assert jar.getEntry("fish.mod.json")
			assert jar.entries().findAll {
				it.name.endsWith(".class")
			}*.name == ["probe/ModApi.class"]
			assert !jar.getEntry("mappings.tiny")
			assert !jar.getEntry("mappings/mappings.tiny")
			true
		}
	}

	def "consume a Fish Mod in Yarn and link both production JARs against MCP"() {
		when:
		def result = runBuild("linkNamed", "linkProduction", "-Pconsumer", "--offline")

		then:
		result.output.contains("Linked net.minecraft.entity.player.PlayerEntity")
		result.output.contains("Linked net.minecraft.EntityPlayer")
	}

	def "link the same pair of Mods with the original Maven 4.0.0 loader"() {
		when:
		def result = runBuild("linkNamed", "linkProduction", "-Pconsumer", "-Poriginal")

		then:
		result.output.contains("Linked net.minecraft.entity.player.PlayerEntity")
		result.output.contains("Linked net.minecraft.EntityPlayer")
	}

	@spock.lang.Requires({ sys["fish.test.ric"] })
	def "link the legacy fml.mod.json API of RustedIronCore"() {
		when:
		def result = runBuild("linkNamed", "-Pconsumer", "-Pric=" + System.getProperty("fish.test.ric"), "--offline")

		then:
		result.output.contains("Linked RustedIronCore")
	}

	private File namedLoader() {
		def jar = new File(new File(projectDir, "build/named-loader.txt").text).canonicalFile
		assert jar.toPath().startsWith(new File(game.parentFile, "fish-loader").canonicalFile.toPath())
		return jar
	}

	private static void verifyCopy(File source, File mapped) {
		new JarFile(source).withCloseable { original ->
			new JarFile(mapped).withCloseable { named ->
				assert original.size() == named.size()
				original.entries().each { entry ->
					def copy = named.getJarEntry(entry.name)
					assert copy != null
					if (entry.name == "fishmodloader.accesswidener") {
						assert named.getInputStream(copy).text.contains("net/minecraft/block/Block\tmethod_5546")
					} else if (!(entry.name.startsWith("net/xiaoyu233/fml/") || entry.name.startsWith("org/moddedmite/fishloader/")) || !entry.name.endsWith(".class")) {
						assert entry.crc == copy.crc
					}
				}
			}
		}
	}
}
