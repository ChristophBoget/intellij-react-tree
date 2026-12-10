import org.gradle.api.DefaultTask
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.TaskAction
import java.util.jar.JarInputStream
import java.util.zip.ZipFile

abstract class VerifyPluginArchive : DefaultTask() {
  @get:InputFile
  abstract val archive: RegularFileProperty

  @TaskAction
  fun verify() {
    val archiveFile = archive.get().asFile
    check(archiveFile.isFile && archiveFile.length() > 0) { "Plugin archive was not created: $archiveFile" }
    ZipFile(archiveFile).use { zip ->
      val pluginJar = zip.entries().asSequence()
        .firstOrNull { it.name.matches(Regex(".*/lib/frontend-[^/]+\\.jar")) }
        ?: error("Plugin JAR is missing")
      JarInputStream(zip.getInputStream(pluginJar)).use { jar ->
        check(generateSequence { jar.nextJarEntry }.any { it.name == "META-INF/plugin.xml" }) {
          "plugin.xml is missing"
        }
      }
      check(zip.entries().asSequence().none { it.name.contains("/test/") || it.name.contains("/build/") }) {
        "Archive contains development assets"
      }
    }
  }
}
