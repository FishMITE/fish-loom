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

@Tag("fish-runtime")
class FishLaunchIntegrationTest extends FishLaunchSpec {
	def "DLI selects named game and classpath groups on configuration cache reuse"() {
		when:
		// Assemble the previously absent game before recording configuration inputs.
		runBuild("configureLaunch")
		runBuild("configureLaunch", "--configuration-cache")
		def result = runBuild("configureLaunch", "--configuration-cache")
		def config = new File(projectDir, ".gradle/loom-cache/launch.cfg").text

		then:
		result.output.contains("Reusing configuration cache")
		config.contains("minecraft.path=")
		config.contains("fabric.classPathGroups=")
		config.contains("build/classes/java/main")
		config.contains("build/resources/main")
		!config.contains("--assetIndex")
	}

	def "local assets resolve relative to the project on configuration cache reuse"() {
		given:
		def sound = new File(projectDir, "local assets/sound/random/click.ogg")
		sound.parentFile.mkdirs()
		sound.text = "local"
		// The first sync creates .idea, which is itself a configuration input.
		runBuild("ideaSyncTask", "-PlegacyAssetsDir=local assets")
		def args = [
			"ideaSyncTask",
			"-PlegacyAssetsDir=local assets",
			"--configuration-cache"
		]

		when:
		runBuild(*args)
		def result = runBuild(*args)

		then:
		result.output.contains("Reusing configuration cache")
		new File(projectDir, ".gradle/loom-cache/launch.cfg").text.contains(new File(projectDir, "local assets").absolutePath)
	}

	def "original Maven loader cannot start a named game"() {
		expect:
		runner("configureLaunch", "-Poriginal").buildAndFail().output.contains("RuntimeNamespace support")
	}
}
