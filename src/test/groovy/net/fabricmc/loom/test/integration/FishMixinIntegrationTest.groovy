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
class FishMixinIntegrationTest extends FishFeatureSpec {
	def "apply the built-in and project Mixins in Knot without starting a game"() {
		expect:
		runBuild(*args).output.contains("Fish injection verified")

		where:
		args << [
			["namedProbe"],
			["productionProbe"],
			[
				"productionProbe",
				"-PlegacyHeader"
			],
			[
				"productionProbe",
				"-Poriginal"
			]
		]
	}

	@spock.lang.Requires({ sys["fish.test.ric"] })
	def "discover legacy RIC in a named Knot launch"() {
		given:
		def config = new File(projectDir, "config/RustedIronCore.json")
		config.parentFile.mkdirs()
		config.text = '{"config_version":1,"PreLoadGameObjects":{"value":false}}'

		expect:
		runBuild("namedProbe", "-Pric=" + System.getProperty("fish.test.ric")).output.contains("Verified RustedIronCore in Knot")
	}

	def "inline legacy AP mappings before static MCP to Yarn conversion"() {
		when:
		runBuild("remapJar")
		def jar = artifact().toPath()
		def config = "features.mixins.json"
		ZipUtils.replace(jar, config, '{"package":"probe.mixin","mixins":["TranslationMixin"],"refmap":"legacy.json"}'.bytes)
		ZipUtils.add(jar, "legacy.json", '{"mappings":{"probe/mixin/TranslationMixin":{"legacyKey()Z":"isUnicode()Z"}}}')
		def path = "probe/mixin/TranslationMixin.class"
		def bytes = new String(ZipUtils.unpack(jar, path), "ISO-8859-1")
		ZipUtils.replace(jar, path, bytes.replace("isUnicode()Z", "legacyKey()Z").getBytes("ISO-8859-1"))
		def dev = consume().toPath()

		then:
		new String(ZipUtils.unpack(dev, path), "ISO-8859-1").contains("isRightToLeft()Z")
		!new String(ZipUtils.unpack(dev, config)).contains("refmap")
	}

	def "remap Mixin selectors both ways"() {
		when:
		runBuild("remapJar")
		def path = "probe/mixin/TranslationMixin.class"
		def output = new String(ZipUtils.unpack(artifact().toPath(), path), "ISO-8859-1")
		def dev = new String(ZipUtils.unpack(consume().toPath(), path), "ISO-8859-1")

		then:
		output.contains("isUnicode()Z")
		dev.contains("isRightToLeft()Z")
	}
}
