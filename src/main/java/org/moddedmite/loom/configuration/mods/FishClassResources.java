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

package org.moddedmite.loom.configuration.mods;

import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import net.fabricmc.loom.util.Constants;
import net.fabricmc.tinyremapper.TinyRemapper;
import net.fabricmc.tinyremapper.api.TrClass;

/** Map direct class-resource lookups such as the RIC release probe. Never rewrite arbitrary strings. */
public final class FishClassResources implements TinyRemapper.ApplyVisitorProvider {
	@Override
	public ClassVisitor insertApplyVisitor(TrClass cls, ClassVisitor next) {
		return new ClassVisitor(Constants.ASM_VERSION, next) {
			@Override
			public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
				var target = super.visitMethod(access, name, descriptor, signature, exceptions);

				return new MethodNode(api, access, name, descriptor, signature, exceptions) {
					@Override
					public void visitEnd() {
						for (var instruction : instructions) {
							if (instruction instanceof MethodInsnNode call && (call.name.equals("getResource") || call.name.equals("getResourceAsStream"))
									&& call.getPrevious() instanceof LdcInsnNode literal && literal.cst instanceof String path && path.endsWith(".class")) {
								boolean absolute = call.owner.equals("java/lang/Class") && path.startsWith("/net/minecraft/");

								if (absolute || (call.owner.equals("java/lang/ClassLoader") && path.startsWith("net/minecraft/"))) {
									String key = path.substring(absolute ? 1 : 0, path.length() - ".class".length());
									literal.cst = (absolute ? "/" : "") + cls.getEnvironment().getRemapper().mapType(key) + ".class";
								}
							}
						}

						accept(target);
					}
				};
			}
		};
	}
}
