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

import net.fabricmc.loom.util.ZipUtils

abstract class FishFeatureSpec extends FishIntegrationSpec {
	def setupSpec() {
		FileUtils.copyDirectory(new File("src/test/resources/projects/fishFeatures"), projectDir)
		new File(projectDir, "build.gradle").append("\n" + new File(projectDir, "features.gradle").text)
	}

	protected File artifact() {
		new File(projectDir, "build/libs/features-1.0.0.jar")
	}

	protected File consume() {
		FileUtils.copyFile(artifact(), new File(projectDir, "api.jar"))
		runBuild("recordConsumer", "-Pconsume")
		new File(projectDir, "build/classpath.txt").readLines().collect {
			new File(it)
		}.find {
			it.isFile() && ZipUtils.contains(it.toPath(), "features.accesswidener")
		}
	}
}
