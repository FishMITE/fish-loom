package org.moddedmite.patcher;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("mite-release")
class MiteReleaseTest {
	private final int release = Integer.getInteger("release", 196);

	@TempDir
	Path directory;

	private static Path fixture(String key) {
		String path = System.getProperty(key);
		if (path == null) throw new IllegalArgumentException("Supply -P" + key + "=/path/to/file");
		return Path.of(path);
	}

	@Test
	void matchesReferenceAndRebuildsDeterministically() throws IOException {
		var client = fixture("vanillaJar");
		var installer = fixture("installerZip");
		var output = directory.resolve("cache/mite.jar");
		var result = MitePatcher.patch(client, installer, output, release);
		assertEquals(880, result.replaced());
		assertEquals(306, result.added());
		assertEquals(682, result.retained());
		assertEquals(-1, Files.mismatch(fixture("referenceJar"), output));
		try (var jar = new ZipFile(output.toFile())) {
			assertEquals(2752, jar.size());
			assertEquals(1868, jar.stream().filter(e -> e.getName().endsWith(".class")).count());
		}

		assertEquals(result, MitePatcher.patch(client, installer, output, release));
		assertEquals(-1, Files.mismatch(fixture("referenceJar"), output));
		assertThrows(IOException.class, () -> MitePatcher.verify(output, release == 195 ? 196 : 195));
		corrupt(output, output);
		assertThrows(IOException.class, () -> MitePatcher.verify(output, release));
	}

	@Test
	void changedInputsFailBeforeReplacingExistingOutput() throws IOException {
		var client = fixture("vanillaJar");
		var installer = fixture("installerZip");
		var output = Files.writeString(directory.resolve("cache.jar"), "keep");
		var changed = directory.resolve("bad.zip");
		corrupt(installer, changed);
		assertTrue(assertThrows(IOException.class, () -> MitePatcher.patch(client, changed, output, release))
				.getMessage().contains("SHA-256"));
		corrupt(client, changed);
		assertTrue(assertThrows(IOException.class, () -> MitePatcher.patch(changed, installer, output, release))
				.getMessage().contains("SHA-256"));
		assertEquals("keep", Files.readString(output));
	}

	@Test
	void failedMoveCleansStagedArchive() throws IOException {
		var target = Files.createDirectory(directory.resolve("occupied"));
		Files.writeString(target.resolve("data"), "keep");
		var client = fixture("vanillaJar");
		var installer = fixture("installerZip");
		assertThrows(IOException.class, () -> MitePatcher.patch(client, installer, target, release));
		try (var paths = Files.list(directory)) {
			assertEquals(1, paths.count());
		}
		assertEquals("keep", Files.readString(target.resolve("data")));
	}

	private static void corrupt(Path source, Path dest) throws IOException {
		byte[] data = Files.readAllBytes(source);
		data[data.length / 2] ^= 1;
		Files.write(dest, data);
	}
}
