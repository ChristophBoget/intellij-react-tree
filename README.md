# React Component Graph for JetBrains IDEs

React Component Graph is a static React relationship explorer for WebStorm and IntelliJ IDEA Ultimate with JavaScript support enabled. It models a graph rather than a tree: a component may be rendered by many parents, and cycles are represented without recursive expansion.

It uses the IDE's own JavaScript/TypeScript code analysis to resolve each JSX tag to its component declaration, following default, named, aliased and namespace imports and `memo`/`forwardRef` wrappers. It shows what the component at the caret renders and what renders it, as a nested tree. It is static analysis, not a runtime-perfect React mount tree.

## Compatibility

- WebStorm and IntelliJ IDEA Ultimate 2026.2 (build 262) or newer, with JavaScript support enabled. There is no upper build limit; CI checks the plugin weekly against current JetBrains releases.
- IntelliJ IDEA Ultimate only, with the JavaScript plugin enabled.
- JDK 21+ to build. The Gradle Wrapper downloads Gradle automatically; bytecode targets the IDE's JDK 21 baseline.
- IntelliJ Community is not supported.

## Download

Prebuilt ZIPs are attached to each [GitHub Release](https://github.com/ChristophBoget/intellij-react-tree/releases), with a `.sha256` checksum file. You don't need to build anything to install one:

```bash
gh release download --repo ChristophBoget/intellij-react-tree --pattern 'frontend-*.zip*'
```

(or download it from the Releases page in a browser). Then install it as described below. Build it yourself only if you are changing the plugin or need an unreleased version.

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

Open a JS/TS/JSX/TSX file, put the caret inside a React component, then choose **Show React Component Graph** from the editor's context menu. The tool window follows the caret and has two tabs showing the same result:

- **Graph** (default): boxes and arrows. The component at the caret is highlighted; components that render it are drawn above it, and components it renders below, to the chosen **Depth**. Each component appears once, even when it is rendered from several places. Each box lists the props the component **declares** (from destructured parameters or its TypeScript props type); each arrow is labeled with the props **passed** at that usage (`×2` when it is used more than once). Cycles are drawn as dashed arrows looping back; library components are gray and unresolved tags red, both with dashed borders. Click a box to open the component's declaration, or an arrow's label to open the line where it is rendered. Hover for details. The graph opens at 100%, centered on the component at the caret, and keeps your zoom as the caret moves. Zoom with the **−** and **+** buttons, a trackpad pinch, Ctrl/Cmd + scroll, or the **+** and **-** keys. The percentage button and the **0** key return to 100%, and **Fit** shrinks the whole graph into the window. Drag to pan. Arrow keys move between boxes and Enter opens the selected one.
- **Tree**: the same relationships as a nested, keyboard-friendly tree, with **Renders** and **Rendered by** groups. Double-click a row, or press Enter, to open the component's declaration; right-click for **Go to Declaration** and **Go to Usage**.

Use **Direction** to show what the component renders, what renders it, or both. The filter box narrows the tree and highlights matching boxes in the graph. **Hide dynamic** removes tags that render a variable or expression (such as `<Tag />` where `Tag` is a variable or prop) rather than a known component. An aliased import shows as `Alias → Component` in the tree. The graph follows the caret and updates by itself shortly after you edit code. **Back** returns to the component the graph showed before, opening it in the editor. Analysis waits for indexing to finish.

## Remote Development

For a Gateway/**Connect to Remote** session, install the archive on the **remote backend**. This is a classic (non-split) plugin: it runs only in the backend IDE, and the backend draws its tool window and action and streams them to your local JetBrains Client, so the client does not need its own copy. Local ZIP installs are **not synchronized automatically** between machines; JetBrains only syncs Marketplace plugins. See [remote-install.md](docs/remote-install.md) for the checklist.

The backend IDE must be build 262 (2026.2) or newer, with the JavaScript plugin enabled.

### Remote-server installation

Do not run the **Build and install** commands on the remote backend.

1. Get the ZIP onto the server. Either:

   - download it from a [GitHub Release](https://github.com/ChristophBoget/intellij-react-tree/releases) directly on the server (see **Download** above) and check it with `sha256sum -c frontend-<version>.zip.sha256`, or
   - build it on a workstation (`PLATFORM_PATH="/path/to/IntelliJ IDEA Ultimate" ./scripts/package-local.sh`), record `sha256sum frontend/build/distributions/frontend-*.zip`, copy it to the server with your organization's approved transfer mechanism, and check the checksum there.

   Do not unpack it yet if you plan to use the installer.
2. Find the backend's plugins directory, then stop the backend (or close all Gateway sessions using it):

   - In a connected remote project, open **Help | Diagnostic Tools | Special Files and Folders** and copy the **Plugins** path. Make sure it is a path on the server, not on your workstation.
   - Otherwise, on Linux the default is `~/.local/share/JetBrains/<product><version>` (for example `~/.local/share/JetBrains/WebStorm2026.2`). On Linux that folder **is** the plugins directory; there is no `plugins` subfolder. JetBrains' remote-development page spells the backend location `~/.local/shared/JetBrains/<product><version>`; check which of the two exists on your server.
   - `idea.plugins.path` (or a product-specific custom properties file) can override the default, so prefer the path from the diagnostic dialog when it disagrees.

3. On the remote server, run the interactive installer. It lists the usual directories, asks you to select one or enter the path from step 2, shows where it will extract, and requires a `yes` confirmation:

   ```bash
   ./scripts/install-remote-plugin.sh /path/to/frontend-<version>.zip
   ```

   The ZIP is extracted as `<plugins-directory>/frontend/`; keep this folder structure (`frontend/lib/...`). Do not copy the ZIP itself into the plugins directory and do not extract only its JARs.
4. Start the backend and reconnect.
5. Check that **React Component Graph** is enabled in **Settings | Plugins** (installed on the host), then open a React project and invoke **Show React Component Graph** from the editor's context menu. If it is unavailable, inspect the backend log (`idea.log`) and re-check that the selected directory is the backend's actual plugins path.

The installer is intentionally interactive: a server may use a custom `idea.plugins.path`, a shared home directory, containers, or an administrator-managed IDE, and it cannot safely infer those choices. It never selects a directory silently; pass `--target /exact/plugins/path` only after getting that path from the backend's diagnostic dialog or administrator.

To upgrade, close the backend, rerun the installer with the new ZIP and the same target, then restart. To remove, close the backend and delete only the `frontend` directory created in that plugins path; do not remove the whole plugins directory.

## Semantics, privacy, and limits

An edge means a statically discovered, IDE-resolved JSX usage—not a runtime mount guarantee. Dynamic imports, opaque HOCs, arbitrary `React.createElement`, route configuration, generated sources, conditional runtime behavior, and server/client runtime boundaries need additional adapters. Analysis stays in the IDE process; the graph renderer receives normalized display metadata, not source contents. See [limitations.md](docs/limitations.md).

## Development

`./gradlew :frontend:runIde` starts an isolated IDE. `./gradlew test` runs the protocol and traversal tests. Before handing off an archive, run `./scripts/verify-local-archive.sh`, record its SHA-256, plugin version, and advertised build range.

### Releasing

1. Set `pluginVersion` in `gradle.properties` (for example `0.1.3`) and add a matching `## 0.1.3` section to `CHANGELOG.md`. Commit and push.
2. Tag that commit and push the tag:

   ```bash
   git tag v0.1.3
   git push origin v0.1.3
   ```

The **Release** workflow then builds, tests and verifies the plugin, and publishes a GitHub Release with the ZIP, its `.sha256` file, and that version's changelog section as the notes. It refuses to publish if the tag does not match `pluginVersion` or the changelog has no section for that version. If it fails, fix the problem, delete the tag (`git push --delete origin v0.1.3 && git tag -d v0.1.3`), and tag again.
