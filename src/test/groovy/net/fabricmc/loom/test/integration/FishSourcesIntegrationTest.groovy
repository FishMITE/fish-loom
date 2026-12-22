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

import org.objectweb.asm.ClassReader
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.LineNumberNode
import spock.lang.Tag

import net.fabricmc.loom.util.ZipUtils

@Tag("fish-runtime")
class FishSourcesIntegrationTest extends FishLaunchSpec {
	def setupSpec() {
		new File(projectDir, "build.gradle") << """
tasks.register('recordNamedGame') {
	def named = loom.getMinecraftJars(net.fabricmc.loom.api.mappings.layered.MappingsNamespace.NAMED)
	def output = file('named.txt')
	doLast { output.text = named.singleFile.absolutePath }
}
"""
	}

	def "attach decompiled Yarn code alongside the named game using #task"() {
		when:
		runBuild(task, "recordNamedGame")
		def gameJar = new File(new File(projectDir, "named.txt").text)
		def sources = new File(gameJar.parentFile, gameJar.name.replace(".jar", "-sources.jar"))
		def client = "net/minecraft/client/MinecraftClient"
		def node = new ClassNode()
		new ClassReader(ZipUtils.unpack(gameJar.toPath(), client + ".class")).accept(node, 0)
		def getter = node.methods.find { it.name == "getInstance" }
		def line = getter.instructions.find { it instanceof LineNumberNode }.line
		def code = new String(ZipUtils.unpack(sources.toPath(), client + ".java"), "UTF-8").readLines()

		then:
		sources.isFile()
		code.any { it.contains("class MinecraftClient") }
		code[line - 1].contains("return ")
		new java.util.zip.ZipFile(sources).withCloseable { jar ->
			assert jar.getEntry("net/minecraft/entity/player/PlayerEntity.java")
			assert jar.getEntry("net/minecraft/server/MinecraftServer.java")
			true
		}

		where:
		task << [
			"genSources",
			"genSourcesWithCfr"
		]
	}
}
