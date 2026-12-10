pluginManagement {
  repositories {
    gradlePluginPortal()
    mavenCentral()
  }
}

dependencyResolutionManagement {
  repositories { mavenCentral() }
}

rootProject.name = "intellij-react-tree"
include(":shared", ":backend", ":frontend")
