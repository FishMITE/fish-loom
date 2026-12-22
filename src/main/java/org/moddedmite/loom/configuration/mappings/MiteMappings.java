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
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.gradle.api.InvalidUserDataException;
import org.gradle.api.Project;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.artifacts.ExternalModuleDependency;
import org.gradle.api.artifacts.FileCollectionDependency;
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

		if (deps.size() == 1) {
			var dependency = deps.iterator().next();

			if (dependency instanceof FileCollectionDependency files && files.getFiles().getFiles().size() == 1) {
				return;
			}

			if (dependency instanceof ExternalModuleDependency dep && acceptsModule(dep, game)) {
				return;
			}
		}

		throw new InvalidUserDataException("Expected exactly one mappings dependency, e.g. mappings 'org.moddedmite:mcp:" + game
				+ "+build.1:v2' or mappings files('mappings/custom.tiny')");
	}

	private static boolean acceptsModule(ExternalModuleDependency dep, String game) {
		// Only the published MITE modules prescribe a version and classifier.
		if (!"org.moddedmite".equals(dep.getGroup()) || !List.of("intermediary", "mcp", "yarn").contains(dep.getName())) {
			return true;
		}

		if (dep.getArtifacts().size() != 1 || !"v2".equals(dep.getArtifacts().iterator().next().getClassifier())) {
			return false;
		}

		if ("intermediary".equals(dep.getName())) {
			return game.equals(dep.getVersion());
		}

		return dep.getVersion() != null && dep.getVersion().matches(Pattern.quote(game) + "\\+build\\.[1-9][0-9]*");
	}

	public enum Layer {
		INTERMEDIARY, DEVELOPMENT, MERGED
	}

	public record Input(Layer layer, String suffix) {
	}

	public static void writeMcpMappings(Path input, Path output) throws IOException {
		try (var reader = Files.newBufferedReader(input);
				var writer = new Tiny2FileWriter(Files.newBufferedWriter(output), false)) {
			Tiny2FileReader.read(reader, new MappingNsCompleter(writer, Map.of("named", "intermediary"), true));
		}
	}

	public static File resolve(DependencyInfo dependency) {
		String coordinate = dependency.getDepString();

		if (dependency.getDependency() instanceof ExternalModuleDependency module && module.getArtifacts().size() == 1) {
			String classifier = module.getArtifacts().iterator().next().getClassifier();

			if (classifier != null) {
				coordinate += ":" + classifier;
			}
		}

		String help = "Cannot resolve " + coordinate + ". Check the mapping file or repository (fishMappingsRepo for MITE modules).";
		return FishRepositories.resolve(help, () -> dependency.resolveFile().orElseThrow(() -> new InvalidUserDataException(help)));
	}

	public static Path intermediaryArchive(Project project) {
		if (!(LoomGradleExtension.get(project).getIntermediateMappingsProvider() instanceof MiteIntermediaryMappingsProvider provider)) {
			throw new InvalidUserDataException("Fish Loom requires the MITE intermediary provider");
		}

		return provider.getArchive().get().getAsFile().toPath();
	}

	public static Input inspect(Project project, String game, Path input) {
		Path intermediary = intermediaryArchive(project);
		Path loader = project.getConfigurations().getByName(FishLoomGradlePlugin.FISH_LOADER).getSingleFile().toPath();
		String mcpPath = project.getExtensions().getByType(FishLoomExtension.class).getRuntime().get().mappings().path();

		try {
			var runtime = readTiny(intermediary, game);

			if (!"official".equals(runtime.getSrcNamespace()) || !runtime.getDstNamespaces().equals(List.of("intermediary")) || runtime.getClasses().isEmpty()) {
				throw new InvalidUserDataException("Invalid MITE intermediary archive " + intermediary);
			}

			var selected = input.equals(intermediary) ? runtime : readTiny(input, game);
			var mcp = read(ZipUtils.unpack(loader, mcpPath), "official", "named", loader);
			Layer layer = validate(runtime, selected, mcp);
			String fingerprint = MiteMappingFingerprint.of(project, intermediary, input);
			return new Input(layer, "-fish3-" + fingerprint.substring(0, 24));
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

	private static MemoryMappingTree readTiny(Path input, String game) throws IOException {
		if (input.getFileName().toString().endsWith(".tiny")) {
			return parse(Files.readAllBytes(input));
		}

		var info = TinyJarInfo.get(input);

		if (!info.v2() || !game.equals(info.minecraftVersionId().orElse(game))) {
			throw new InvalidUserDataException("Expected Tiny v2 mappings for " + game + " in " + input);
		}

		return parse(ZipUtils.unpack(input, TinyJarInfo.MAPPINGS_PATH));
	}

	private static MemoryMappingTree parse(byte[] data) throws IOException {
		var tree = new MemoryMappingTree();

		try (var reader = new BufferedReader(new InputStreamReader(new ByteArrayInputStream(data), StandardCharsets.UTF_8))) {
			Tiny2FileReader.read(reader, tree);
		}

		return tree;
	}

	private static MemoryMappingTree read(byte[] data, String source, String target, Path jar) throws IOException {
		var tree = parse(data);

		if (!source.equals(tree.getSrcNamespace()) || !tree.getDstNamespaces().equals(List.of(target)) || tree.getClasses().isEmpty()) {
			throw new InvalidUserDataException("Expected Tiny v2 " + source + " -> " + target + " in " + jar);
		}

		return tree;
	}

	static Layer validate(MappingTreeView runtime, MappingTreeView selected, MappingTreeView mcp) {
		if ("intermediary".equals(selected.getSrcNamespace()) && selected.getDstNamespaces().equals(List.of("named"))) {
			checkLayers(runtime, selected, mcp);
			return Layer.DEVELOPMENT;
		}

		boolean merged = selected.getDstNamespaces().equals(List.of("intermediary", "named"));

		if (!"official".equals(selected.getSrcNamespace()) || !merged && !selected.getDstNamespaces().equals(List.of("intermediary"))) {
			throw new InvalidUserDataException("Expected Tiny v2 intermediary -> named, official -> intermediary or official -> intermediary -> named");
		}

		checkLayers(runtime, null, mcp);

		if (selected.getClasses().size() != runtime.getClasses().size()) {
			throw new InvalidUserDataException("Class set differs from MITE intermediary");
		}

		var names = new HashSet<String>();

		for (var cls : runtime.getClasses()) {
			var other = selected.getClass(cls.getSrcName());

			if (other == null || !cls.getDstName(0).equals(other.getDstName(0))) {
				throw new InvalidUserDataException("Intermediary class mismatch: " + cls.getSrcName());
			}

			checkRuntimeMembers(cls.getFields(), other.getFields());
			checkRuntimeMembers(cls.getMethods(), other.getMethods());

			if (merged) {
				checkNamed(other, 1, names);
			}
		}

		return merged ? Layer.MERGED : Layer.INTERMEDIARY;
	}

	private static void checkRuntimeMembers(Collection<? extends MemberMappingView> expected, Collection<? extends MemberMappingView> actual) {
		var remaining = new HashMap<String, String>();

		for (var member : expected) {
			remaining.put(member.getSrcName() + ":" + member.getSrcDesc(), member.getDstName(0));
		}

		for (var member : actual) {
			String key = member.getSrcName() + ":" + member.getSrcDesc();
			String name = remaining.getOrDefault(key, member.getSrcName());
			remaining.remove(key);

			if (!name.equals(member.getDstName(0))) {
				throw new InvalidUserDataException("Intermediary member mismatch: " + member.getOwner().getSrcName() + "." + member.getSrcName());
			}
		}

		if (!remaining.isEmpty()) {
			throw new InvalidUserDataException("Missing intermediary member: " + remaining.keySet().iterator().next());
		}
	}

	private static void checkNamed(MappingTreeView.ClassMappingView cls, int ns, Set<String> names) {
		if (cls.getDstName(ns) == null || !names.add(cls.getDstName(ns))) {
			throw new InvalidUserDataException("Missing or duplicate development class for " + cls.getSrcName());
		}

		for (var members : List.of(cls.getFields(), cls.getMethods())) {
			var signatures = new HashSet<String>();

			for (var member : members) {
				String name = member.getDstName(ns);

				if (!signatures.add((name == null ? member.getSrcName() : name) + ":" + member.getSrcDesc())) {
					throw new InvalidUserDataException("Duplicate development member in " + cls.getSrcName() + ": " + name);
				}
			}
		}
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
				var development = dev.getClass(name);

				if (development == null) {
					throw new InvalidUserDataException("Missing or duplicate development class for " + name);
				}

				checkNamed(development, 0, named);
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
			throw new InvalidUserDataException("Development mapping contains classes outside the MITE intermediary mappings");
		}
	}

	private static void checkMember(MemberMappingView member, @Nullable MemberMappingView loader) {
		if (member.getDstName(0) == null || loader != null && !member.getDstName(0).equals(loader.getDstName(0))) {
			throw new InvalidUserDataException("Intermediary member disagrees with FishLoader MCP: " + member.getOwner().getSrcName() + "." + member.getSrcName());
		}
	}
}
