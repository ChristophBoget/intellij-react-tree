import org.jetbrains.intellij.platform.gradle.TestFrameworkType

plugins {
  kotlin("jvm")
  id("org.jetbrains.intellij.platform")
}

val localPlatformPath = providers.gradleProperty("platformPath")

kotlin {
  jvmToolchain(21)
  compilerOptions {
    jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
    // Don't generate forwarding methods for platform interface defaults; they pin us to deprecated/experimental APIs.
    jvmDefault.set(org.jetbrains.kotlin.gradle.dsl.JvmDefaultMode.NO_COMPATIBILITY)
  }
}

tasks.withType<JavaCompile>().configureEach { options.release.set(21) }

repositories {
  mavenCentral()
  intellijPlatform { defaultRepositories() }
}

// The IDE provides the Kotlin standard library at runtime; do not ship a second copy in the plugin ZIP.
configurations.named("runtimeClasspath") {
  exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib")
}

dependencies {
  implementation(project(":shared"))
  implementation(project(":backend"))
  intellijPlatform {
    if (localPlatformPath.isPresent) {
      // Build against an existing local IDE instead of downloading a platform archive.
      local(localPlatformPath)
    } else {
      webstorm(providers.gradleProperty("platformVersion"))
    }
    bundledPlugin("JavaScript")
    pluginVerifier()
    zipSigner()
    testFramework(TestFrameworkType.Platform)
  }
  testImplementation(kotlin("test"))
  testImplementation("junit:junit:4.13.2")
  testImplementation("org.opentest4j:opentest4j:1.3.0")
}

intellijPlatform {
  pluginConfiguration {
    id = providers.gradleProperty("pluginId")
    name = providers.gradleProperty("pluginName")
    version = providers.gradleProperty("pluginVersion")
    ideaVersion {
      sinceBuild = providers.gradleProperty("platformSinceBuild")
      // No upper bound: newer IDEs load the plugin; the verifier and CI catch real API breaks.
      untilBuild = provider { null }
    }
  }
  pluginVerification {
    ides {
      // -PverifyIdePaths=/path/to/IDE1:/path/to/IDE2 checks against installed IDEs;
      // otherwise the verifier checks current JetBrains releases in the supported range.
      val localIdes = providers.gradleProperty("verifyIdePaths").orNull
        ?.split(File.pathSeparator)
        ?.filter { it.isNotBlank() }
        .orEmpty()
      if (localIdes.isEmpty()) recommended() else localIdes.forEach { local(it) }
    }
  }
}

val pluginArchive = layout.buildDirectory.file(
  "distributions/frontend-${providers.gradleProperty("pluginVersion").get()}.zip",
)

tasks {
  register<VerifyPluginArchive>("verifyLocalArchive") {
    dependsOn(buildPlugin)
    archive.set(pluginArchive)
  }
}
