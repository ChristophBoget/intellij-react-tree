plugins {
  kotlin("jvm")
  id("org.jetbrains.intellij.platform")
}

val localPlatformPath = providers.gradleProperty("platformPath")

kotlin {
  jvmToolchain(21)
  compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21) }
}

tasks.withType<JavaCompile>().configureEach { options.release.set(21) }

repositories {
  mavenCentral()
  intellijPlatform { defaultRepositories() }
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
  }
  testImplementation(kotlin("test"))
}

intellijPlatform {
  pluginConfiguration {
    id = providers.gradleProperty("pluginId")
    name = providers.gradleProperty("pluginName")
    version = providers.gradleProperty("pluginVersion")
    ideaVersion {
      sinceBuild = providers.gradleProperty("platformSinceBuild")
      untilBuild = providers.gradleProperty("platformUntilBuild")
    }
  }
}

val pluginArchive = layout.buildDirectory.file(
  "distributions/frontend-${providers.gradleProperty("pluginVersion").get()}.zip",
)

tasks {
  patchPluginXml { sinceBuild = providers.gradleProperty("platformSinceBuild"); untilBuild = providers.gradleProperty("platformUntilBuild") }
  register<VerifyPluginArchive>("verifyLocalArchive") {
    dependsOn(buildPlugin)
    archive.set(pluginArchive)
  }
}
