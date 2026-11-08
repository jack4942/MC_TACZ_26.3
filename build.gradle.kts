// TaCZ -> NeoForge 26.3 : M0 build baseline
//
// This file is a STARTING POINT, not a finished build script.
// Derived from origin/1.21.1 build.gradle.kts, with the 26.3 toolchain applied.
// Verified 2026-11-08: NeoForge 26.3.0.101 / MDG 2.0.148 / Gradle >= 9.1.0 / Java 25.
//
// Expected first result: a LOT of compile errors. That is the input for
// scripts/dump-errors.sh + the staged worklist, not a failure of this file.
//
// 26.x changes applied here vs 1.21.1:
//   - Java 21 -> 25, options.release = 25
//   - Gradle 8.12 -> 9.1.0+
//   - MDG 2.0.74 -> 2.0.148
//   - Parchment removed (26.1+ ships official names, no obfuscation)
//   - MixinGradle / refmap: not needed on 26.x, do not add them back
//   - neoforge.mods.toml: no modLoader/loaderVersion, mixin configs trimmed
//
// TODO(M0): confirm the MDG 2.0.148 equivalent of additionalRuntimeClasspath
//          on Gradle 9. The 1.21.1 build used
//          additionalRuntimeClasspathConfiguration(...) inside runs.configureEach.
//          Verify against docs.neoforged.net/toolchain/docs/plugins/mdg before
//          re-enabling; if it was removed, use the documented replacement.

plugins {
    alias(libs.plugins.moddev)
}

val id = project.property("mod_id") as String
group = project.property("maven_group") as String
version = project.property("mod_version") as String

base {
    archivesName.set(project.property("archives_base_name") as String)
}

neoForge {
    version = libs.versions.neoforge.asProvider().get()

    // No parchment {} block: Mojang ships official parameter names since 26.1.
    validateAccessTransformers = true

    runs {
        configureEach {
            systemProperty("forge.logging.console.level", "debug")
            // TODO(M0): restore runtime libraries with the MDG 2.0.148 API.
            // dependencies {
            //     additionalRuntimeClasspathConfiguration(libs.org.apache.commons.math3)
            //     additionalRuntimeClasspathConfiguration(libs.com.github.figuraMC.luaj.core)
            //     additionalRuntimeClasspathConfiguration(libs.com.github.figuraMC.luaj.jse)
            //     additionalRuntimeClasspathConfiguration(libs.org.apache.bcel)
            // }
        }

        create("client") {
            client()
            gameDirectory = file("run/client_a")
        }

        create("client2") {
            client()
            gameDirectory = file("run/client_b")
            programArguments = listOf("--username", "mayday_memory")
        }

        create("server") {
            server()
            gameDirectory = file("run/server")
            jvmArguments.addAll("-Xmx6G", "-Xms6G")
        }

        create("data") {
            data()
        }
    }

    mods {
        create(id) {
            sourceSet(sourceSets["main"])
        }
    }

    unitTest {
        enable()
        testedMod.set(mods[id])
    }
}

repositories {
    mavenLocal()
    mavenCentral()
    maven("https://neoforged.forgecdn.net/releases")
    maven("https://jitpack.io") {
        content {
            includeGroup("com.github.rtyley")
            includeGroup("com.github.FiguraMC.luaj")
            includeGroup("com.github.mcmodderanchor")
        }
    }
    maven("https://maven.shedaniel.me")
    maven("https://maven.kosmx.dev")
    maven("https://maven.blamejared.com")
    maven("https://repo.sleeping.town") { content { includeGroup("dev.emi") } }
    maven("https://maven.architectury.dev") { content { includeGroup("dev.architectury") } }
    maven("https://maven.latvian.dev/releases") {
        content {
            includeGroup("dev.latvian.mods")
            includeGroup("dev.latvian.apps")
        }
    }
    exclusiveContent {
        forRepository { maven { name = "CaffeineMC"; url = uri("https://maven.caffeinemc.net/releases") } }
        filter { includeGroup("net.caffeinemc") }
    }
    exclusiveContent {
        forRepository { maven { name = "Modrinth"; url = uri("https://api.modrinth.com/maven") } }
        filter { includeGroup("maven.modrinth") }
    }
    exclusiveContent {
        forRepository { maven { name = "CurseForge"; url = uri("https://cursemaven.com") } }
        filter { includeGroup("curse.maven") }
    }
    flatDir { dir("libs") }
}

dependencies {
    // ---- Pure Java: version-independent, safe on 26.3 ----------------------
    implementation(libs.org.commonmark.commonmark)
    implementation(libs.org.apache.commons.math3)
    jarJar(libs.org.apache.commons.math3)
    implementation(libs.com.github.figuraMC.luaj.core)
    jarJar(libs.com.github.figuraMC.luaj.core)
    implementation(libs.com.github.figuraMC.luaj.jse)
    jarJar(libs.com.github.figuraMC.luaj.jse)
    implementation(libs.org.apache.bcel)
    jarJar(libs.org.apache.bcel)
    compileOnly(libs.com.maydaymemory.mae)

    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)

    // ---- Restored on 26.3 (coordinates verified via maven metadata, 2026-11-08)
    implementation(libs.cloth.config.neoforge)
    compileOnly(libs.jei.common.api)
    compileOnly(libs.jei.neoforge.api)
    runtimeOnly(libs.jei.neoforge)

    // ---- 26.3 native ecosystem (compileOnly; not packaged) ----------------
    compileOnly(libs.modrinth.iris)
    compileOnly(libs.modrinth.shoulder.surfing)
    compileOnly(libs.modrinth.carry.on)
    compileOnly(libs.modrinth.sodium)

    // ---- TEMPORARY COMPILE-TIME BRIDGE - NOT FOR RELEASE ------------------
    // Toggle in gradle.properties: compat.legacyBridge=true|false
    // These are 1.21.1 jars, added compileOnly ONLY to make the old compat/
    // classes resolvable while the vanilla/NeoForge layer is being ported.
    // They are NOT packaged, NOT on the runtime classpath, NOT in mods.toml.
    // Set the flag to false and delete this block before the first
    // runClient/runServer on 26.3, then replace each compat layer with a
    // 26.3-native API or a local no-op stub (see out/compat-surface.md).
    if (project.findProperty("compat.legacyBridge")?.toString() == "true") {
        compileOnly(libs.bridge.simplebedrockmodel)
        compileOnly(libs.bridge.playeranimator)
        compileOnly(libs.bridge.acceleratedrendering)
        compileOnly(libs.bridge.sable)
        compileOnly(libs.bridge.framework)
        compileOnly(libs.bridge.controllable)
    }

    // ---- Still genuinely blocked / needs a decision -----------------------
    // * sable-companion-common-1.21.1:1.6.0 - artifact unreachable on any
    //   configured repo; dev.ryanhcode.sable.companion.math still missing.
    // * PlayerAnimator: a 26.3 build EXISTS (1.2.9) but the library was fully
    //   rewritten under com.zigythebird.playeranim* - zero dev.kosmx.playerAnim
    //   classes remain. The old bridge does NOT make it runtime-compatible.
    // * Iris 26.3: 3/4 referenced classes present, FullyBufferedMultiBufferSource
    //   was removed with the 26.2 rendering rewrite.
    // * Shoulder Surfing 26.3: 2/4 referenced classes present.
    // * EMI: no 26.x build; compat/emi excluded from the source set above.
    // * accelerated-rendering / sable / oculus / optifine: no 26.x build.
}

java {
    toolchain.languageVersion = JavaLanguageVersion.of(25)
    withSourcesJar()
}

// EMI has no 26.x build (verified 2026-11-08 via Modrinth API: its NeoForge
// artifacts stop at 1.1.24+1.21.1, and there are zero 26.3 Fabric artifacts).
// The 4 classes under compat/emi are referenced ONLY from within that package
// (no core file, no mixin config, no service entry points at them), so keeping
// them out of the compile is safe and fully reversible. Restore this exclude
// as soon as EMI ships a 26.3 build.
sourceSets["main"].java.exclude("com/tacz/guns/compat/emi/**")

tasks.withType<JavaCompile> {
    options.encoding = "UTF-8"
    options.release.set(25)
    // Surfacing deprecations helps find APIs removed in the next drop.
    options.compilerArgs.add("-Xlint:deprecation")
    // javac stops at 100 errors by default. A port spanning 9 breaking drops
    // needs the FULL error list, otherwise the report is silently truncated.
    options.compilerArgs.addAll(listOf("-Xmaxerrs", "10000"))
}

tasks.test {
    useJUnitPlatform()
}

tasks.processResources {
    val properties = mapOf(
        "id" to id,
        "version" to project.version,
        "name" to project.property("mod_name") as String,
        "minecraft_version" to libs.versions.minecraft.range.get(),
        "loader_version" to libs.versions.neoforge.range.get()
    )
    filteringCharset = "UTF-8"
    inputs.properties(properties)
    filesMatching("META-INF/neoforge.mods.toml") { expand(properties) }
}
