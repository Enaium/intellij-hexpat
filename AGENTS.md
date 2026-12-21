# AGENTS.md

## Build

- Gradle 9.9.4, Kotlin 2.5.0, IntelliJ Platform Gradle Plugin 2.13.1.
- Plugin ID: `cn.enaium.hexpat`; version in `build.gradle.kts`.
- Compatibility from `build.gradle.kts` / `gradle.properties`: `sinceBuild = 231`, `untilBuild = 272.*`.

```bash
./gradlew clean test buildPlugin verifyPluginStructure -x buildSearchableOptions
./gradlew runIde
```

Artifact: `build/distributions/intellij-hexpat-<version>.zip`.

`-x buildSearchableOptions` is useful when another sandbox IDE instance is running.

## Dependencies

All runtime dependencies are resolved from Maven Central:

- `cn.enaium:tree-sitter-intellij-adaptor:0.1.0`
- `io.github.tree-sitter:ktreesitter-jvm:0.27.0`
- `cn.enaium.treesitter:treesitter-languages-hexpat-kmp-jvm:1.0.0-fixed.0.1.0`

The hexpat JVM module is declared with a normal transitive dependency in `build.gradle.kts`: its published runtime metadata brings in all five JNI artifacts (`darwin-aarch64`, `darwin-x86_64`, `linux-x86_64`, `linux-aarch64`, `windows-x86_64`). Do not add explicit per-platform JNI declarations unless publication metadata changes.
