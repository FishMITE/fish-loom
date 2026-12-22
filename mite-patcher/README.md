# MITE Patcher for Fish Loom

Java 25 library for assembling the **official (obfuscated) MITE 195 or 196** game JAR locally.
No network, launcher lookup, Gradle API or runtime dependencies. The caller supplies the
original Minecraft 1.6.4 client and the original MITE installer ZIP. Loom owns cache
locking, dependency resolution and subsequent remapping.

```java
import org.moddedmite.patcher.MitePatcher;

// The three-path overload defaults to 196.
var result = MitePatcher.patch(vanillaJar, installerZip, outputJar, 195);
MitePatcher.verify(result.output(), 195);
```

Use a dedicated output path. Both inputs must match the exact releases in
`MiteVersion.java`. The assembler skips vanilla META-INF entries, retains vanilla assets
and overlays only classes from the MITE installer. It never runs installer scripts.
It verifies the staged archive before atomically replacing the destination. A filesystem
without atomic moves will fail the operation. Verification checks the entire canonical
JAR, so a recompressed JAR is considered a cache miss.

To bootstrap mappings from a fresh checkout, run from the Fish Loom root with JDK 25.

```sh
./gradlew :mite-patcher:classes
java -cp mite-patcher/build/classes/java/main org.moddedmite.patcher.MitePatcher \
  195 /path/to/client.jar /path/to/mite-installer-195.zip mite-patcher/build/mite-195.jar
```

## Verification

Run from the Fish Loom root with JDK 25. The unit tests use generated fixtures.

```sh
./gradlew :mite-patcher:test
```

For `:mite-patcher:verify195` or `:mite-patcher:verify196`, supply the original two archives and the **unmapped**
reference JAR produced by FishLoader's existing `patchMite` task.

```sh
./gradlew :mite-patcher:verify196 \
  -PvanillaJar=/path/to/1.6.4.jar \
  -PinstallerZip=/path/to/mite-installer-196.zip \
  -PreferenceJar=../FishModLoader/build/mite-patcher/1.6.4-MITE.jar
```

The result must contain 1,868 classes and 884 resource files and match the reference
byte for byte. Keep the input archives and game JARs outside the source tree.
