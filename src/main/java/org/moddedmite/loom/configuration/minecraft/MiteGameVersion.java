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

package org.moddedmite.loom.configuration.minecraft;

import java.util.StringJoiner;

/** Supported MITE releases and the two upstream versions needed to assemble them. */
public enum MiteGameVersion {
	R196(196, "1.6.4", "1.6.4-R196");

	private final int release;
	private final String minecraftVersion;
	private final String installerVersion;

	MiteGameVersion(int release, String minecraftVersion, String installerVersion) {
		this.release = release;
		this.minecraftVersion = minecraftVersion;
		this.installerVersion = installerVersion;
	}

	public static MiteGameVersion parse(String id) {
		StringJoiner supported = new StringJoiner(", ");

		for (MiteGameVersion version : values()) {
			if (version.id().equals(id)) {
				return version;
			}

			supported.add(version.id());
		}

		throw new IllegalArgumentException("Unsupported MITE game version '" + id + "'. Supported versions: " + supported);
	}

	/** Logical version used for the game cache and intermediary mappings. */
	public String id() {
		return "MITE-" + release;
	}

	public int release() {
		return release;
	}

	public String minecraftVersion() {
		return minecraftVersion;
	}

	public String installerVersion() {
		return installerVersion;
	}
}
