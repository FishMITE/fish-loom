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
class FishClientIntegrationTest extends FishLaunchSpec {
	def "run the SDL client and stop after joining a temporary world"() {
		when:
		def args = ["runClient"]
		def assets = System.getProperty("fish.test.assets")
		if (assets) args.add("-PlegacyAssetsDir=" + assets)
		def result = runBuild(*launchArgs(*args))

		then:
		!result.output.contains("Mixin apply for mod")
		result.output.contains("Fish stage client")
		result.output.contains("FishLoader SDL3 window")
		result.output.contains("Fish menu verified")
		result.output.contains("Fish client world verified")
		!result.output.contains("Fish stage server")
	}
}
