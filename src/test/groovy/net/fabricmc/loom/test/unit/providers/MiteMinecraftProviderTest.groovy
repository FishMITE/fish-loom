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

import org.gradle.api.Project
import org.gradle.api.artifacts.Configuration
import org.gradle.testfixtures.ProjectBuilder
import org.moddedmite.loom.FishLoomGradlePlugin
import org.moddedmite.loom.configuration.minecraft.MiteMinecraftProvider
import spock.lang.Specification
import spock.lang.TempDir

import net.fabricmc.loom.api.mappings.layered.MappingsNamespace
import net.fabricmc.loom.configuration.ConfigContextImpl
import net.fabricmc.loom.configuration.providers.minecraft.MinecraftMetadataProvider

class MiteMinecraftProviderTest extends Specification {
	@TempDir
	File home
	Project project
	File cache
	File installer

	def setup() {
		project = ProjectBuilder.builder().withGradleUserHomeDir(home).build()
		project.gradle.startParameter.offline = true
		project.pluginManager.apply("fish-loom")
		project.dependencies.add("minecraft", "org.moddedmite:minecraft:MITE-196")
		project.dependencies.add("fishLoader", "org.moddedmite:FishLoader:4.0.0")
		cache = project.loom.files.userCache
		assert cache.toPath().startsWith(home.canonicalFile.toPath())
		new File(cache, "mojang_versions_manifest.json").text = '{"versions":[{"id":"1.6.4","url":"https://example.invalid/info.json"}]}'
		def repo = new File(home.canonicalFile, "repo")
		project.repositories.ModdedMITEInstallers.url = repo
		installer = new File(repo, "org/moddedmite/mite-installer/1.6.4-R196/mite-installer-1.6.4-R196.zip")
		installer.parentFile.mkdirs()
		installer.text = "installer"
	}

	def "MITE exposes one official game without vanilla natives and keeps the vanilla metadata intact"() {
		when:
		def provider = createProvider("1.6.4")
		provider.provideLibraries()

		then:
		provider.minecraftVersion() == "MITE-196"
		provider.officialNamespace == MappingsNamespace.OFFICIAL
		provider.minecraftJars == [
			new File(cache, "MITE-196/minecraft-mite.jar").toPath()
		]
		provider.minecraftClientJar.toPath() == provider.mergedJar
		provider.versionInfo.id() == "1.6.4"
		provider.versionInfo.assetIndex().id() == "legacy"
		provider.versionInfo.libraries().empty
		!provider.versionInfo.hasNativesToExtract()
		project.loom.metadataProvider.versionMeta.hasNativesToExtract()
		project.configurations.miteInstaller.state == Configuration.State.UNRESOLVED
	}

	def "an invalid client cannot overwrite the cache and no vanilla server is requested"() {
		given:
		def provider = createProvider("1.6.4")
		provider.file("minecraft-client.jar").text = "invalid client"
		provider.mergedJar.toFile().text = "previous output"

		when:
		provider.provide()

		then:
		def error = thrown(IOException)
		error.message.contains("Minecraft 1.6.4 client")
		project.configurations.miteInstaller.singleFile == installer
		project.configurations.fishLoader.state == Configuration.State.UNRESOLVED
		provider.mergedJar.toFile().text == "previous output"
		!provider.file("minecraft-server.jar").exists()
		!provider.file("minecraft-merged.jar").exists()
	}

	def "wrong vanilla metadata fails before resolving the installer"() {
		when:
		createProvider("1.6.3")

		then:
		def error = thrown(IllegalArgumentException)
		error.message.contains("MITE-196 requires Minecraft 1.6.4 client metadata")
		project.configurations.miteInstaller.state == Configuration.State.UNRESOLVED
	}

	private MiteMinecraftProvider createProvider(String id) {
		def game = FishLoomGradlePlugin.prepare(project)
		def context = new ConfigContextImpl(project, null, project.loom)
		def metadata = MinecraftMetadataProvider.create(context, game.minecraftVersion())
		new File(cache, "1.6.4/mojang_minecraft_info.json").text = """
			{
				"id":"${id}", "releaseTime":"2013-09-19T15:52:37+00:00", "assetIndex":{"id":"legacy"},
				"libraries":[{"name":"org.lwjgl.lwjgl:lwjgl-platform:2.9.0","natives":{"osx":"natives-osx"}}],
				"downloads":{"client":{"url":"https://example.invalid/client.jar","sha1":"1703704407101cf72bd88e68579e3696ce733ecd"}}
			}
		"""
		project.loom.setMetadataProvider(metadata)
		return new MiteMinecraftProvider(metadata, context, game)
	}
}
