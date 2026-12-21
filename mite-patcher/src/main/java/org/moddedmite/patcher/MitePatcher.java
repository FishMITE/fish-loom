package org.moddedmite.patcher;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Offline assembler for Minecraft 1.6.4 and the original MITE R196 installer ZIP. */
public final class MitePatcher {
	private static final MiteVersion VERSION = MiteVersion.R196;

	private MitePatcher() {
	}

	public record PatchResult(Path output, int replaced, int added, int retained, String sha256) {
	}

	/**
	 * Writes the official (obfuscated) game JAR. The caller owns cache locking.
	 * The target is replaced only after verification, on a filesystem supporting atomic moves.
	 */
	public static PatchResult patch(Path vanillaJar, Path installerZip, Path outputJar) throws IOException {
		Path target = outputJar.toAbsolutePath().normalize();
		if (Files.isSymbolicLink(target) || Files.exists(target)
				&& (Files.isSameFile(target, vanillaJar) || Files.isSameFile(target, installerZip))) {
			throw new IOException("Output must be separate from inputs: " + target);
		}

		var assembler = new JarAssembler(VERSION.client.read(vanillaJar), VERSION.installer.read(installerZip), VERSION);
		Path directory = Files.createDirectories(target.getParent());
		Path staged = Files.createTempFile(directory, ".mite-r196-", ".tmp");
		try {
			assembler.write(staged);
			verify(staged);
			Files.move(staged, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
			return assembler.result(target, VERSION.game.sha256());
		} finally {
			Files.deleteIfExists(staged);
		}
	}

	/** Rejects damaged or repacked cache entries, including changes to ZIP metadata. */
	public static void verify(Path gameJar) throws IOException {
		VERSION.game.read(gameJar);
	}
}
