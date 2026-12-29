import java.io.OutputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.Properties

plugins {
    id("java-library")
    id("com.gradleup.shadow") version "9.0.0"
    id("xyz.jpenilla.run-paper") version "3.0.2"
}

val mcVersion: String = project.findProperty("mcVersion") as String? ?: "1.16.5"
val nextProtocol = mcVersion.startsWith("26.")
val versionDir = if (mcVersion.startsWith("1.21") || nextProtocol) "v121" else "v116"
val compileApiVersion = if (nextProtocol) "1.21.11" else mcVersion
val modern = versionDir == "v121"

group = "me.everyone.oculusai"
// Keep build outputs and Gradle reports inside this standalone workspace.
layout.buildDirectory.set(layout.projectDirectory.dir("build"))
base {
    archivesName.set(rootProject.name)
}
version = (project.findProperty("pluginVersion") as String?)
    ?.takeIf { it.isNotBlank() }
    ?: error("pluginVersion is not set in gradle.properties")

val protocolLib = Properties().apply {
    file("protocollib.properties").inputStream().use(::load)
}
val protocolLibVersion = checkNotNull(protocolLib.getProperty("version"))
val protocolLibSha256 = checkNotNull(protocolLib.getProperty("sha256"))
val protocolLibRelease = configurations.create("protocolLibRelease") {
    isCanBeConsumed = false
    isTransitive = false
}

repositories {
    exclusiveContent {
        forRepository {
            ivy {
                name = "protocolLibGitHubRelease"
                url = uri("https://github.com/dmulloy2/ProtocolLib/releases/download")
                patternLayout { artifact("[revision]/[artifact].[ext]") }
                metadataSources { artifact() }
            }
        }
        filter { includeModule("oculusai.vendor", "ProtocolLib") }
    }
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://repo.codemc.io/repository/maven-releases/")
}

sourceSets {
    // Keep the inactive engine covered by tests, outside the shipped plugin.
    test { java.srcDir("src/disabled/java") }
    main {
        java.srcDirs("src/main/java", "src/$versionDir/java")
        resources.srcDirs("src/main/resources", "src/$versionDir/resources")
    }
}

val packetApiBundle = configurations.create("packetApiBundle") {
    isCanBeConsumed = false
    isTransitive = false
}

dependencies {
    compileOnly(project(":packetapi"))
    add(packetApiBundle.name, project(":packetapi"))
    compileOnly("io.netty:netty-transport:4.1.115.Final")
    testImplementation(project(":packetapi"))
    if (modern) {
        compileOnly("io.papermc.paper:paper-api:$compileApiVersion-R0.1-SNAPSHOT")
        testImplementation("io.papermc.paper:paper-api:$compileApiVersion-R0.1-SNAPSHOT")
    } else {
        compileOnly("com.destroystokyo.paper:paper-api:1.16.5-R0.1-SNAPSHOT")
        testImplementation("com.destroystokyo.paper:paper-api:1.16.5-R0.1-SNAPSHOT")
    }

    testImplementation(platform("org.junit:junit-bom:5.10.2"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation("com.google.code.gson:gson:2.10.1")
}

val release = if (modern) 21 else 16

java {
    toolchain.languageVersion = JavaLanguageVersion.of(21)
}

runPaper {
    folia {
        registerTask()
    }
}

configurations.compileClasspath {
    attributes {
        attribute(org.gradle.api.attributes.java.TargetJvmVersion.TARGET_JVM_VERSION_ATTRIBUTE, 21)
    }
}
configurations.testCompileClasspath {
    attributes {
        attribute(org.gradle.api.attributes.java.TargetJvmVersion.TARGET_JVM_VERSION_ATTRIBUTE, 21)
    }
}

configurations.testRuntimeClasspath {
    attributes {
        attribute(org.gradle.api.attributes.java.TargetJvmVersion.TARGET_JVM_VERSION_ATTRIBUTE, 21)
    }
}

val offlineProtocolLib = layout.projectDirectory.file("vendor/ProtocolLib.jar").asFile
val protocolLibInput = providers.provider {
    if (offlineProtocolLib.isFile) offlineProtocolLib else protocolLibRelease.singleFile
}
val embeddedProtocolLib = layout.buildDirectory.file("generated/embedded/ProtocolLib.jar")
val prepareProtocolLib = tasks.register("prepareProtocolLib") {
    inputs.file(protocolLibInput).withPathSensitivity(PathSensitivity.NONE)
    inputs.property("expectedSha256", protocolLibSha256)
    outputs.file(embeddedProtocolLib)
    doLast {
        val source = protocolLibInput.get()
        val sha256 = MessageDigest.getInstance("SHA-256")
        source.inputStream().buffered().use { input ->
            DigestInputStream(input, sha256).transferTo(OutputStream.nullOutputStream())
        }
        val actual = sha256.digest().joinToString("") { "%02x".format(it) }
        check(actual == protocolLibSha256) {
            "ProtocolLib $protocolLibVersion: SHA-256 $actual differs from $protocolLibSha256"
        }
        source.copyTo(embeddedProtocolLib.get().asFile, overwrite = true)
    }
}

tasks {
    withType<JavaCompile>().configureEach {
        options.release.set(release)
    }

    test {
        useJUnitPlatform()
    }

    runServer {
        runDirectory.set(layout.projectDirectory.dir("run"))
        jvmArgs("-Xms2G", "-Xmx2G", "-Djava.net.preferIPv4Stack=true")
        minecraftVersion(mcVersion)
        downloadPlugins {
            hangar("ProtocolLib", protocolLibVersion)
            url("https://download.luckperms.net/1675/bukkit/loader/LuckPerms-Bukkit-5.5.88.jar")
        }
    }

    named<xyz.jpenilla.runpaper.task.RunServer>("runFolia") {
        jvmArgs("-Xms2G", "-Xmx2G", "-Djava.net.preferIPv4Stack=true")
        minecraftVersion(mcVersion)
        runDirectory.set(layout.projectDirectory.asFile.parentFile.resolve("tests/servers/run-folia"))
        downloadPlugins {
            hangar("ProtocolLib", protocolLibVersion)
            url("https://download.luckperms.net/1675/bukkit/loader/LuckPerms-Bukkit-5.5.88.jar")
        }
        doFirst {
            if (!modern) {
                error("Folia requires 1.20+ (current: $mcVersion)")
            }
        }
    }

    val resourcePack = register<Zip>("resourcePack") {
        from("src/main/pack")
        archiveFileName.set("OculusAI-pack.zip")
        destinationDirectory.set(layout.buildDirectory.dir("pack"))
        isPreserveFileTimestamps = false
        isReproducibleFileOrder = true
    }

    processResources {
        from(packetApiBundle) {
            into("libs")
            rename { "OculusPacketAPI.jar" }
        }
        duplicatesStrategy = DuplicatesStrategy.INCLUDE
        from(resourcePack) {
            into("pack")
        }
        inputs.property("flavour", mcVersion)
        inputs.property("buildVersion", project.version.toString())
        filesMatching(listOf("plugin.yml", "build.properties")) {
            expand("version" to project.version, "flavour" to mcVersion)
        }
    }

    shadowJar {
        archiveClassifier.set(mcVersion)
    }

    build {
        dependsOn(shadowJar)
    }

    jar {
        enabled = false
    }
}
