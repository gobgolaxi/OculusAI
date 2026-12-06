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
version = (project.findProperty("pluginVersion") as String?)
    ?.takeIf { it.isNotBlank() }
    ?: error("pluginVersion is not set in gradle.properties")

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://repo.codemc.io/repository/maven-releases/")
}

sourceSets {
    main {
        java.srcDirs("src/main/java", "src/$versionDir/java")
        resources.srcDirs("src/main/resources", "src/$versionDir/resources")
    }
}

dependencies {
    if (modern) {
        compileOnly("io.papermc.paper:paper-api:$compileApiVersion-R0.1-SNAPSHOT")
        compileOnly("net.dmulloy2:ProtocolLib:5.4.0")
        testImplementation("io.papermc.paper:paper-api:$compileApiVersion-R0.1-SNAPSHOT")
    } else {
        compileOnly("com.destroystokyo.paper:paper-api:1.16.5-R0.1-SNAPSHOT")
        compileOnly("net.dmulloy2:ProtocolLib:5.4.0")
        testImplementation("com.destroystokyo.paper:paper-api:1.16.5-R0.1-SNAPSHOT")
    }

    testImplementation(platform("org.junit:junit-bom:5.10.2"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation("com.google.code.gson:gson:2.10.1")
    testImplementation("net.dmulloy2:ProtocolLib:5.4.0") {
        isTransitive = false
    }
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

tasks {
    withType<JavaCompile>().configureEach {
        options.release.set(release)
    }

    test {
        useJUnitPlatform()
    }

    runServer {
        jvmArgs("-Xms2G", "-Xmx2G", "-Djava.net.preferIPv4Stack=true")
        minecraftVersion(mcVersion)
        downloadPlugins {
            hangar("ProtocolLib", "5.4.0")
            url("https://download.luckperms.net/1675/bukkit/loader/LuckPerms-Bukkit-5.5.88.jar")
        }
    }

    named<xyz.jpenilla.runpaper.task.RunServer>("runFolia") {
        jvmArgs("-Xms2G", "-Xmx2G", "-Djava.net.preferIPv4Stack=true")
        minecraftVersion(mcVersion)
        runDirectory.set(layout.projectDirectory.dir("run-folia"))
        downloadPlugins {
            hangar("ProtocolLib", "5.4.0")
            url("https://download.luckperms.net/1675/bukkit/loader/LuckPerms-Bukkit-5.5.88.jar")
        }
        doFirst {
            if (!modern) {
                error("Folia requires 1.20+ (current: $mcVersion)")
            }
        }
    }

    val resourcePack by registering(Zip::class) {
        from("src/main/pack")
        archiveFileName.set("OculusAI-pack.zip")
        destinationDirectory.set(layout.buildDirectory.dir("pack"))
        isPreserveFileTimestamps = false
        isReproducibleFileOrder = true
    }

    processResources {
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
