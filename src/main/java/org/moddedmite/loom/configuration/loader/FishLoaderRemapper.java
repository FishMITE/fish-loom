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
			namedWidener = AccessWidenerUtils.remapAccessWidener(FishAccessWidener.production(ZipUtils.unpack(input, widener)),
					remapper.getEnvironment().getRemapper(), "intermediary", "named");
			remapper.apply((name, bytes) -> classes.put(name + ".class", bytes));
		} finally {
			remapper.finish();
		}

		try (var source = new JarFile(input.toFile()); var target = new ZipOutputStream(Files.newOutputStream(output))) {
			var entries = source.entries();

			while (entries.hasMoreElements()) {
				var entry = entries.nextElement();
				String name = entry.getName();
				var copy = new ZipEntry(name);
				copy.setTimeLocal(LocalDateTime.of(2000, 1, 1, 0, 0));
				target.putNextEntry(copy);

				if (name.startsWith(ROOT) && name.endsWith(".class")) {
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
