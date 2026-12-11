# Changelog

## 0.1.6

- Add a **Back** button that returns to the previously shown component, in the graph and the editor.
- Add a **Hide dynamic** checkbox that removes tags rendering a variable or expression from both the graph and the tree.
- Update the graph by itself shortly after code changes, and remove the **Refresh** button. Direction and Depth already apply immediately, so Refresh had nothing left to do.
- Remove the stray "Graph" label beside the tool window title.
- Stop calling library and alias components dynamic. Members of a package's namespace import (`<SelectPrimitive.ItemText />`), context `Provider`/`Consumer` tags, and anything defined under `node_modules` are now library components. Aliases such as `const SelectGroup = SelectPrimitive.Group` are now project components. Only tags that render a parameter, prop or computed choice are dynamic.

## 0.1.5

- Open the graph at 100%, centered on the component at the caret, instead of shrinking it to fit the window. Large graphs were unreadably small.
- Add zoom buttons (**−**, **+**, and a percentage that resets to 100%) beside **Fit**. Zoom also works with a trackpad pinch, Ctrl/Cmd + scroll, and the **+**, **-** and **0** keys.
- Keep the chosen zoom when the graph changes.
- Wrap the controls row in narrow tool windows.
- Fix `scripts/package-local.sh` and `scripts/verify-local-archive.sh` failing on macOS's built-in Bash when `PLATFORM_PATH` is not set.

## 0.1.4

- Add a **Graph** tab (now the default) that draws the component at the caret and its relationships as boxes and arrows, with native rendering that works in Remote Development. The nested tree moves to a **Tree** tab.
- Show each component's declared props in its box (destructured parameters, TypeScript props types, `memo`/`forwardRef` wrappers, class components), and the props passed at each usage on its arrow.
- Link both views to source: open a component's declaration or the line where it is rendered. The tree gains a right-click menu with **Go to Declaration** and **Go to Usage**.
- Zoom, pan, fit-to-window, tooltips and keyboard navigation in the graph; the filter highlights matching boxes.
- Keep the graph in place after opening source from the panel.
- Remove the unused embedded-browser placeholder.

## 0.1.3

- Resolve React components through the IDE's JavaScript/TypeScript analysis instead of a text scan: default, named, aliased and namespace imports, and `memo`/`forwardRef` wrappers.
- Show the component at the caret as a nested tree of what it renders and what renders it, honoring the Direction and Depth controls.
- Mark cycles, library components and unresolved tags; double-click or Enter navigates to the usage.
- Follow the caret and the selected editor; analysis runs in the background after indexing.
- Fix ancestor traversal, which followed the wrong end of each edge.

## 0.1.2

- Support IntelliJ Platform build 262 (2026.2) and newer, with no upper build limit.
- Build with IntelliJ Platform Gradle Plugin 2.20.1.
- Stop generating forwarding methods for platform interface defaults, removing all deprecated and experimental API usages reported by the Plugin Verifier.
- CI runs the Plugin Verifier against current JetBrains releases, weekly and on every push.
- Build with Kotlin 2.4.21, required to compile against 2026.x platform jars.
- Stop bundling the Kotlin standard library; the IDE provides it.
- Fix `verify-local-archive.sh` rejecting every archive.
- Fix `install-remote-plugin.sh` rejecting valid archives, and installing into a `plugins` subfolder the IDE ignores on Linux.
- Remote development docs: install on the backend only; correct the Linux plugins directory.
- Publish prebuilt ZIPs (with a `.sha256` file) to GitHub Releases automatically when a `v<version>` tag is pushed.

## 0.1.1

- Target IntelliJ Platform build 263 for WebStorm 2026.3 and IntelliJ IDEA Ultimate 2026.3 compatibility.

## 0.1.0

- Initial local-archive release with a React Component Graph tool window.
