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
class FishAssetsIntegrationTest extends FishLaunchSpec {
	def "install once, keep local edits and reuse existing audio offline"() {
		given:
		def pack = new File(projectDir, "run/resourcepacks/MITE Resource Pack 1.6.4.zip")
		def groups = runBuild("tasks", "--all").output
		assert groups.contains("Fish tasks")
		assert !groups.contains("Fabric tasks")
		assert !groups.contains("Fish Loom tasks")
		assert !groups.contains("prepareFishAssets")
		def sound = new File(projectDir, "test assets/sound/random/click.ogg")
		sound.parentFile.mkdirs()
		sound.text = "local"

		when:
		runBuild("prepareFishResourcePack", "downloadAssets", "-PlegacyAssetsDir=test assets", "--configuration-cache")
		def size = pack.length()
		pack.text = "custom"
		def result = runBuild("prepareFishResourcePack", "downloadAssets", "-PlegacyAssetsDir=test assets", "--configuration-cache")

		then:
		size >= 10000
		pack.text == "custom"
		sound.text == "local"
		result.output.contains("Reusing configuration cache")

		when:
		sound.delete()
		def failure = runner("prepareFishResourcePack", "downloadAssets", "-PlegacyAssetsDir=test assets", "--configuration-cache").buildAndFail()

		then:
		failure.output.contains("Expected 1.6.4 sound/random/click.ogg")
	}
}
