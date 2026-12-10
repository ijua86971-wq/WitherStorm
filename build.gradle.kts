plugins {
    java
}

group = "dev.witherstorm"
version = "1.0.0"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

dependencies {
    // Bump this build number if you want a newer Paper 26.3 API
    compileOnly("io.papermc.paper:paper-api:26.3.build.223-stable")
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}

// Flat layout: all files live in the repo root so they are easy to upload from a phone
sourceSets {
    main {
        java {
            setSrcDirs(listOf("."))
            include("*.java")
        }
        resources {
            setSrcDirs(listOf("."))
            include("plugin.yml", "config.yml")
        }
    }
}

tasks.jar {
    archiveFileName.set("WitherStorm.jar")
}
