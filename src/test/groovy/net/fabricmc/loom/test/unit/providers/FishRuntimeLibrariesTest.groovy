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

import org.gradle.api.InvalidUserDataException
import org.moddedmite.loom.configuration.loader.FishRuntimeLibraries
import spock.lang.Specification

class FishRuntimeLibrariesTest extends Specification {
	def "select only #platform natives on #os #arch"() {
		expect:
		FishRuntimeLibraries.nativePlatform(os, arch) == platform

		where:
		os            | arch      | platform
		"Mac OS X"    | "x86_64"  | "macos"
		"Mac OS X"    | "aarch64" | "macos-arm64"
		"Darwin"      | "arm64"   | "macos-arm64"
		"Linux"       | "amd64"   | "linux"
		"linux"       | "aarch64" | "linux-arm64"
		"Windows 11"  | "AMD64"   | "windows"
		"Windows 10"  | "ARM64"   | "windows-arm64"
	}

	def "unsupported #os #arch never falls back to linux or x86-64"() {
		when:
		FishRuntimeLibraries.nativePlatform(os, arch)

		then:
		thrown(InvalidUserDataException)

		where:
		os        | arch
		"FreeBSD" | "amd64"
		"Linux"   | "riscv64"
		"Linux"   | "armv7"
		"Windows" | "x86"
	}
}
