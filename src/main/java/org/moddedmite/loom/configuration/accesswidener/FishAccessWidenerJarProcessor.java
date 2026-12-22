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

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;

import javax.inject.Inject;

import com.google.gson.JsonObject;
import org.gradle.api.Project;
import org.gradle.api.file.RegularFileProperty;
import org.moddedmite.loom.configuration.mods.FishModMetadata;

import net.fabricmc.classtweaker.api.ClassTweakerReader;
import net.fabricmc.loom.LoomGradleExtension;
import net.fabricmc.loom.api.processor.SpecContext;
import net.fabricmc.loom.configuration.accesswidener.AccessWidenerEntry;
import net.fabricmc.loom.configuration.accesswidener.AccessWidenerJarProcessor;
import net.fabricmc.loom.configuration.accesswidener.ModAccessWidenerEntry;
import net.fabricmc.loom.task.RemapJarTask;
import net.fabricmc.loom.task.ValidateAccessWidenerTask;
import net.fabricmc.loom.util.fmj.FabricModJson;
import net.fabricmc.loom.util.fmj.FabricModJsonFactory;
import net.fabricmc.loom.util.fmj.FabricModJsonHelpers;
import net.fabricmc.loom.util.fmj.FabricModJsonSource;

public class FishAccessWidenerJarProcessor extends AccessWidenerJarProcessor {
	private final FabricModJson loader;

	@Inject
	public FishAccessWidenerJarProcessor(boolean transitive, RegularFileProperty local, Path jar, String widener) {
		super("fish-loom:access-widener", transitive, local);
		var json = new JsonObject();
		json.addProperty("schemaVersion", 1);
		json.addProperty("id", "fishloader");
		json.addProperty("accessWidener", widener);
		loader = FabricModJsonFactory.create(json, new FishModMetadata.ProductionSource(jar, widener));
	}

	@Override
	public Spec buildSpec(SpecContext context) {
		var entries = new ArrayList<AccessWidenerEntry>(ModAccessWidenerEntry.readAll(loader, false));
		Spec other = super.buildSpec(context);

		if (other != null) {
			entries.addAll(other.accessWideners());
		}

		return new Spec(entries);
	}

	public static void configureLocal(Project project) {
		var property = LoomGradleExtension.get(project).getAccessWidenerPath();

		for (var mod : FabricModJsonHelpers.getModsInProject(project)) {
			for (String path : mod.getClassTweakers().keySet()) {
				var source = mod.getSource();

				if (path.isBlank() || path.startsWith("/") || path.contains("\\") || Path.of(path).normalize().startsWith("..")) {
					throw new IllegalArgumentException("Invalid access widener path for " + mod.getId() + ": " + path);
				}

				try {
					Path file = source instanceof FabricModJsonSource.SourceSetSource roots
							? roots.resolve(path) : ((FabricModJsonSource.DirectorySource) source).directoryPath().resolve(path);

					if (!"named".equals(ClassTweakerReader.readHeader(source.read(path)).getNamespace())) {
						throw new IllegalArgumentException("Expected named access widener for " + mod.getId() + " in " + path);
					}

					property.convention(project.getLayout().file(project.provider(file::toFile)));
					var validation = project.getTasks().named("validateAccessWidener", ValidateAccessWidenerTask.class);
					validation.configure(task -> task.getModId().set(mod.getId()));
					project.getTasks().withType(RemapJarTask.class).configureEach(task -> task.dependsOn(validation));

					if (!property.get().getAsFile().equals(file.toFile())) {
						throw new IllegalArgumentException("Conflicting accessWidenerPath for " + mod.getId() + " in " + path);
					}
				} catch (IOException e) {
					throw new UncheckedIOException("Missing access widener for " + mod.getId() + " in " + path, e);
				}
			}
		}
	}
}
