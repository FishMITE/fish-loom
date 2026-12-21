# MITE Patcher for Fish Loom

Java 25 library for assembling the **official (obfuscated) MITE R196** game JAR locally.
No network, launcher lookup, Gradle API or runtime dependencies. The caller supplies the
original Minecraft 1.6.4 client and the original R196 installer ZIP. Loom owns cache
locking, dependency resolution and subsequent remapping.

```java
import org.moddedmite.patcher.MitePatcher;

// All three arguments are java.nio.file.Path values.
var result = MitePatcher.patch(vanillaJar, installerZip, outputJar);
MitePatcher.verify(result.output());
```

Use a dedicated output path. Both inputs must match the exact releases in
`MiteVersion.java`. The assembler skips vanilla META-INF entries, retains vanilla assets
and overlays only classes from the R196 installer. It never runs installer scripts.
It verifies the staged archive before atomically replacing the destination. A filesystem
without atomic moves will fail the operation. Verification checks the entire canonical
JAR, so a recompressed JAR is considered a cache miss.

## Verification

Run from the Fish Loom root with JDK 25. The unit tests use generated fixtures.

```sh
./gradlew :mite-patcher:test
```

For the local integration tests, supply the original two archives and the **unmapped**
reference JAR produced by FishLoader's existing `patchMite` task.

```sh
./gradlew :mite-patcher:verifyR196 \
  -PvanillaJar=/path/to/1.6.4.jar \
  -PinstallerZip=/path/to/mite-installer-1.6.4-R196.zip \
  -PreferenceJar=../FishModLoader/build/mite-patcher/1.6.4-MITE.jar
```

The result must contain 1,868 classes and 884 resource files and match the reference
byte for byte. Keep the input archives and game JARs outside the source tree.
