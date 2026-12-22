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

import spock.lang.Tag

import net.fabricmc.loom.util.ZipUtils

@Tag("fish-runtime")
class FishMetadataIntegrationTest extends FishFeatureSpec {
	def "nest Fish mods intact and wrap plain libraries only once"() {
		given:
		for (name in ["plain", "child"]) {
			def file = new File(projectDir, "nested/probe/$name/1.0.0/$name-1.0.0.jar")
			file.parentFile.mkdirs()
			ZipUtils.add(file.toPath(), "marker", "present")
			if (name == "child") {
				ZipUtils.add(file.toPath(), "fml.mod.json", '{"schemaVersion":1,"id":"child","version":"1.0.0"}')
			}
		}

		when:
		runBuild("remapJar", "-Pnest")
		def file = artifact().toPath()
		def metadata = new String(ZipUtils.unpack(file, "fish.mod.json"))
		def plain = new File(projectDir, "plain.jar")
		plain.bytes = ZipUtils.unpack(file, "META-INF/jars/plain-1.0.0.jar")

		then:
		metadata.contains("META-INF/jars/child-1.0.0.jar")
		metadata.contains("META-INF/jars/plain-1.0.0.jar")
		ZipUtils.contains(plain.toPath(), "fish.mod.json")
		ZipUtils.unpack(file, "META-INF/jars/child-1.0.0.jar") == new File(projectDir, "nested/probe/child/1.0.0/child-1.0.0.jar").bytes
		!new String(ZipUtils.unpack(consume().toPath(), "fish.mod.json")).contains('"jars"')
	}

	def "fail on broken primary metadata even with a valid legacy descriptor"() {
		given:
		def file = new File(projectDir, "resources/fish.mod.json")
		def legacy = new File(projectDir, "resources/fml.mod.json")
		def original = file.text
		legacy.text = original
		file.text = "{"

		when:
		def failed = runner("remapJar").buildAndFail()

		then:
		failed.output.contains("fish.mod.json")

		cleanup:
		file.text = original
		legacy.delete()
	}

	def "preserve custom data and remap injected interfaces in both directions"() {
		when:
		runBuild("remapJar")
		def mcp = new String(ZipUtils.unpack(artifact().toPath(), "fish.mod.json"))
		def named = new String(ZipUtils.unpack(consume().toPath(), "fish.mod.json"))

		then:
		mcp.contains("net/minecraft/Locale")
		mcp.contains("42")
		named.contains("net/minecraft/client/resource/language/TranslationStorage")
		!ZipUtils.contains(artifact().toPath(), "fabric.mod.json")
	}
}
