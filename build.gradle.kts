plugins {
  kotlin("jvm") version "2.2.21" apply false
  kotlin("plugin.serialization") version "2.2.21" apply false
  id("org.jetbrains.intellij.platform") version "2.10.4" apply false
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
