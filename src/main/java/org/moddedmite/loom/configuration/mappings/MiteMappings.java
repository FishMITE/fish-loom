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

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.gradle.api.InvalidUserDataException;
import org.gradle.api.Project;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.artifacts.ExternalModuleDependency;
import org.jspecify.annotations.Nullable;
import org.moddedmite.loom.FishLoomGradlePlugin;
import org.moddedmite.loom.FishRepositories;
import org.moddedmite.loom.api.FishLoomExtension;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import net.fabricmc.loom.LoomGradleExtension;
import net.fabricmc.loom.configuration.DependencyInfo;
import net.fabricmc.loom.configuration.providers.mappings.tiny.TinyJarInfo;
import net.fabricmc.loom.util.Constants;
import net.fabricmc.loom.util.ZipUtils;
import net.fabricmc.mappingio.adapter.MappingNsCompleter;
import net.fabricmc.mappingio.format.tiny.Tiny2FileReader;
import net.fabricmc.mappingio.format.tiny.Tiny2FileWriter;
import net.fabricmc.mappingio.tree.MappingTree;
import net.fabricmc.mappingio.tree.MappingTreeView.MemberMappingView;
import net.fabricmc.mappingio.tree.MappingTreeView;
import net.fabricmc.mappingio.tree.MemoryMappingTree;

/** Validates the two mapping layers before Loom reuses or creates a merged mapping. */
public final class MiteMappings {
	private MiteMappings() {
	}

	public static void checkDependency(Configuration mappings, String game) {
		var deps = mappings.getDependencies();

		if (deps.size() == 1 && deps.iterator().next() instanceof ExternalModuleDependency dep
				&& "org.moddedmite".equals(dep.getGroup()) && dep.getArtifacts().size() == 1
				&& "v2".equals(dep.getArtifacts().iterator().next().getClassifier())) {
			if ("intermediary".equals(dep.getName()) && game.equals(dep.getVersion())) {
				return;
			}

			if ("yarn".equals(dep.getName()) && dep.getVersion() != null && dep.getVersion().matches(Pattern.quote(game) + "\\+build\\.[1-9][0-9]*")) {
				return;
			}
		}

		throw new InvalidUserDataException("Expected exactly one mappings dependency org.moddedmite:yarn:" + game
				+ "+build.<number>:v2 or org.moddedmite:intermediary:" + game + ":v2");
	}

	public static boolean usesMcp(Project project) {
		var mappings = project.getConfigurations().getByName(Constants.Configurations.MAPPINGS);
		return "intermediary".equals(mappings.getDependencies().iterator().next().getName());
	}

	// Keep Loom's development namespace while exposing the exact MCP names to Mod sources.
	public static void writeMcpMappings(Path input, Path output) throws IOException {
		try (var reader = Files.newBufferedReader(input);
				var writer = new Tiny2FileWriter(Files.newBufferedWriter(output), false)) {
			Tiny2FileReader.read(reader, new MappingNsCompleter(writer, Map.of("named", "intermediary"), true));
		}
	}

	public static File resolve(DependencyInfo dependency) {
		String help = "Cannot resolve " + dependency.getDepString() + ":v2. Check fishMappingsRepo for the requested v2 publication.";
		return FishRepositories.resolve(help, () -> dependency.resolveFile().orElseThrow(() -> new InvalidUserDataException(help)));
	}

	public static Path intermediaryArchive(Project project) {
		if (!(LoomGradleExtension.get(project).getIntermediateMappingsProvider() instanceof MiteIntermediaryMappingsProvider provider)) {
			throw new InvalidUserDataException("Fish Loom requires the MITE intermediary provider");
		}

		return provider.getArchive().get().getAsFile().toPath();
	}

	public static String identifier(Project project, String game, Path input) {
		Path intermediary = intermediaryArchive(project);
		Path loader = project.getConfigurations().getByName(FishLoomGradlePlugin.FISH_LOADER).getSingleFile().toPath();
		String mcpPath = project.getExtensions().getByType(FishLoomExtension.class).getRuntime().get().mappings().path();

		try {
			var runtime = readLayer(intermediary, game, "official", "intermediary");
			boolean direct = usesMcp(project);

			if (direct && Files.mismatch(intermediary, input) != -1) {
				throw new InvalidUserDataException("Development and runtime intermediary archives must match");
			}

			var dev = direct ? null : readLayer(input, game, "intermediary", "named");
			// FishLoader's historical "named" column contains MCP names.
			var mcp = read(ZipUtils.unpack(loader, mcpPath), "official", "named", loader);
			checkLayers(runtime, dev, mcp);

			// Version the named package access policy as well as both local Maven inputs.
			return direct ? "-fish-mcp1-" + MiteMappingFingerprint.of(project, intermediary).substring(0, 24)
					: "-fish2-" + MiteMappingFingerprint.of(project, intermediary, input).substring(0, 24);
		} catch (IOException e) {
			throw new UncheckedIOException("Cannot read Tiny v2 mappings for " + game, e);
		}
	}

	// EntityBoneLord calls this inherited protected method on a sibling skeleton.
	// Tiny Remapper sees a subclass caller but the JVM also checks the receiver type.
	public static void fixInheritedAccess(Path jar, MappingTree mappings) throws IOException {
		int mcp = mappings.getNamespaceId("intermediary");
		int named = mappings.getNamespaceId("named");
		var owner = mappings.getClass("net/minecraft/EntityMob", mcp);
		var method = owner == null ? null : owner.getMethod("canDespawn", "()Z", mcp);

		if (method == null || method.getName(named) == null) {
			throw new InvalidUserDataException("Missing MITE mapping for net/minecraft/EntityMob.canDespawn()Z");
		}

		ZipUtils.AsmClassOperator fix = next -> new ClassVisitor(Constants.ASM_VERSION, next) {
			@Override
			public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
				if (name.equals(method.getName(named)) && descriptor.equals("()Z") && (access & Opcodes.ACC_PROTECTED) != 0) {
					access = (access & ~Opcodes.ACC_PROTECTED) | Opcodes.ACC_PUBLIC;
				}

				return super.visitMethod(access, name, descriptor, signature, exceptions);
			}
		};
		ZipUtils.transform(jar, Map.of(owner.getName(named) + ".class", fix));
	}

	private static MemoryMappingTree readLayer(Path jar, String game, String source, String target) throws IOException {
		var info = TinyJarInfo.get(jar);

		if (!info.v2() || !game.equals(info.minecraftVersionId().orElse(game))) {
			throw new InvalidUserDataException("Expected Tiny v2 mappings for " + game + " in " + jar);
		}

		return read(ZipUtils.unpack(jar, TinyJarInfo.MAPPINGS_PATH), source, target, jar);
	}

	private static MemoryMappingTree read(byte[] data, String source, String target, Path jar) throws IOException {
		var tree = new MemoryMappingTree();

		try (var reader = new BufferedReader(new InputStreamReader(new ByteArrayInputStream(data), StandardCharsets.UTF_8))) {
			Tiny2FileReader.read(reader, tree);
		}

		if (!source.equals(tree.getSrcNamespace()) || !tree.getDstNamespaces().equals(List.of(target)) || tree.getClasses().isEmpty()) {
			throw new InvalidUserDataException("Expected Tiny v2 " + source + " -> " + target + " in " + jar);
		}

		return tree;
	}

	static void checkLayers(MappingTreeView runtime, @Nullable MappingTreeView dev, MappingTreeView mcp) {
		var names = new HashSet<String>();
		var named = new HashSet<String>();

		for (var cls : runtime.getClasses()) {
			var loader = mcp.getClass(cls.getSrcName());
			String name = cls.getDstName(0);

			if (loader == null || name == null || !name.equals(loader.getDstName(0)) || !names.add(name)) {
				throw new InvalidUserDataException("Intermediary class disagrees with FishLoader MCP: " + cls.getSrcName());
			}

			if (dev != null) {
				var yarn = dev.getClass(name);

				if (yarn == null || yarn.getDstName(0) == null || !named.add(yarn.getDstName(0))) {
					throw new InvalidUserDataException("Missing or duplicate Yarn class for " + name);
				}
			}

			// The generator drops undeclared mappings and adds propagated overrides.
			for (var field : cls.getFields()) {
				checkMember(field, loader.getField(field.getSrcName(), field.getSrcDesc()));
			}

			for (var method : cls.getMethods()) {
				checkMember(method, loader.getMethod(method.getSrcName(), method.getSrcDesc()));
			}
		}

		if (dev != null && names.size() != dev.getClasses().size()) {
			throw new InvalidUserDataException("Yarn contains classes outside the MITE intermediary mappings");
		}
	}

	private static void checkMember(MemberMappingView member, @Nullable MemberMappingView loader) {
		if (member.getDstName(0) == null || loader != null && !member.getDstName(0).equals(loader.getDstName(0))) {
			throw new InvalidUserDataException("Intermediary member disagrees with FishLoader MCP: " + member.getOwner().getSrcName() + "." + member.getSrcName());
		}
	}
}
