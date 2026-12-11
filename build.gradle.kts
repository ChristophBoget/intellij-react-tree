plugins {
  kotlin("jvm") version "2.4.21" apply false
  kotlin("plugin.serialization") version "2.4.21" apply false
  id("org.jetbrains.intellij.platform") version "2.20.1" apply false
}

allprojects {
  group = providers.gradleProperty("pluginGroup").get()
  version = providers.gradleProperty("pluginVersion").get()
}

tasks.register("packageLocal") {
  group = "distribution"
  description = "Builds the unsigned archive for installation from disk."
  dependsOn(":frontend:buildPlugin")
}

tasks.register("verifyLocalArchive") {
  group = "verification"
  description = "Checks the locally-built plugin archive."
  dependsOn(":frontend:verifyLocalArchive")
}
