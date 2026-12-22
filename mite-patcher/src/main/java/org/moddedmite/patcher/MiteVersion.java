package org.moddedmite.patcher;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Exact input releases and the reproducible, uncompressed game archive. */
enum MiteVersion {
	V195(
			new Archive("Minecraft 1.6.4 client", 4_745_096, "f4513e51c766cdd1d32ca8acd0835d7e16e2851ebea3f2a3b4ce5ae696baf3ae"),
			new Archive("MITE 195 installer", 9_548_198, "eb892011d4df6cbf7ee0d069170630f05cc798caa5b2355a381864c1cfb0d083"),
			new Archive("MITE 195 game", 9_301_106, "136776c462697ecb7043e2e4acac3716ab54d69ef37e51db5dc132af34f5e3bf"),
			"MITE 1.6.4 Installation Files/1.6.4-MITE/class/", 1186),
	V196(
			new Archive("Minecraft 1.6.4 client", 4_745_096, "f4513e51c766cdd1d32ca8acd0835d7e16e2851ebea3f2a3b4ce5ae696baf3ae"),
			new Archive("MITE 196 installer", 9_562_880, "fb7ad265d05749e0cd1e54938f6c36ecbe9ea1d4d90d4a04c519615e1e0218c3"),
			new Archive("MITE 196 game", 9_315_099, "93b5528d04e667dd6a172fd72d043a0e668c2e4777c31cce5140f0a016090459"),
			"MITE 1.6.4 Installation Files/1.6.4-MITE/class/", 1186);

	final Archive client;
	final Archive installer;
	final Archive game;
	final String classRoot;
	final int patchClasses;

	MiteVersion(Archive client, Archive installer, Archive game, String classRoot, int patchClasses) {
		this.client = client;
		this.installer = installer;
		this.game = game;
		this.classRoot = classRoot;
		this.patchClasses = patchClasses;
	}

	record Archive(String label, int size, String sha256) {
		// Hash and parse the same bounded snapshot, even if a download is replaced concurrently.
		byte[] read(Path path) throws IOException {
			if (!Files.isRegularFile(path) || Files.size(path) != size) {
				throw new IOException("Expected " + label + " (" + size + " bytes): " + path);
			}

			try (InputStream input = Files.newInputStream(path)) {
				byte[] data = input.readNBytes(size + 1);
				byte[] digest = MessageDigest.getInstance("SHA-256").digest(data);
				if (data.length != size || !sha256.equals(HexFormat.of().formatHex(digest))) {
					throw new IOException("SHA-256 mismatch for " + label + ": " + path);
				}

				return data;
			} catch (NoSuchAlgorithmException impossible) {
				throw new AssertionError(impossible);
			}
		}
	}
}
