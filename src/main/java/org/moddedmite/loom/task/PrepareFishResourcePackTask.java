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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.zip.ZipFile;

import org.gradle.api.DefaultTask;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;

@DisableCachingByDefault(because = "The resource pack can be replaced by the user")
public abstract class PrepareFishResourcePackTask extends DefaultTask {
	private static final String PACK = "MITE Resource Pack 1.6.4";

	@InputFiles
	@PathSensitive(PathSensitivity.NONE)
	public abstract ConfigurableFileCollection getInstaller();

	@Internal
	public abstract DirectoryProperty getDirectory();

	public PrepareFishResourcePackTask() {
		onlyIf("No existing R196 resource pack", task -> {
			var dir = getDirectory().get().getAsFile().toPath();
			return Files.notExists(dir.resolve(PACK)) && Files.notExists(dir.resolve(PACK + ".zip"));
		});
	}

	@TaskAction
	public void prepare() throws IOException {
		var dir = getDirectory().get().getAsFile().toPath();
		Files.createDirectories(dir);

		try (var zip = new ZipFile(getInstaller().getSingleFile())) {
			var entry = zip.getEntry("MITE 1.6.4 Installation Files/1.6.4-MITE/" + PACK + ".zip");

			if (entry == null) {
				throw new IOException("R196 installer is missing " + PACK);
			}

			var temp = Files.createTempFile(dir, ".mite-", ".part");

			try (var stream = zip.getInputStream(entry)) {
				Files.copy(stream, temp, StandardCopyOption.REPLACE_EXISTING);

				try (var pack = new ZipFile(temp.toFile())) {
					if (pack.size() == 0) {
						throw new IOException("Empty " + PACK);
					}
				}

				Files.move(temp, dir.resolve(PACK + ".zip"));
			} finally {
				Files.deleteIfExists(temp);
			}
		}
	}
}
