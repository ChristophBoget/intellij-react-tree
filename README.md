# React Component Graph for JetBrains IDEs

React Component Graph is a static React relationship explorer for WebStorm and IntelliJ IDEA Ultimate with JavaScript support enabled. It models a graph rather than a tree: a component may be rendered by many parents, and cycles are represented without recursive expansion.

This first release provides the plugin skeleton, versioned graph protocol, bounded traversal core, and an accessible native tool window. The view intentionally labels JSX candidates until the JavaScript PSI resolver supplies a resolved relationship; it never represents a runtime-perfect React mount tree.

## Compatibility

- WebStorm and IntelliJ IDEA Ultimate 2026.2 (build 262) or newer, with JavaScript support enabled. There is no upper build limit; CI checks the plugin weekly against current JetBrains releases.
- IntelliJ IDEA Ultimate only, with the JavaScript plugin enabled.
- JDK 21+ to build. The Gradle Wrapper downloads Gradle automatically; bytecode targets the IDE's JDK 21 baseline.
- IntelliJ Community is not supported.

## Build and install

Build the archive on a developer workstation/JetBrains Client or in CI — **not on the Remote Development backend server**. The backend needs only the finished ZIP. This avoids downloading a full IDE distribution and keeps build caches off the server.

To build against the IntelliJ IDEA Ultimate installation already on the developer workstation, pass the IDE installation directory (the directory containing `bin/`, `lib/`, and `plugins/`). This avoids downloading WebStorm:

```bash
PLATFORM_PATH="/path/to/IntelliJ IDEA Ultimate"
./gradlew -PplatformPath="$PLATFORM_PATH" test :frontend:buildPlugin
PLATFORM_PATH="/path/to/IntelliJ IDEA Ultimate" ./scripts/package-local.sh
PLATFORM_PATH="/path/to/IntelliJ IDEA Ultimate" ./scripts/verify-local-archive.sh
```

On macOS, the installation directory is the app bundle's `Contents` folder, for example `/Applications/WebStorm.app/Contents`. Build against the oldest IDE you support. To check the archive against installed IDEs with the JetBrains Plugin Verifier, add `-PverifyIdePaths=/path/to/IDE1:/path/to/IDE2` and run `:frontend:verifyPlugin`. Without that property, `:frontend:verifyPlugin` downloads and checks current JetBrains releases instead.

`platformPath` is intentionally supplied only on the machine that has the local JetBrains Client/IDE. If it is omitted, Gradle resolves the configured WebStorm platform and may download a large IDE archive.

The ZIP is written beneath `frontend/build/distributions/`. In the IDE, select **Settings | Plugins | Install Plugin from Disk**, choose that ZIP, and restart when prompted. To update, install the newer ZIP; to disable or remove it, use the same Plugins page.

## Usage

Open a JS/TS/JSX/TSX file, put the caret in the source, then choose **Show React Component Graph** from the editor menu. The tool window offers direction, depth, filtering, refresh, and a keyboard-accessible relationship list.

## Remote Development

Install the archive on both sides of a Gateway/Connect to Remote session: the local JetBrains Client and the remote backend. They are separate IDE processes and local ZIP installs are **not synchronized automatically**. Keep their plugin versions and checksums identical. See [remote-install.md](docs/remote-install.md) for the operational checklist.

### Remote-server installation

Do not run the **Build and install** commands on the remote backend. Copy the already-built ZIP from the developer workstation or CI artifact store to this server.

1. Build the ZIP and record its checksum:

   ```bash
   ./scripts/package-local.sh
   sha256sum frontend/build/distributions/frontend-*.zip
   ```

2. Copy the exact ZIP to the remote host with your organization's approved transfer mechanism. Do not unpack it yet if you plan to use the installer.
3. Stop the relevant remote backend (or close all Gateway sessions using it). Determine the actual backend plugin directory before changing files:

   - In a connected remote project, open **Help | Diagnostic Tools | Special Files and Folders** and copy the exact **Plugins** path.
   - For a Gateway-downloaded backend, JetBrains documents the backend distribution under `~/.cache/JetBrains/RemoteDev/dist` and its command-line-installed plugins under `~/.local/shared/JetBrains/<IDE-name><IDE-version>`.
   - For a normal Linux IDE installation, the standard user plugin directory is `~/.local/share/JetBrains/<IDE-name><IDE-version>/plugins`. `idea.plugins.path` (or a product-specific custom properties file) can override this, so do not assume a default if the diagnostic path disagrees.

4. On the remote server, run the interactive installer. It discovers the usual directories, asks you to select one or enter the path copied from the IDE, shows the intended extraction location, and requires a `yes` confirmation:

   ```bash
   ./scripts/install-remote-plugin.sh /path/to/frontend-<version>.zip
   ```

   The ZIP is extracted as `<plugins-directory>/frontend/`; preserve this folder structure (`frontend/lib/...`). Do not copy the ZIP itself into the plugins directory and do not extract only its JARs.
5. Start/reconnect the backend. In the local JetBrains Client, use **Settings | Plugins | Install Plugin from Disk** and select the same ZIP, then restart/reconnect when prompted.
6. Verify on both ends that **React Component Graph** is enabled, then open a React project and invoke **Show React Component Graph**. If it is unavailable, inspect the backend log and re-check that the selected directory is the backend's actual **Plugins** path.

The installer is intentionally interactive: a server may use a custom `idea.plugins.path`, a shared home directory, containers, or an administrator-managed IDE. It cannot safely infer those choices. It will never select a directory silently; pass `--target /exact/plugins/path` only after obtaining that path from the backend's diagnostic dialog or administrator.

To upgrade, close the backend, rerun the installer with the new ZIP and the same target, then restart. To remove, close the backend and delete only the `frontend` directory created in that exact plugins path; do not remove the entire plugins directory.

## Semantics, privacy, and limits

An edge means a statically discovered, IDE-resolved JSX usage—not a runtime mount guarantee. Dynamic imports, opaque HOCs, arbitrary `React.createElement`, route configuration, generated sources, conditional runtime behavior, and server/client runtime boundaries need additional adapters. Analysis stays in the IDE process; the graph renderer receives normalized display metadata, not source contents. See [limitations.md](docs/limitations.md).

## Development

`./gradlew :frontend:runIde` starts an isolated IDE. `./gradlew test` runs the protocol and traversal tests. Before handing off an archive, run `./scripts/verify-local-archive.sh`, record its SHA-256, plugin version, and advertised build range.
