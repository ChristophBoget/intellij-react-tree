# Analysis limitations

The graph is static analysis. A relationship is reported only when the eventual PSI resolver can identify a JSX component usage; it is not evidence that React mounted the component at runtime.

Supported design targets are local function/class components, ES imports/exports and aliases, JSX tags and fragments, path aliases recognized by the IDE, multiple occurrences, cycles, and project-scoped traversal. Unresolved tags are retained and labelled rather than silently discarded.

Deferred adapters include CommonJS, arbitrary `React.createElement`, runtime-selected components, opaque HOCs, generated sources, routing conventions, lazy/dynamic imports, and server/client runtime semantics. Exclude external/library sources by default; opt in only when needed. No source content is sent to a browser or external service.
