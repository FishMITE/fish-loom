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

package net.fabricmc.loom.test.unit

import org.gradle.api.GradleException
import org.gradle.api.InvalidUserDataException
import org.gradle.api.artifacts.Configuration
import org.gradle.jvm.toolchain.JavaLanguageVersion
import org.gradle.testfixtures.ProjectBuilder
import org.moddedmite.loom.FishLoomGradlePlugin
import org.moddedmite.loom.api.FishLoomExtension
import org.moddedmite.loom.configuration.mappings.MiteIntermediaryMappingsProvider
import org.moddedmite.loom.configuration.mappings.MiteMappings
import spock.lang.Specification

import net.fabricmc.loom.configuration.providers.minecraft.MinecraftJarConfiguration

class FishLoomPluginTest extends Specification {
	def "datagen is opt-in and uses separate tasks"() {
		given:
		def project = ProjectBuilder.builder().build()
		project.pluginManager.apply("fish-loom")
		assert !project.tasks.names.contains("runData")

		when:
		project.fishLoom.dataGeneration { modId = "example" }

		then:
		project.sourceSets.names.contains("datagen")
		project.tasks.checkServerDataRegistration.args == ["server", "example"]
		project.tasks.checkClientDataRegistration.args == ["client", "example"]
		project.tasks.checkDataRegistration.dependsOn.containsAll([
			"checkServerDataRegistration",
			"checkClientDataRegistration"
		])
		project.tasks.runData.args.containsAll([
			"--server",
			"--client",
			"--mod",
			"example"
		])
		project.tasks.runData.dependsOn.containsAll([
			"generateMainServerData",
			"generateMainClientData"
		])
		project.tasks.generateMainServerData.workingDir != project.tasks.generateMainClientData.workingDir
		project.tasks.generateMainServerData.systemProperties["fish.runtimeNamespace"] == "named"
		project.tasks.generateMainClientData.systemProperties["fish.lwjgl3"] == "true"
		!project.tasks.generateMainServerData.systemProperties.containsKey("fish.lwjgl3")
		project.tasks.generateCheckServerData.systemProperties["fabric.development"] == "true"
		project.tasks.generateCheckServerData.args.contains("--validate")
		project.tasks.generateCheckServerData.workingDir != project.tasks.generateMainServerData.workingDir
		project.tasks.runServerData.args.contains("--server")
		project.tasks.runClientData.args.contains("--client")
		project.tasks.checkGeneratedResources.args.contains("--validate")
		project.tasks.processResources.dependsOn.contains("runData")
	}

	def "fish-loom adds lazy MITE inputs to the remapping plugin"() {
		given:
		def project = ProjectBuilder.builder().build()

		when:
		project.pluginManager.apply("fish-loom")
		project.dependencies.add("minecraft", "org.moddedmite:minecraft:196")
		project.dependencies.add("fishLoader", "org.moddedmite:FishLoader:4.0.0")
		project.dependencies.add("mappings", "org.moddedmite:yarn:196+build.1:v2")
		def fish = project.extensions.getByType(FishLoomExtension)
		def loom = project.extensions.getByName("loom")
		loom.runs.create("secondClient") { client() }
		FishLoomGradlePlugin.prepare(project)

		then:
		project.pluginManager.hasPlugin("net.fabricmc.fabric-loom-remap")
		project.tasks.names.containsAll([
			"remapJar",
			"prepareFishClientRuntime",
			"prepareFishServerRuntime",
			"runClient",
			"runServer"
		])
		project.repositories.ModdedMITEFishLoader.url.toString() == "https://maven.limingzxc.top/repository/maven-public/"
		project.repositories.ModdedMITEMappings.url == project.repositories.ModdedMITEFishLoader.url
		project.repositories.ModdedMITEInstallers.url.toString() == "https://maven.limingzxc.top/repository/maven-releases/"
		project.java.toolchain.languageVersion.get().asInt() == 25
		loom.minecraftJarConfiguration.get() == MinecraftJarConfiguration.MERGED
		loom.productionNamespace.get() == "intermediary"
		loom.useIntermediateMappings.get()
		loom.intermediateMappingsProvider instanceof MiteIntermediaryMappingsProvider
		loom.runs.client.systemProperties.get()["fish.lwjgl3"] == "true"
		loom.runs.secondClient.systemProperties.get()["fish.lwjgl3"] == "true"
		loom.runs.client.systemProperties.get()["fish.runtimeNamespace"] == "named"
		loom.runs.server.systemProperties.get()["fish.runtimeNamespace"] == "named"
		loom.runs.server.systemProperties.get()["fabric.development"] == "true"
		!loom.runs.server.systemProperties.get().containsKey("fish.lwjgl3")
		fish.gameVersion.get().id() == "196"
		fish.loaderVersion.get() == "4.0.0"
		!fish.useLegacyLibraries.get()
		project.configurations.mappings.dependencies.first().artifacts.first().classifier == "v2"

		and:
		def configs = project.configurations
		def inputs = [
			configs.fishLoader,
			configs.miteInstaller,
			configs.miteIntermediary,
			configs.fishRuntimeLibraries,
			configs.fishLegacyLibraries,
			configs.fishLwjgl3,
			configs.fishLwjgl3Compatibility,
			configs.fishLwjgl3Natives
		]
		inputs.every {
			it.canBeResolved && !it.canBeConsumed && !it.transitive && it.state == Configuration.State.UNRESOLVED
		}
		configs.fishLwjgl3.excludeRules*.group.toSet() == [
			"org.lwjgl.lwjgl",
			"net.java.jinput"
		] as Set
		configs.runtimeClasspath.hierarchy.intersect(inputs) == [configs.fishRuntimeLibraries] as Set
		configs.apiElements.hierarchy.intersect(inputs).empty
		configs.runtimeElements.hierarchy.intersect(inputs).empty
		!configs.apiElements.hierarchy.contains(configs.fishLoaderNamed)
		!configs.runtimeElements.hierarchy.contains(configs.fishLoaderNamed)
		configs.fishLoaderNamed.state == Configuration.State.UNRESOLVED
	}

	def "require a single explicit mapping input"() {
		given:
		def project = ProjectBuilder.builder().build()
		project.pluginManager.apply("fish-loom")
		def config = project.configurations.mappings

		when:
		MiteMappings.checkDependency(config, "196")

		then:
		thrown(InvalidUserDataException)

		when:
		project.dependencies.add("mappings", project.files("custom.tiny"))
		MiteMappings.checkDependency(config, "196")

		then:
		config.state == Configuration.State.UNRESOLVED

		when:
		project.dependencies.add("mappings", "org.moddedmite:mcp:196+build.1:v2")
		MiteMappings.checkDependency(config, "196")

		then:
		thrown(InvalidUserDataException)
	}

	def "accept #notation without resolving the dependency"() {
		given:
		def project = ProjectBuilder.builder().build()
		project.pluginManager.apply("fish-loom")
		project.dependencies.add("mappings", notation)

		when:
		MiteMappings.checkDependency(project.configurations.mappings, "196")

		then:
		project.configurations.mappings.state == Configuration.State.UNRESOLVED

		where:
		notation << [
			"org.moddedmite:mcp:196+build.1:v2",
			"com.example:community:2.1",
			"org.moddedmite:yarn:196+build.2:v2",
			"org.moddedmite:intermediary:196:v2"
		]
	}

	def "reject invalid MITE dependency #notation before resolution"() {
		given:
		def project = ProjectBuilder.builder().build()
		project.pluginManager.apply("fish-loom")
		project.dependencies.add("mappings", notation)

		when:
		MiteMappings.checkDependency(project.configurations.mappings, "196")

		then:
		thrown(InvalidUserDataException)
		project.configurations.mappings.state == Configuration.State.UNRESOLVED

		where:
		notation << [
			"org.moddedmite:intermediary:197:v2",
			"org.moddedmite:intermediary:196",
			"org.moddedmite:mcp:195+build.1:v2",
			"org.moddedmite:yarn:197+build.1:v2",
			"org.moddedmite:yarn:1.6.4-R196+build.1:v2",
			"org.moddedmite:yarn:196+build.0:v2",
			"org.moddedmite:yarn:196+build.1:v1",
			"org.moddedmite:yarn:196+build.1"
		]
	}

	def "legacy libraries can be enabled without adding client graphics to the shared runtime"() {
		given:
		def project = ProjectBuilder.builder().build()
		project.pluginManager.apply("fish-loom")
		project.dependencies.add("minecraft", "org.moddedmite:minecraft:196")
		project.dependencies.add("fishLoader", "org.moddedmite:FishLoader:4.0.0")
		project.fishLoom.useLegacyLibraries.set(true)

		when:
		FishLoomGradlePlugin.prepare(project)

		then:
		def configs = project.configurations
		configs.runtimeClasspath.hierarchy.contains(configs.fishLegacyLibraries)
		!configs.runtimeClasspath.hierarchy.contains(configs.fishLwjgl3)
		!configs.runtimeClasspath.hierarchy.contains(configs.fishLwjgl3Natives)
	}

	def "validate the Java toolchain and client backend before setting up the game"() {
		given:
		def project = ProjectBuilder.builder().build()
		project.pluginManager.apply("fish-loom")
		project.dependencies.add("minecraft", "org.moddedmite:minecraft:196")
		project.dependencies.add("fishLoader", "org.moddedmite:FishLoader:4.0.0")

		when:
		project.java.toolchain.languageVersion.set(JavaLanguageVersion.of(21))
		FishLoomGradlePlugin.prepare(project)

		then:
		def javaError = thrown(InvalidUserDataException)
		javaError.message.contains("Java 25")

		when:
		project.java.toolchain.languageVersion.set(JavaLanguageVersion.of(25))
		project.loom.runs.client.systemProperties.put("fish.lwjgl3", "false")
		FishLoomGradlePlugin.prepare(project)

		then:
		def clientError = thrown(InvalidUserDataException)
		clientError.message.contains("LWJGL 3")
	}

	def "accept #config with #artifact for 4.0.1"() {
		given:
		def project = ProjectBuilder.builder().build()
		project.pluginManager.apply("fish-loom")
		project.dependencies.add(config, "org.moddedmite:${artifact}:4.0.1")

		expect:
		project.fishLoom.loaderVersion.get() == "4.0.1"
		project.configurations.fishloader.allDependencies*.name == [artifact]

		where:
		config       | artifact
		"fishloader" | "fishloader"
		"fishLoader" | "FishLoader"
		"fishloader" | "FishLoader"
		"fishLoader" | "fishloader"
	}

	def "reject ambiguous FishLoader input #version before resolution"() {
		given:
		def project = ProjectBuilder.builder().build()
		project.pluginManager.apply("fish-loom")
		project.dependencies.add("fishLoader", "org.moddedmite:FishLoader:" + version)

		when:
		project.fishLoom.loaderVersion.get()

		then:
		def error = thrown(InvalidUserDataException)
		error.message.contains(expected)
		project.configurations.fishLoader.state == Configuration.State.UNRESOLVED

		where:
		version           | expected
		"4.+"             | "fixed"
		"latest.release"  | "fixed"
		"[4.0,5.0)"       | "fixed"
		"4.0.1:lwjgl3"    | "classifier"
	}

	def "invalid Fish dependency declarations fail before resolution"() {
		given:
		def project = ProjectBuilder.builder().build()
		project.pluginManager.apply("fish-loom")
		project.dependencies.add("minecraft", "com.mojang:minecraft:1.6.4")
		project.dependencies.add("fishLoader", "org.moddedmite:FishLoader:4.0.0")
		project.dependencies.add("fishloader", "org.moddedmite:fishloader:4.0.1")

		when:
		project.fishLoom.gameVersion.get()

		then:
		def gameError = thrown(InvalidUserDataException)
		gameError.message.contains("org.moddedmite:minecraft")

		when:
		project.fishLoom.loaderVersion.get()

		then:
		def loaderError = thrown(InvalidUserDataException)
		loaderError.message.contains("org.moddedmite:FishLoader")
	}

	def "Fabric plugin #id keeps its original configuration"() {
		given:
		def project = ProjectBuilder.builder().build()

		when:
		project.pluginManager.apply(id)

		then:
		project.extensions.findByName("fishLoom") == null
		project.repositories.findByName("ModdedMITEInstallers") == null
		project.repositories.findByName("ModdedMITEFishLoader") == null
		!project.configurations.names.contains("fishLoader")
		!project.tasks.names.contains("prepareFishClientRuntime")
		!project.tasks.names.contains("prepareFishServerRuntime")
		project.configurations.names.contains("mappings") == remap
		!project.loom.runs.client.systemProperties.get().containsKey("fish.lwjgl3")

		where:
		id                               | remap
		"net.fabricmc.fabric-loom-remap" | true
		"net.fabricmc.fabric-loom"       | false
	}

	def "fish-loom refuses a no-remap project"() {
		given:
		def project = ProjectBuilder.builder().build()
		project.pluginManager.apply("net.fabricmc.fabric-loom")

		when:
		project.pluginManager.apply("fish-loom")

		then:
		def failure = thrown(GradleException)
		failure.cause.message.contains("requires remapping")
	}
}
