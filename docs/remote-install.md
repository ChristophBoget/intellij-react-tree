# Remote installation

1. Build the ZIP locally with `./scripts/package-local.sh`.
2. Record `sha256sum frontend/build/distributions/*.zip` and transfer that archive through the approved organization mechanism.
3. On the remote host/backend IDE, install the ZIP from the Plugins settings (or the administrator-approved plugin directory), then restart the backend.
4. Install the same checksum and version in the local JetBrains Client, then reconnect.
5. Open a representative React project and verify that **React Component Graph** appears, an editor action opens it, and it analyzes remote files.

ZIP/JAR installation does not synchronize between remote backend and local client. Repeat both installations for upgrades and removals. Server administrators should choose their own approved copy path and permissions; this project deliberately does not prescribe a privileged filesystem location.

If the tool window is absent, confirm the JavaScript plugin is enabled, the backend IDE is build 262 (2026.2) or newer, and the archive checksum matches on both sides. If analysis says indexing, wait for smart mode and refresh.
