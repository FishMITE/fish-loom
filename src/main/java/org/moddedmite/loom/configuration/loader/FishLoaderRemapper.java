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

package org.moddedmite.loom.configuration.loader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.JarFile;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.moddedmite.loom.configuration.accesswidener.FishAccessWidener;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import net.fabricmc.loom.configuration.mods.AccessWidenerUtils;
import net.fabricmc.loom.util.FileSystemUtil;
import net.fabricmc.loom.util.TinyRemapperHelper;
import net.fabricmc.loom.util.ZipUtils;
import net.fabricmc.mappingio.tree.MappingTree;
import net.fabricmc.tinyremapper.IMappingProvider;
import net.fabricmc.tinyremapper.TinyRemapper;
import net.fabricmc.tinyremapper.extension.mixin.MixinExtension;

/** Remap the loader's own classes. Its shaded libraries and multi-release entries stay byte-for-byte intact. */
public final class FishLoaderRemapper {
	private static final String ROOT = "net/xiaoyu233/fml/";
	private static final String BUILTINS = "org/moddedmite/fishloader/";
	private static final String NEOFORGE = "net/neoforged/neoforge/";
	private static final String MINECRAFT = "net/minecraft/";

	private FishLoaderRemapper() {
	}

	/** Yarn renames ResourcePack.resourceExists to contains, colliding with this static loader helper. */
	public static IMappingProvider aliases(MappingTree mappings, String from, String to) {
		return acceptor -> {
			boolean forward = "intermediary".equals(from) && "named".equals(to);

			if (!forward && !("named".equals(from) && "intermediary".equals(to))) {
				return;
			}

			int intermediary = mappings.getNamespaceId("intermediary");
			String signature = "(Lnet/minecraft/ResourceLocation;)Z";
			var pack = mappings.getClass("net/minecraft/ResourcePack", intermediary);
			var exists = pack == null ? null : pack.getMethod("resourceExists", signature, intermediary);

			if (exists == null || !"contains".equals(exists.getName(mappings.getNamespaceId("named")))) {
				return;
			}

			String desc = mappings.mapDesc(signature, intermediary, mappings.getNamespaceId(from));
			var method = new IMappingProvider.Member(ROOT + "reload/utils/ModResourcePack", forward ? "contains" : "containsModResource", desc);
			acceptor.acceptMethod(method, forward ? "containsModResource" : "contains");
		};
	}

	// FishLoader 4.0.1 probes JAR resources before Minecraft can be loaded.
	// These string literals are invisible to ordinary class remapping.
	private static void mapLaunchResources(Map<String, byte[]> classes, MappingTree mappings) {
		int from = mappings.getNamespaceId("intermediary");
		int to = mappings.getNamespaceId("named");
		String flat = "net/minecraft/Minecraft.class";
		String yarn = "net/minecraft/client/MinecraftClient.class";
		String client = mappings.mapClassName("net/minecraft/Minecraft", from, to) + ".class";
		String server = mappings.mapClassName("net/minecraft/server/MinecraftServer", from, to) + ".class";
		Map<String, String> paths = Map.of(yarn, client, "net/minecraft/server/MinecraftServer.class", server,
				flat, client.equals(flat) ? yarn : flat);

		for (String type : new String[]{"relaunch/Launch", "util/MITEReleaseReader", "util/MITEReleaseAccess"}) {
			classes.computeIfPresent(ROOT + type + ".class", (key, bytes) -> {
				var reader = new ClassReader(bytes);
				var writer = new ClassWriter(reader, 0);
				reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
					@Override
					public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
						return new MethodVisitor(Opcodes.ASM9, super.visitMethod(access, name, descriptor, signature, exceptions)) {
							@Override
							public void visitLdcInsn(Object value) {
								super.visitLdcInsn(value instanceof String path ? paths.getOrDefault(path, path) : value);
							}
						};
					}
				}, 0);
				return writer.toByteArray();
			});
		}
	}

	// TinyRemapper's MixinExtension does not remap class names inside @At(value="CONSTANT", args="classValue=...").
	private static void mapMixinClassValues(Map<String, byte[]> classes, MappingTree mappings) {
		int from = mappings.getNamespaceId("intermediary");
		int to = mappings.getNamespaceId("named");
		String atDescriptor = "Lorg/spongepowered/asm/mixin/injection/At;";

		for (var entry : classes.entrySet()) {
			byte[] original = entry.getValue();
			boolean[] changed = {false};
			var reader = new ClassReader(original);
			var writer = new ClassWriter(reader, 0);
			reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
				@Override
				public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
					return new MethodVisitor(Opcodes.ASM9, super.visitMethod(access, name, descriptor, signature, exceptions)) {
						@Override
						public AnnotationVisitor visitAnnotation(String desc, boolean visible) {
							return wrap(super.visitAnnotation(desc, visible), atDescriptor.equals(desc), false);
						}
					};
				}

				private AnnotationVisitor wrap(AnnotationVisitor delegate, boolean inAt, boolean inArgs) {
					if (delegate == null) {
						return null;
					}

					return new AnnotationVisitor(Opcodes.ASM9, delegate) {
						@Override
						public void visit(String name, Object value) {
							if (inArgs && value instanceof String arg && arg.startsWith("classValue=")) {
								String className = arg.substring("classValue=".length());
								String internal = className.replace('.', '/');
								String mapped = mappings.mapClassName(internal, from, to);

								if (!mapped.equals(internal)) {
									value = "classValue=" + mapped.replace('/', '.');
									changed[0] = true;
								}
							}

							super.visit(name, value);
						}

						@Override
						public AnnotationVisitor visitAnnotation(String name, String desc) {
							return wrap(super.visitAnnotation(name, desc), atDescriptor.equals(desc), false);
						}

						@Override
						public AnnotationVisitor visitArray(String name) {
							return wrap(super.visitArray(name), inAt, inAt && "args".equals(name));
						}
					};
				}
			}, 0);

			if (changed[0]) {
				entry.setValue(writer.toByteArray());
			}
		}
	}

	static void remap(Path input, Path game, MappingTree mappings, String widener, Path output) throws IOException {
		byte[] namedWidener;
		Map<String, byte[]> classes = new ConcurrentHashMap<>();
		TinyRemapper remapper = TinyRemapper.newRemapper()
				.withMappings(TinyRemapperHelper.create(mappings, "intermediary", "named", false))
				.extension(new MixinExtension())
				.withMappings(aliases(mappings, "intermediary", "named"))
				.build();

		try (var fs = FileSystemUtil.getJarFileSystem(input)) {
			remapper.readClassPath(game);
			remapper.readInputs(fs.getPath("/" + ROOT));

			for (String prefix : new String[] {BUILTINS, NEOFORGE, MINECRAFT}) {
				Path builtins = fs.getPath("/" + prefix);

				if (Files.isDirectory(builtins)) {
					remapper.readInputs(builtins);
				}
			}

			namedWidener = AccessWidenerUtils.remapAccessWidener(FishAccessWidener.production(ZipUtils.unpack(input, widener)),
					remapper.getEnvironment().getRemapper(), "intermediary", "named");
			remapper.apply((name, bytes) -> classes.put(name + ".class", bytes));
		} finally {
			remapper.finish();
		}

		mapLaunchResources(classes, mappings);
		mapMixinClassValues(classes, mappings);

		try (var source = new JarFile(input.toFile()); var target = new ZipOutputStream(Files.newOutputStream(output))) {
			var entries = source.entries();

			while (entries.hasMoreElements()) {
				var entry = entries.nextElement();
				String name = entry.getName();
				var copy = new ZipEntry(name);
				copy.setTimeLocal(LocalDateTime.of(2000, 1, 1, 0, 0));
				target.putNextEntry(copy);

				if ((name.startsWith(ROOT) || name.startsWith(BUILTINS) || name.startsWith(NEOFORGE) || name.startsWith(MINECRAFT)) && name.endsWith(".class")) {
					byte[] bytes = classes.remove(name);

					if (bytes == null) {
						throw new IOException("Missing remapped FishLoader class " + name);
					}

					target.write(bytes);
				} else if (name.equals(widener)) {
					target.write(namedWidener);
				} else if (!entry.isDirectory()) {
					try (var stream = source.getInputStream(entry)) {
						stream.transferTo(target);
					}
				}

				target.closeEntry();
			}

			if (!classes.isEmpty()) {
				throw new IOException("Unexpected renamed FishLoader classes: " + classes.keySet());
			}
		}
	}
}
