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

    // ---- BLOCKED on 26.3: restore group by group during M6 ----------------
    // NOTE: compat/ is woven into 32 core files. Only compat/emi is safe to
    // exclude (see sourceSets exclusion below); the others must be ported.
    //
    // [HARD BLOCK] simplebedrockmodel - no 26.x build. 16 files depend on it.
    //   Options: fork+port the library, or inline the bedrock model parser.
    // [HARD BLOCK] player-animation-lib - no official 26.3 NeoForge build.
    //   8 compat files + third-person animation core. Decide: port / stub / drop.
    // [HARD BLOCK] emi - NO 26.x build at all (neoforge stops at 1.21.1).
    //   4 files in compat/emi, excluded from compile below.
    //
    // [AVAILABLE on 26.3] restore with fresh coordinates when needed:
    //   iris / sodium  26.3 builds             (3 files; Oculus/Embeddium is dead)
    //   shoulder-surfing-reloaded 26.3-5.x     (3 files)
    //   controllable / framework 26.3          (2 files)
    //   carry-on       2.12.1                   (1 file)
    //
    // [DROP] accelerated-rendering, sable, sable-companion, Create,
    //        Create Aeronautics, Oculus/Embeddium: no 26.x build.
    //        Remove compat/ar, compat/sable, compat/optifine, compat/oculus.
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
