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

package org.moddedmite.loom.task;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.zip.ZipFile;

import org.gradle.api.DefaultTask;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;

import net.fabricmc.loom.util.Checksum;

/** Warm Gradle's dependency cache without launching the game or copying game files into the project. */
@DisableCachingByDefault(because = "Checks files in the local Gradle and Loom caches")
public abstract class PrepareFishRuntimeTask extends DefaultTask {
	@InputFiles
	@PathSensitive(PathSensitivity.NAME_ONLY)
	public abstract ConfigurableFileCollection getArtifacts();

	@OutputFile
	public abstract RegularFileProperty getReport();

	@TaskAction
	public void prepare() throws IOException {
		var checksums = new ArrayList<String>();

		for (File file : getArtifacts()) {
			if (!file.isFile()) {
				throw new IOException("Missing Fish runtime artifact: " + file);
			}

			try (var jar = new ZipFile(file)) {
				if (jar.size() == 0) {
					throw new IOException("Empty JAR");
				}
			} catch (IOException e) {
				throw new IOException("Invalid Fish runtime artifact " + file + ". Refresh dependencies online and retry.", e);
			}

			checksums.add(Checksum.of(file).sha256().hex() + "  " + file.getName());
		}

		Collections.sort(checksums);
		var output = getReport().get().getAsFile().toPath();
		Files.createDirectories(output.getParent());
		Files.writeString(output, String.join("\n", checksums) + "\n");
		getLogger().lifecycle("Verified {} Fish runtime artifacts. Checksums: {}", checksums.size(), output);
	}
}
