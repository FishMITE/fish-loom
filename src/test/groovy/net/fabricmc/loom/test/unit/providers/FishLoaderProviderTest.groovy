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

package net.fabricmc.loom.test.unit.providers

import java.util.jar.JarEntry
import java.util.jar.JarOutputStream

import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.artifacts.Configuration
import org.gradle.testfixtures.ProjectBuilder
import org.moddedmite.loom.FishLoomGradlePlugin
import org.moddedmite.loom.configuration.loader.FishRuntimeLibraries
import org.moddedmite.loom.task.PrepareFishRuntimeTask
import spock.lang.Specification
import spock.lang.TempDir

class FishLoaderProviderTest extends Specification {
	@TempDir
	File home
	Project project
	File loader
	File bridge
	Map metadata

	def setup() {
		project = ProjectBuilder.builder().withGradleUserHomeDir(home).build()
		project.gradle.startParameter.offline = true
		project.pluginManager.apply("fish-loom")
		project.dependencies.add("minecraft", "org.moddedmite:minecraft:MITE-196")
		project.dependencies.add("fishLoader", "org.moddedmite:FishLoader:4.0.0")
		project.dependencies.add("mappings", "org.moddedmite:yarn:MITE-196+build.1:v2")
		def repo = new File(home.canonicalFile, "repo")
		project.repositories.ModdedMITEFishLoader.url = repo
		project.repositories.MavenCentralLWJGL.url = repo
		project.repositories.MavenCentralLWJGL.metadataSources { artifact() }
		def module = new File(repo, "org/moddedmite/FishLoader/4.0.0")
		module.mkdirs()
		new File(module, "FishLoader-4.0.0.pom").text = """
			<project>
				<modelVersion>4.0.0</modelVersion>
				<groupId>org.moddedmite</groupId><artifactId>FishLoader</artifactId><version>4.0.0</version>
				<dependencies><dependency>
					<groupId>org.lwjgl.lwjgl</groupId><artifactId>lwjgl</artifactId><version>2.9.0</version>
				</dependency></dependencies>
			</project>
		"""
		loader = new File(module, "FishLoader-4.0.0.jar")
		bridge = new File(module, "FishLoader-4.0.0-lwjgl3.jar")
		metadata = new JsonSlurper().parse(getClass().getResource("/org/moddedmite/loom/fishloader-4.0.0.json"))
		project.repositories.maven {
			url = repo
			metadataSources { artifact() }
		}
		def modules = metadata.libraries + metadata.legacyLibraries + metadata.lwjgl3.libraries + metadata.lwjgl3.natives.values().flatten() + [
			"it.unimi.dsi:fastutil:8.5.12",
			"org.moddedmite:intermediary:MITE-196:v2",
			"org.moddedmite:yarn:MITE-196+build.1:v2"
		]

		for (String coordinate : modules) {
			def (groupId, name, version, classifier) = coordinate.tokenize(":")
			def directory = new File(repo, groupId.replace(".", "/") + "/$name/$version")
			directory.mkdirs()
			def suffix = classifier ? "-$classifier" : ""
			writeJar(new File(directory, "$name-$version${suffix}.jar"), [:])
		}
	}

	def "setup reads the embedded descriptor once without resolving client artifacts"() {
		given:
		metadata.libraries.add("example:runtime:1.0")
		writeLoader()
		writeBridge(bridge)

		when:
		FishLoomGradlePlugin.setup(project)
		def runtime = project.fishLoom.runtime.get()

		then:
		project.fishLoom.runtime.get().is(runtime)
		runtime.libraries().contains("example:runtime:1.0")
		runtime.game().version() == "MITE-196"
		runtime.mappings().namespace() == "mcp"
		runtime.lwjgl3().natives().size() == 6
		project.configurations.fishLoader.singleFile == loader
		project.configurations.fishLwjgl3Compatibility.state == Configuration.State.UNRESOLVED
		project.configurations.fishLwjgl3.state == Configuration.State.UNRESOLVED
		project.configurations.fishLwjgl3.files.contains(bridge)
		project.configurations.fishLwjgl3.files.size() == 5
	}

	def "legacy LWJGL remains compile only"() {
		given:
		project.fishLoom.legacyLwjglCompile.set(true)
		writeLoader()

		when:
		FishLoomGradlePlugin.setup(project)
		def configs = project.configurations

		then:
		configs.compileOnly.dependencies.findAll {
			it.group == "org.lwjgl.lwjgl"
		}.collect {
			it.name
		}.sort() == ["lwjgl", "lwjgl_util"]
		!configs.runtimeClasspath.allDependencies.any {
			it.group == "org.lwjgl.lwjgl"
		}
		configs.fishLwjgl3.state == Configuration.State.UNRESOLVED
	}

	def "client compile libraries expose the bridge and sound without natives or server graphics"() {
		given:
		project.fishLoom.clientCompileLibraries.set(true)
		writeLoader()
		writeBridge(bridge)

		when:
		FishLoomGradlePlugin.setup(project)
		def configs = project.configurations
		def files = configs.resolvable("probeCompileOnly") {
			extendsFrom(configs.compileOnly)
			exclude group: "org.jetbrains", module: "annotations"
		}.get().files

		then:
		files.contains(bridge)
		files.any { it.name.startsWith("lwjgl-opengl-") }
		files.any { it.name.startsWith("soundsystem-") }
		!files.any { it.name.contains("-natives-") }
		configs.fishLwjgl3Natives.state == Configuration.State.UNRESOLVED
		!configs.fishRuntimeLibraries.files.any {
			it == bridge || it.name.startsWith("lwjgl-")
		}
	}

	def "the client can supply a local compatibility JAR when the repository lacks the classifier"() {
		given:
		writeLoader()
		def local = new File(home.canonicalFile, "local.jar")
		writeBridge(local)
		project.dependencies.add("fishLwjgl3Compatibility", project.files(local))

		when:
		FishLoomGradlePlugin.setup(project)

		then:
		project.configurations.fishLwjgl3.files.contains(local)
	}

	def "reject a Maven bridge for a different loader version even if its classes are valid"() {
		given:
		writeLoader()
		def other = new File(loader.parentFile.parentFile, "4.0.1")
		other.mkdirs()
		writeBridge(new File(other, "FishLoader-4.0.1-lwjgl3.jar"))
		new File(other, "FishLoader-4.0.1.pom").text = new File(loader.parentFile, "FishLoader-4.0.0.pom").text.replace("<version>4.0.0", "<version>4.0.1")
		project.dependencies.add("fishLwjgl3Compatibility", "org.moddedmite:FishLoader:4.0.1:lwjgl3")
		FishLoomGradlePlugin.setup(project)

		when:
		project.configurations.fishLwjgl3.resolve()

		then:
		def error = thrown(GradleException)
		messages(error).contains("FishLoader:4.0.0:lwjgl3")
		messages(error).contains("Resolved org.moddedmite:FishLoader:4.0.1")
	}

	def "shared runtime includes nontransitive FastUtil with legacy=#legacy"() {
		given:
		writeLoader()
		project.fishLoom.useLegacyLibraries.set(legacy)

		when:
		FishLoomGradlePlugin.setup(project)
		def configs = project.configurations
		def libraries = configs.fishRuntimeLibraries
		def expected = metadata.libraries + [
			"it.unimi.dsi:fastutil:8.5.12"
		] + (legacy ? metadata.legacyLibraries : [])

		then:
		libraries.allDependencies.collect {
			"$it.group:$it.name:$it.version".toString()
		}.toSet() == expected.toSet()
		libraries.allDependencies.every {
			!it.transitive && it.versionConstraint.strictVersion == it.version
		}
		libraries.files.size() == expected.size()
		configs.minecraftRuntimeLibraries.files == libraries.files
		configs.fishLwjgl3Compatibility.state == Configuration.State.UNRESOLVED
		configs.fishLwjgl3.state == Configuration.State.UNRESOLVED
		configs.fishLwjgl3Natives.state == Configuration.State.UNRESOLVED

		where:
		legacy << [false, true]
	}

	def "native configuration resolves only the host classifiers without the bridge"() {
		given:
		writeLoader()
		def platform = FishRuntimeLibraries.nativePlatform(System.getProperty("os.name"), System.getProperty("os.arch"))

		when:
		FishLoomGradlePlugin.setup(project)
		def configs = project.configurations
		def natives = configs.fishLwjgl3Natives.files

		then:
		natives.size() == 4
		natives.every { it.name.endsWith("-natives-" + platform + ".jar") }
		configs.fishLwjgl3Compatibility.state == Configuration.State.UNRESOLVED
		configs.fishLwjgl3.state == Configuration.State.UNRESOLVED
	}

	def "server setup needs no compatibility JAR and invalid client inputs never enable LWJGL 2"() {
		given:
		writeLoader()
		project.dependencies.add("fishLwjgl3Compatibility", project.files(loader))

		when:
		FishLoomGradlePlugin.setup(project)

		then:
		project.configurations.fishLwjgl3Compatibility.state == Configuration.State.UNRESOLVED

		when:
		project.configurations.fishLwjgl3.resolve()

		then:
		def error = thrown(GradleException)
		messages(error).contains("org/lwjglx/opengl/Display.class")
	}

	def "reject #problem before downloading Minecraft"() {
		given:
		change(metadata)
		writeLoader()

		when:
		FishLoomGradlePlugin.setup(project)

		then:
		def error = thrown(Exception)
		messages(error).contains(expected)
		project.configurations.miteInstaller.state == Configuration.State.UNRESOLVED
		project.configurations.fishLwjgl3Compatibility.state == Configuration.State.UNRESOLVED

		where:
		problem | change | expected
		"schema" | { it.schemaVersion = 2 } | "schema 1"
		"wrong loader" | { it.loaderVersion = "4.0.1" } | "loaderVersion"
		"wrong backend" | {
			it.graphics = [backend: "lwjgl2", windowSystem: "sdl3"]
		} | "LWJGL 3 with SDL3"
		"false named claim" | {
			it.capabilities = [namedDevelopment: true]
		} | "RuntimeNamespace.class"
		"missing Mixin version" | {
			it.mixin = [group: "org.spongepowered"]
		} | "Mixin group or version"
		"wrong game" | { it.game.release = 197 } | "MITE-196"
		"wrong Java" | { it.javaVersion = 26 } | "javaVersion"
		"Yarn names" | { it.mappings.namespace = "named" } | "MCP"
		"missing access widener" | { it.accessWidener = "unknown.aw" } | "unknown.aw"
		"missing server" | {
			it.mainClass.server = "unknown.Server"
		} | "unknown/Server.class"
		"wrong bridge" | {
			it.lwjgl3.compatibility = "org.moddedmite:FishLoader:4.0.1:lwjgl3"
		} | "classifier"
		"LWJGL 2" | {
			it.libraries.add("org.lwjgl.lwjgl:lwjgl:2.9.0")
		} | "Unsupported legacy"
		"JInput" | {
			it.legacyLibraries.add("net.java.jinput:jinput:2.0.5")
		} | "Unsupported legacy"
		"duplicate" | {
			it.libraries.add(it.bundledLibraries.first())
		} | "Duplicate runtime module"
		"dynamic version" | {
			it.libraries.add("foo:bar:1.+")
		} | "Invalid runtime coordinate"
		"missing SDL" | {
			it.lwjgl3.libraries.removeAll {
				it.contains("lwjgl-sdl")
			}
		} | "SDL3"
		"wrong natives" | {
			it.lwjgl3.natives.linux = it.lwjgl3.natives.windows
		} | "natives for linux"
	}

	def "preparing runtime artifacts writes stable checksums and identifies broken jars"() {
		given:
		writeLoader()
		writeBridge(bridge)
		def task = project.tasks.register("checkRuntimeFiles", PrepareFishRuntimeTask).get()
		def report = new File(home, "reports/runtime.sha256")
		task.report.set(report)
		task.artifacts.from(loader, bridge)

		when:
		task.prepare()
		def first = report.text
		task.artifacts.setFrom(bridge, loader)
		task.prepare()

		then:
		report.text == first
		report.readLines().size() == 2
		report.readLines().every {
			it ==~ /[a-f0-9]{64}  FishLoader-4\.0\.0(-lwjgl3)?\.jar/
		}

		when:
		bridge.text = "broken"
		task.prepare()

		then:
		def error = thrown(IOException)
		error.message.contains(bridge.name)
	}

	def "only the original Maven binary qualifies for the descriptor fallback"() {
		given:
		writeLoader(false)

		when:
		FishLoomGradlePlugin.setup(project)

		then:
		def error = thrown(Exception)
		messages(error).contains("Missing META-INF/fishloader/runtime.json")
	}

	private void writeLoader(boolean includeMetadata = true) {
		def entries = [
			"mappings.tiny",
			"fishmodloader.accesswidener",
			"net/xiaoyu233/fml/relaunch/client/Main.class",
			"net/xiaoyu233/fml/relaunch/server/Main.class",
			"net/xiaoyu233/fml/classloading/Lwjgl3Transformer.class"
		].collectEntries { [(it): "fixture"] }

		if (includeMetadata) {
			entries["META-INF/fishloader/runtime.json"] = JsonOutput.toJson(metadata)
		}

		writeJar(loader, entries)
	}

	private static void writeBridge(File file) {
		def types = [
			"opengl/Display",
			"opengl/DisplayMode",
			"opengl/PixelFormat",
			"LWJGLException",
			"Sys",
			"opengl/GL11Compat",
			"input/Keyboard",
			"input/Mouse",
			"openal/AL",
			"util/glu/GLU"
		]
		writeJar(file, types.collectEntries {
			[("org/lwjglx/" + it + ".class"): "fixture"]
		})
	}

	private static void writeJar(File file, Map entries) {
		new JarOutputStream(file.newOutputStream()).withCloseable { jar ->
			entries.each { path, contents ->
				jar.putNextEntry(new JarEntry(path))
				jar.write(contents.getBytes("UTF-8"))
				jar.closeEntry()
			}
		}
	}

	private static String messages(Throwable error) {
		return error.message + (error.cause ? messages(error.cause) : "")
	}
}
