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

import org.apache.commons.io.FileUtils

abstract class FishLaunchSpec extends FishIntegrationSpec {
	def setupSpec() {
		FileUtils.copyDirectory(new File("src/test/resources/projects/fishLaunch"), projectDir)
		new File(projectDir, "build.gradle") << """
import java.time.Duration
if (providers.gradleProperty('ric').isPresent()) {
	dependencies {
		modImplementation files(providers.gradleProperty('ric').get())
	}
}
tasks.withType(net.fabricmc.loom.task.RunGameTask).configureEach {
	timeout = Duration.ofMinutes(3)
	systemProperty 'probe.ric', providers.gradleProperty('ric').isPresent()
}
"""
	}

	protected String[] launchArgs(String... args) {
		def ric = System.getProperty("fish.test.ric")
		def options = args.toList() + ["--configuration-cache"]
		if (ric) options.add("-Pric=" + ric)
		return options
	}
}
