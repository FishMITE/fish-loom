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
class FishAccessWidenerIntegrationTest extends FishFeatureSpec {
	def "compile with loader and project AW and consume only transitive rules"() {
		when:
		runBuild("remapJar", "--configuration-cache")
		def path = "features.accesswidener"
		def mcp = new String(ZipUtils.unpack(artifact().toPath(), path)).replace('\t', ' ')
		def named = new String(ZipUtils.unpack(consume().toPath(), path)).replace('\t', ' ')

		then:
		mcp.startsWith("accessWidener v2 intermediary")
		mcp.contains("net/minecraft/Locale translateKeyPrivate")
		mcp.contains("net/minecraft/Locale field_135032_a")
		named.contains("net/minecraft/client/resource/language/TranslationStorage translate ")
	}

	def "reconfigure when a rule changes and reject a production header in local source"() {
		given:
		def file = new File(projectDir, "resources/features.accesswidener")
		def original = file.text
		def args = [
			"compileJava",
			"--configuration-cache"
		]
		runBuild(*args)

		when:
		file.text = original.readLines().take(2).join("\n") + "\n"
		def failed = runner(*args).buildAndFail()

		then:
		failed.output.contains("translations")

		when:
		file.text = original.replace("v2 named", "v2 intermediary")
		def wrong = runner(*args).buildAndFail()

		then:
		wrong.output.contains("Expected named access widener for features in features.accesswidener")

		cleanup:
		file.text = original
	}

	def "report the owner, file and line of invalid members"() {
		given:
		def file = new File(projectDir, "resources/features.accesswidener")
		def original = file.text
		file.append("accessible method net/minecraft/client/resource/language/TranslationStorage missingMember ()V\n")

		when:
		def failed = runner("remapJar").buildAndFail()

		then:
		failed.output.contains("features features.accesswidener line 4")
		failed.output.contains("missingMember")

		cleanup:
		file.text = original
	}

	def "write a legacy header on request or for the original Maven release"() {
		when:
		runBuild("remapJar", option)

		then:
		new String(ZipUtils.unpack(artifact().toPath(), "features.accesswidener")).replace('\t', ' ').startsWith("accessWidener v2 named")

		where:
		option << [
			"-PlegacyHeader",
			"-Poriginal"
		]
	}
}
