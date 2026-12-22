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

package org.moddedmite.loom.configuration.accesswidener;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

import net.fabricmc.classtweaker.api.ClassTweakerReader;

public final class FishAccessWidener {
	private static final Pattern HEADER = Pattern.compile("\\A(accessWidener[ \\t]+v[12][ \\t]+)(named|intermediary)(?=\\s|$)");

	private FishAccessWidener() {
	}

	// Legacy 4.0.0 labels MCP as named. Only call on a known production artifact.
	public static byte[] production(byte[] bytes) {
		return header(bytes, "intermediary");
	}

	public static byte[] legacy(byte[] bytes) {
		return header(bytes, "named");
	}

	private static byte[] header(byte[] bytes, String namespace) {
		var matcher = HEADER.matcher(new String(bytes, StandardCharsets.UTF_8));

		if (!matcher.find()) {
			throw new IllegalArgumentException("Expected Fish accessWidener v1/v2 named or intermediary, found " + ClassTweakerReader.readHeader(bytes).getNamespace());
		}

		return matcher.replaceFirst("$1" + namespace).getBytes(StandardCharsets.UTF_8);
	}
}
