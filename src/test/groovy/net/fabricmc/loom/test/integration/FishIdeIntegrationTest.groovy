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

import groovy.json.JsonSlurper
import spock.lang.Tag

@Tag("fish-runtime")
class FishIdeIntegrationTest extends FishLaunchSpec {
	def "IDE files use Fish main classes and per-side arguments"() {
		given:
		def sound = new File(projectDir, "legacy/sound/random/click.ogg")
		sound.parentFile.mkdirs()
		sound.text = "local"
		new File(projectDir, "build.gradle") << """
loom.runs.create('preview') {
	client()
	runDir 'preview'
	preferGradleTask = false
}
loom.runs.client {
	runDir 'dev 测试'
	programArg '--username'
	programArg 'TestPlayer'
}
"""

		when:
		runBuild("ideaSyncTask", "vscode", "genEclipseRuns", "-PlegacyAssetsDir=legacy")
		def idea = new File(projectDir, ".idea/runConfigurations")
		def vscode = new JsonSlurper().parse(new File(projectDir, ".vscode/launch.json")).configurations
		def client = vscode.find { it.name == "MITE Client" }
		def server = vscode.find { it.name == "MITE Server" }
		def preview = vscode.find { it.name == "MITE Preview" }

		then:
		new File(idea, "MITE_Client.xml").text.contains(":runClient")
		new File(idea, "MITE_Server.xml").text.contains(":runServer")
		new File(idea, "MITE_Preview.xml").text.contains("lwjgl-sdl")
		new File(projectDir, "fish-runtime-test_client.launch").text.contains("lwjgl-sdl")
		!new File(projectDir, "fish-runtime-test_server.launch").text.contains("lwjgl-sdl")
		client.vmArgs.contains("net.xiaoyu233.fml.relaunch.client.Main")
		server.vmArgs.contains("net.xiaoyu233.fml.relaunch.server.Main")
		client.classPaths.any { it.contains("lwjgl-sdl") }
		server.classPaths == null
		client.args.contains("--username TestPlayer")
		!client.args.contains("--username Developer")
		preview.args.contains("--username Developer")
		new File(projectDir, "fish-runtime-test_server.launch").text.contains("run-server")
		new File(projectDir, "dev 测试/resourcepacks/MITE Resource Pack 1.6.4.zip").isFile()
	}
}
