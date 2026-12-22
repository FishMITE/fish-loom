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

import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.player.PlayerEntity;
import net.xiaoyu233.fml.reload.event.HandleChatCommandEvent;

public final class RuntimeProbe {
	public static MinecraftClient getClient() {
		return MinecraftClient.getInstance();
	}

	public static void main(String[] args) throws Exception {
		ClassLoader loader = RuntimeProbe.class.getClassLoader();
		PlayerEntity player = new HandleChatCommandEvent(null, "test", null, null).getPlayer();

		if (player != null || HandleChatCommandEvent.class.getMethod("getPlayer").getReturnType() != PlayerEntity.class
				|| java.util.Collections.list(loader.getResources("net/xiaoyu233/fml/FishLoader.class")).size() != 1) {
			throw new AssertionError("Expected one FishLoader with the Yarn event API");
		}

		Class<?> behavior = Class.forName("net.minecraft.block.dispenser.BoatDispenserBehavior", false, loader);
		MethodHandles.publicLookup().findConstructor(behavior, MethodType.methodType(void.class));

		if (loader.getResource("org/lwjgl/opengl/Display.class") != null
				|| loader.getResource("net/java/games/input/Controller.class") != null
				|| loader.getResource("net/minecraft/Minecraft.class") != null) {
			throw new AssertionError("Legacy graphics, input or MCP game leaked onto the development classpath");
		}

		if ("Server".equals(args[0])) {
			if (loader.getResource("org/lwjgl/Version.class") != null || loader.getResource("org/lwjglx/opengl/Display.class") != null) {
				throw new AssertionError("Client libraries leaked onto the server classpath");
			}

			System.out.println("Server classpath OK");
			return;
		}

		Class.forName("org.lwjglx.opengl.Display", false, loader).getDeclaredMethods();
		String lwjgl = Class.forName("org.lwjglx.Sys").getMethod("getVersion").invoke(null).toString();
		Class<?> sdl = Class.forName("org.lwjgl.sdl.SDLVersion");
		int version = (int) sdl.getMethod("SDL_GetVersion").invoke(null);

		if (!lwjgl.startsWith("3.") || (int) sdl.getMethod("SDL_VERSIONNUM_MAJOR", int.class).invoke(null, version) != 3) {
			throw new AssertionError("Expected LWJGL 3 and SDL3");
		}

		System.out.println(MinecraftClient.class.getName() + " linked with LWJGL " + lwjgl + " and SDL " + version);
	}
}
