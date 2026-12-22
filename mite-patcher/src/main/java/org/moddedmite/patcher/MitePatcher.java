package org.moddedmite.patcher;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Offline assembler for Minecraft 1.6.4 and the original MITE installer ZIP. */
public final class MitePatcher {
	private static MiteVersion version(int release) {
		return switch (release) {
		case 195 -> MiteVersion.V195;
		case 196 -> MiteVersion.V196;
		default -> throw new IllegalArgumentException("Unsupported MITE release " + release);
		};
	}

	/** Bootstrap an official game JAR before mappings for this release exist. */
	public static void main(String[] args) throws IOException {
		if (args.length != 4) {
			throw new IllegalArgumentException("Expected <release> <vanilla.jar> <installer.zip> <output.jar>");
		}

		System.out.println(patch(Path.of(args[1]), Path.of(args[2]), Path.of(args[3]), Integer.parseInt(args[0])));
	}

	private MitePatcher() {
	}

	public record PatchResult(Path output, int replaced, int added, int retained, String sha256) {
	}

	/**
	 * Writes the official (obfuscated) game JAR. The caller owns cache locking.
	 * The target is replaced only after verification, on a filesystem supporting atomic moves.
	 */
	public static PatchResult patch(Path vanillaJar, Path installerZip, Path outputJar) throws IOException {
		return patch(vanillaJar, installerZip, outputJar, 196);
	}

	public static PatchResult patch(Path vanillaJar, Path installerZip, Path outputJar, int release) throws IOException {
		var version = version(release);
		Path target = outputJar.toAbsolutePath().normalize();
		if (Files.isSymbolicLink(target) || Files.exists(target)
				&& (Files.isSameFile(target, vanillaJar) || Files.isSameFile(target, installerZip))) {
			throw new IOException("Output must be separate from inputs: " + target);
		}

		var assembler = new JarAssembler(version.client.read(vanillaJar), version.installer.read(installerZip), version);
		Path directory = Files.createDirectories(target.getParent());
		Path staged = Files.createTempFile(directory, ".mite-" + release + "-", ".tmp");
		try {
			assembler.write(staged);
			verify(staged, release);
			Files.move(staged, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
			return assembler.result(target, version.game.sha256());
		} finally {
			Files.deleteIfExists(staged);
		}
	}

	/** Rejects damaged or repacked cache entries, including changes to ZIP metadata. */
	public static void verify(Path gameJar) throws IOException {
		verify(gameJar, 196);
	}

	public static void verify(Path gameJar, int release) throws IOException {
		version(release).game.read(gameJar);
	}
}
