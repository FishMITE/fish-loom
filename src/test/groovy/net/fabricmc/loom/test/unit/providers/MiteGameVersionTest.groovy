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

import org.moddedmite.loom.configuration.minecraft.MiteGameVersion
import spock.lang.Specification

class MiteGameVersionTest extends Specification {
	def "195 uses its numeric installer and never accepts 196"() {
		given:
		def game = MiteGameVersion.parse("195")

		expect:
		game.release() == 195
		game.installerVersion(false) == "195"
		game.installerVersion(true) == "195"
		game.matches("195")
		!game.matches("196")
		!game.matches("MITE-196")
	}

	def "numeric and legacy IDs share a release but use different mapping coordinates"() {
		expect:
		MiteGameVersion.parse("196").id() == "196"
		MiteGameVersion.parse("196").installerVersion() == "196"
		MiteGameVersion.parse("196").matches("MITE-196")
		MiteGameVersion.parse("MITE-196").matches("196")
		!MiteGameVersion.parse("196").matches("197")
	}

	def "MITE-196 resolves the vanilla client and installer independently"() {
		when:
		def version = MiteGameVersion.parse("MITE-196")

		then:
		version.id() == "MITE-196"
		version.release() == 196
		version.minecraftVersion() == "1.6.4"
		version.installerVersion() == "1.6.4-R196"
	}

	def "reject unsupported or noncanonical game version #id"() {
		when:
		MiteGameVersion.parse(id)

		then:
		def error = thrown(IllegalArgumentException)
		error.message.contains("MITE-196")

		where:
		id << [
			"197",
			"0196",
			"R196",
			"MITE-197",
			"1.6.4",
			"1.6.4-R196",
			"MITE-R196",
			"MITE-0196",
			"mite-196",
			"MITE-196+build.1",
			""
		]
	}
}
