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

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Path;

import net.minecraft.client.MinecraftClient;
import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.relaunch.Launch;

public final class DevCheck {
	public static void main(String[] args) throws Exception {
		var resolver = FishLoader.getMappingResolver();

		if (!"named".equals(resolver.getCurrentRuntimeNamespace())
				|| !"net.minecraft.util.Formatting".equals(resolver.mapClassName("intermediary", "net.minecraft.EnumChatFormatting"))
				|| !"net.minecraft.Minecraft".equals(resolver.unmapClassName("intermediary", MinecraftClient.class.getName()))
				|| !"getInstance".equals(resolver.mapMethodName("intermediary", "net.minecraft.Minecraft", "getMinecraft", "()Lnet/minecraft/Minecraft;"))
				|| !"tempWidth".equals(resolver.mapFieldName("intermediary", "net.minecraft.Minecraft", "tempDisplayWidth", "I"))) {
			throw new AssertionError("Incorrect runtime mappings");
		}

		var remap = Launch.class.getDeclaredMethod("remapGame", Path.class);
		remap.setAccessible(true);
		Path named = Path.of(MinecraftClient.class.getProtectionDomain().getCodeSource().getLocation().toURI());

		if (!named.equals(remap.invoke(null, named))) {
			throw new AssertionError("Named game was remapped twice");
		}

		try {
			remap.invoke(null, Path.of(args[0]));
			throw new AssertionError("Accepted an MCP game in named mode");
		} catch (InvocationTargetException expected) {
			if (!(expected.getCause() instanceof IOException)) {
				throw expected;
			}
		}

		System.out.println("Named launch inputs verified");
	}
}
