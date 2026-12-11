# Remote installation

1. Download the ZIP and its `.sha256` file from a GitHub Release (or build it locally with `./scripts/package-local.sh`).
2. Check the checksum (`sha256sum -c frontend-<version>.zip.sha256`, or record `sha256sum` of a local build) and get the archive onto the server, by downloading it there directly or through the approved organization mechanism.
3. On the remote host, install the ZIP into the backend's plugins directory with `scripts/install-remote-plugin.sh` (see the README for finding that directory; on Linux it is `~/.local/share/JetBrains/<product><version>` itself, with no `plugins` subfolder), then restart the backend.
4. Reconnect. The local JetBrains Client does not need its own copy: this plugin runs only on the backend, which streams its UI to the client.
5. Open a representative React project and verify that **React Component Graph** appears, an editor action opens it, and it analyzes remote files.

ZIP/JAR installation does not synchronize between machines. For upgrades and removals, repeat the backend installation. Server administrators should choose their own approved copy path and permissions; this project deliberately does not prescribe a privileged filesystem location.

If the tool window is absent, confirm the JavaScript plugin is enabled, the backend IDE is build 262 (2026.2) or newer, the archive checksum matches the one you built, and the plugin was extracted into the backend's actual plugins directory. If analysis says indexing, the graph appears by itself when indexing finishes.
