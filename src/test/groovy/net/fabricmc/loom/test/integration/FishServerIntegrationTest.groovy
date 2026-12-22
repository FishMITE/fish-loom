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
class FishServerIntegrationTest extends FishLaunchSpec {
	def "run the dedicated server on loopback and stop after three ticks"() {
		given:
		def dir = new File(projectDir, "run-server")
		dir.mkdirs()
		new File(dir, "server.properties").text = "server-ip=127.0.0.1\nserver-port=0\n"

		when:
		def result = runBuild(*launchArgs("runServer", "-PserverOnly"))

		then:
		!result.output.contains("Mixin apply for mod")
		result.output.contains("Fish stage server")
		result.output.contains("Fish server tick verified")
		!result.output.contains("Fish stage client")
		result.task(":downloadAssets") == null
		new File(dir, "world/level.dat").isFile()
	}
}
