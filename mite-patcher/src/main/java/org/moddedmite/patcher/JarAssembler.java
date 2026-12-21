package org.moddedmite.patcher;

import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

final class JarAssembler {
	private final Map<String, byte[]> files = new TreeMap<>();
	private int vanillaClasses;
	private int replaced;
	private int added;

	// Only called on archives whose entire contents have already been authenticated.
	JarAssembler(byte[] client, byte[] installer, MiteVersion version) throws IOException {
		files.putAll(entries(client, ""));
		vanillaClasses = (int) files.keySet().stream().filter(name -> name.endsWith(".class")).count();
		var patch = entries(installer, version.classRoot);
		if (patch.size() != version.patchClasses) {
			throw new IOException("Expected " + version.patchClasses + " patch classes, got " + patch.size());
		}

		patch.forEach((name, data) -> {
			if (files.put(name, data) == null) {
				added++;
			} else {
				replaced++;
			}
		});
	}

	static Map<String, byte[]> entries(byte[] data, String root) throws IOException {
		var entries = new TreeMap<String, byte[]>();
		try (var zip = new ZipInputStream(new ByteArrayInputStream(data))) {
			for (ZipEntry entry; (entry = zip.getNextEntry()) != null;) {
				String name = entry.getName();
				if (entry.isDirectory() || !name.startsWith(root)) continue;
				name = name.substring(root.length());
				if (name.startsWith("META-INF/") || (!root.isEmpty() && !name.endsWith(".class"))) continue;

				if (name.contains("\\") || name.contains(":") || name.indexOf(0) >= 0) {
					throw new IOException("Invalid entry: " + name);
				}

				for (String part : name.split("/", -1)) {
					if (part.isEmpty() || part.equals(".") || part.equals("..")) {
						throw new IOException("Invalid entry: " + name);
					}
				}

				if (entries.putIfAbsent(name, zip.readAllBytes()) != null) {
					throw new IOException("Duplicate entry: " + name);
				}
			}
		}

		return entries;
	}

	// Fixed local time, sorted names and STORED encoding keep the cache portable across JDKs.
	void write(Path path) throws IOException {
		try (var jar = new ZipOutputStream(new BufferedOutputStream(Files.newOutputStream(path)))) {
			for (var file : files.entrySet()) {
				byte[] bytes = file.getValue();
				var crc = new CRC32();
				crc.update(bytes);
				var entry = new ZipEntry(file.getKey());
				entry.setTimeLocal(LocalDateTime.of(1980, 1, 2, 0, 0));
				entry.setMethod(ZipEntry.STORED);
				entry.setSize(bytes.length);
				entry.setCrc(crc.getValue());
				jar.putNextEntry(entry);
				jar.write(bytes);
				jar.closeEntry();
			}
		}
	}

	MitePatcher.PatchResult result(Path target, String sha256) {
		return new MitePatcher.PatchResult(target, replaced, added, vanillaClasses - replaced, sha256);
	}
}
