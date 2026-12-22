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

package org.moddedmite.loom.configuration.mappings;

import java.io.File;
import java.nio.file.Path;

import org.gradle.api.Project;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.provider.ValueSource;
import org.gradle.api.provider.ValueSourceParameters;

import net.fabricmc.loom.util.Checksum;

/** Recheck local Maven inputs and Loom outputs even when Gradle treats its user cache as immutable. */
public abstract class MiteMappingFingerprint implements ValueSource<String, MiteMappingFingerprint.Parameters> {
	public interface Parameters extends ValueSourceParameters {
		ConfigurableFileCollection getFiles();
	}

	public static String of(Project project, Path... paths) {
		return project.getProviders().of(MiteMappingFingerprint.class, spec -> spec.getParameters().getFiles().from((Object[]) paths)).get();
	}

	@Override
	public String obtain() {
		var files = getParameters().getFiles();

		for (File file : files) {
			if (!file.isFile()) {
				return "missing";
			}
		}

		return Checksum.of(files).sha256().hex();
	}
}
