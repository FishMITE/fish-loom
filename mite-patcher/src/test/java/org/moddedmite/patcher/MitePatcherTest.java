package org.moddedmite.patcher;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MitePatcherTest {
	@TempDir
	Path directory;

	@Test
	void retainsVanillaResourcesAndDropsSignatures() throws IOException {
		var data = archive("META-INF/MANIFEST.MF", "META-INF/MOJANG.SF", "a.class", "assets/icon.png");
		assertEquals(Set.of("a.class", "assets/icon.png"), JarAssembler.entries(data, "").keySet());
	}

	@Test
	void readsOnlyPatchClassesUnderVersionRoot() throws IOException {
		var root = MiteVersion.R196.classRoot;
		var data = archive("install.sh", "other/Test.class", root + "nested/B.class", root + "icon.png");
		assertEquals(Set.of("nested/B.class"), JarAssembler.entries(data, root).keySet());
	}

	@Test
	void rejectsUnsafePaths() throws IOException {
		for (String path : new String[]{"../a.class", "/a.class", "a//b", "a/./b", "C:/b", "a\\b"}) {
			var zip = archive(path);
			assertThrows(IOException.class, () -> JarAssembler.entries(zip, ""));
		}
	}

	@Test
	void rejectsDuplicateEntries() throws IOException {
		// ZipOutputStream disallows duplicates. Rename the second entry after writing.
		var data = archive("A.class", "B.class");
		for (int i = 0; i < data.length - 1; i++) {
			if (data[i] == 'B' && data[i + 1] == '.') data[i] = 'A';
		}

		var error = assertThrows(IOException.class, () -> JarAssembler.entries(data, ""));
		assertTrue(error.getMessage().contains("Duplicate"));
	}

	@Test
	void invalidClientLeavesCacheUntouched() throws IOException {
		var input = Files.writeString(directory.resolve("bad.jar"), "invalid");
		var cache = Files.writeString(directory.resolve("existing.jar"), "previous cache");
		var error = assertThrows(IOException.class, () -> MitePatcher.patch(input, input, cache));
		assertTrue(error.getMessage().contains("Minecraft 1.6.4"));
		assertEquals("previous cache", Files.readString(cache));
		assertThrows(IOException.class, () -> MitePatcher.verify(cache));
	}

	@Test
	void refusesToOverwriteEitherInput() throws IOException {
		var client = Files.createFile(directory.resolve("client.jar"));
		var installer = Files.createFile(directory.resolve("installer.zip"));
		for (Path input : new Path[]{client, installer}) {
			var error = assertThrows(IOException.class, () -> MitePatcher.patch(client, installer, input));
			assertTrue(error.getMessage().contains("separate"));
		}
	}

	private static byte[] archive(String... names) throws IOException {
		var data = new ByteArrayOutputStream();
		try (var zip = new ZipOutputStream(data)) {
			for (String name : names) {
				zip.putNextEntry(new ZipEntry(name));
				zip.write(42);
				zip.closeEntry();
			}
		}

		return data.toByteArray();
	}
}
