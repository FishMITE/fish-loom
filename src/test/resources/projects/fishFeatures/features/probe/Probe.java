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

package probe;

import java.util.List;

import net.xiaoyu233.fml.relaunch.Bootstrap;
import net.xiaoyu233.fml.util.PackageLoader;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.Mixin;

import net.minecraft.block.Block;
import net.minecraft.client.resource.language.TranslationStorage;

public final class Probe {
	public static void main(String[] args) throws Exception {
		Bootstrap.launch("probe.Probe$Target", args, true);
	}

	public static final class Target {
		public static void main(String[] args) throws Exception {
			if (Target.class.getResource("/net/minecraft/client/resource/language/TranslationStorage.class") == null) {
				throw new AssertionError("Missing mapped class resource");
			}

			var storage = new TranslationStorage();

			if (!storage.isRightToLeft() || !(storage instanceof Marker)) {
				throw new AssertionError("Missing project Mixin");
			}

			storage.translations.put("loader.probe", "loaded");

			if (!"loaded".equals(storage.translate("loader.probe"))
					|| java.util.Arrays.stream(storage.getClass().getDeclaredMethods()).noneMatch(m -> m.getName().contains("betterTranslation"))) {
				throw new AssertionError("Missing loader injection");
			}

			var loader = Target.class.getClassLoader();
			var mixins = PackageLoader.getClasses("net.xiaoyu233.fml.reload.transform", loader, Mixin.class);
			int targets = 0;

			for (String mixin : mixins) {
				var node = new ClassNode();

				try (var input = loader.getResourceAsStream(mixin.replace('.', '/') + ".class")) {
					new ClassReader(input).accept(node, ClassReader.SKIP_CODE);
				}

				var annotation = node.invisibleAnnotations.stream().filter(a -> a.desc.equals(Type.getDescriptor(Mixin.class))).findFirst().orElseThrow();

				for (int i = 0; i < annotation.values.size(); i += 2) {
					if (!List.of("targets", "value").contains(annotation.values.get(i))) {
						continue;
					}

					for (Object type : (List<?>) annotation.values.get(i + 1)) {
						String name = type instanceof Type t ? t.getClassName() : type.toString().replace('/', '.');
						Class.forName(name, false, loader);
						targets++;
					}
				}
			}

			if (targets < 91) {
				throw new AssertionError("Missing targets " + targets);
			}

			if (Boolean.getBoolean("probe.ric")) {
				if (!net.xiaoyu233.fml.FishLoader.hasMod("rusted_iron_core")) {
					throw new AssertionError("Missing RIC");
				}

				Class<?> itemGroup = Class.forName("net.minecraft.item.itemgroup.ItemGroup", false, loader);
				Class<?> api = Class.forName("huix.glacier.api.extension.creativetab.ICreativeTabs", false, loader);

				if (!api.isAssignableFrom(itemGroup)) {
					throw new AssertionError("Missing RIC interface");
				}

				System.out.println("Verified RustedIronCore in Knot");
			}

			System.out.println("Fish injection verified " + targets);
		}

		public static Block loaderRule(Block block) {
			return block.method_5546("probe");
		}
	}
}
