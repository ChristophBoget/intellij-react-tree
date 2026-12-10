plugins {
  kotlin("jvm")
}

kotlin {
  jvmToolchain(21)
  compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21) }
}

tasks.withType<JavaCompile>().configureEach { options.release.set(21) }

dependencies {
  implementation(project(":shared"))
  testImplementation(kotlin("test"))
}
