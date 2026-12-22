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

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.jar.JarFile;

import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.reload.event.HandleChatCommandEvent;

import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.Identifier;

import net.fabricmc.loader.api.MappingResolver;

public final class Consumer {
	public static void main(String[] args) throws Exception {
		PlayerEntity player = ModApi.player(new HandleChatCommandEvent(null, "test", null, null));

		if (player != null || ModApi.resources().test(new Identifier("probe", "missing"))) {
			throw new AssertionError("Unexpected API result");
		}

		String type = ModApi.class.getMethod("player", HandleChatCommandEvent.class).getReturnType().getName();

		if (!type.equals(args[0])) {
			throw new AssertionError("Wrong event type " + type);
		}

		if (args.length > 1 && args[1].equals("ric")) {
			Class<?> api = Class.forName("huix.glacier.api.extension.material.IRepairableMaterial");

			if (!api.getMethod("getRepairItem").getReturnType().getName().equals("net.minecraft.item.Item")) {
				throw new AssertionError("RustedIronCore was not remapped");
			}

			try (var jar = new JarFile(Path.of(api.getProtectionDomain().getCodeSource().getLocation().toURI()).toFile())) {
				String aw = new String(jar.getInputStream(jar.getEntry("rustedironcore.accesswidener")).readAllBytes(), StandardCharsets.UTF_8);
				String meta = new String(jar.getInputStream(jar.getEntry("fml.mod.json")).readAllBytes(), StandardCharsets.UTF_8);
				String mixin = new String(jar.getInputStream(jar.getEntry("moddedmite/rustedironcore/mixin/client/render/RenderGlobalMixin.class")).readAllBytes(), StandardCharsets.ISO_8859_1);

				if (!aw.contains("net/minecraft/world/gen/feature/OreFeature") || !meta.contains("net/minecraft/item/itemgroup/ItemGroup")
						|| !meta.contains("glacier.mixins.json") || !meta.contains("rustedironcore.mixins.json")
						|| !mixin.contains("method_1377(F)V") || !mixin.contains("Lorg/lwjgl/opengl/GL11;glBlendFunc(II)V")) {
					throw new AssertionError("RustedIronCore resources or WrapOperation selectors not remapped");
				}
			}

			System.out.println("Linked RustedIronCore");
		}

		if (type.equals("net.minecraft.EntityPlayer") && args.length == 1) {
			// This source also compiles against the original 4.0.0 API, before the accessor was added.
			var resolver = (MappingResolver) FishLoader.class.getMethod("getMappingResolver").invoke(null);

			if (!resolver.getCurrentRuntimeNamespace().equals("intermediary") || !resolver.mapClassName("official", "atv").equals("net.minecraft.Minecraft")) {
				throw new AssertionError("Wrong production mappings");
			}
		}

		System.out.println("Linked " + type);
	}
}
