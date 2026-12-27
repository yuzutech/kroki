# Changelog

All notable changes to this project are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

Changes land in the `Unreleased` section as part of the pull request that introduces them.
On release, the [Release workflow](.github/workflows/release.yml) rolls this section into a
versioned entry and uses it as the GitHub release notes.

## [Unreleased]

### Fixed

- diagrams.net: the server reported the version 16.2.4 while the `kroki-diagramsnet` companion ships draw.io 29.6.1. `/health` and the OpenAPI description now give the right version, which `task updateVersions` reads from the draw.io assets like it does for the other diagram libraries ([#2354](https://github.com/yuzutech/kroki/pull/2354))
- PlantUML: the options written in an embedded Ditaa diagram are no longer ignored. `@startditaa -E -S`, `@startditaa < --no-shadows, scale=0.7` and `ditaa(--no-shadows, scale=0.7)` in a `@startuml` block are now passed to Ditaa, and the options of the request take precedence. The supported ones are `-A`/`--no-antialias`, `-E`/`--no-separation`, `-r`/`--round-corners`, `-S`/`--no-shadows`, `-T`/`--transparent` and `scale=<number>`, any other text is ignored. A `@startditaa` line with several options no longer returns a PNG image when another format is requested ([#2355](https://github.com/yuzutech/kroki/pull/2355))

## [0.39.0] - 2026-12-26

### Added

- Documentation: the third-party companions page now lists [kroki-pele](https://github.com/delanym/kroki-pele), which adds the `pele` diagram type. It renders Mermaid diagrams to SVG with [Pele](https://pele.run), without a browser and with its own layout and style ([#2351](https://github.com/yuzutech/kroki/pull/2351))

### Changed

- Server image: the default JVM options (the Logback configuration file and the Vert.x logger) moved from the `JAVA_OPTS` environment variable to the entrypoint, and `JAVA_OPTS`, now empty by default, is added after them. Setting `JAVA_OPTS` (for instance to `-Xmx512m`) no longer drops the logging configuration. An option set in `JAVA_OPTS` still overrides a default one, so use `-Dlogback.configurationFile=...` to load another Logback configuration and `-XX:-DisableAttachMechanism` to attach a tool such as `jcmd` or a profiler to the running JVM ([GHSA-7675-xc8p-w6v2](https://github.com/yuzutech/kroki/security/advisories/GHSA-7675-xc8p-w6v2))
- Server image: the arm64 `yuzutech/kroki` image is built on Eclipse Temurin 21.0.13.1 again, like the amd64 image. It stayed on 21.0.13 since 0.37.1 because the arm64 image of 21.0.13.1 was not published yet ([#2352](https://github.com/yuzutech/kroki/pull/2352))
- Server image: the `/usr/local/kroki` directory is now owned by `root`, like the `kroki-server.jar` file it holds, so the server can no longer write to it. A JVM option that writes there, such as `-XX:HeapDumpPath=/usr/local/kroki`, must now point to a directory that the `kroki` user (uid 1001) can write to, for instance a mounted volume ([#2331](https://github.com/yuzutech/kroki/pull/2331))

### Fixed

- diagrams.net: the `kroki-diagramsnet` container now reads the port it listens on from `KROKI_DIAGRAMSNET_PORT`, the name used everywhere else. The former name, `KROKI_DIAGRAMNET_PORT` (without an "S"), still works ([#2330](https://github.com/yuzutech/kroki/pull/2330))
- Documentation: the configuration page now matches the code. It gave the wrong default for the delegate connection pool size (10, not 5), for the Excalidraw assets (bundled in the container, not loaded from a CDN) and for the binary paths, and described `KROKI_CONVERT_TIMEOUT` as a timeout for Java libraries although it only applies to PlantUML. It also documents the settings that were missing (`KROKI_DIAGRAMSNET_HOST`, `KROKI_DIAGRAMSNET_PORT`, `KROKI_BLOCKDIAG_BIN_PATH`, `KROKI_WIREVIZ_BIN_PATH`, `KROKI_BPMN_PROTOCOL_TIMEOUT`, `KROKI_BPMN_CONVERT_TIMEOUT`, `KROKI_DIAGRAMSNET_CONVERT_TIMEOUT`, `KROKI_COMMAND_READ_STDOUT_TIMEOUT`, `KROKI_COMMAND_READ_STDERR_TIMEOUT`, `KROKI_DISPLAY_EXCEPTION_DETAILS`) and the TikZ safe mode. The diagram options page lists the D2 options and themes that were missing, and the manual install page no longer points to the deprecated `KROKI_PORT` ([#2330](https://github.com/yuzutech/kroki/pull/2330))
- PlantUML: a diagram that delegates to Ditaa (`@startditaa` or `ditaa` in a `@startuml` block) no longer returns an empty response with a `200` status, the output of Ditaa is now returned. A `@startditaa` line without options no longer makes the first line of the Ditaa diagram be read as options. The formats that Ditaa does not support (`pdf`, `txt`, `utxt` and `base64`) are rejected with a `400` status for such a diagram ([#2328](https://github.com/yuzutech/kroki/pull/2328))

### Security

- Prevent diagrams.net diagrams from executing arbitrary JavaScript in the headless browser of the `kroki-diagramsnet` companion and from reading the files of its container. The draw.io codec no longer decodes the fields that reach the prototype chain (`__proto__`, `constructor`, `prototype`), and the export page no longer evaluates the scripts of a shape library on demand, the shapes are loaded upfront instead. In the Mermaid, BPMN and diagrams.net companions, a page served from `file://` can now only request the files of its own directory unless the safe mode is `unsafe`, it could previously request any file readable by the companion ([GHSA-f7pc-7m8x-4w8m](https://github.com/yuzutech/kroki/security/advisories/GHSA-f7pc-7m8x-4w8m))
- PlantUML: the `theme` option is now rejected with a `400` status unless it is a theme name (letters, digits, hyphens, underscores and dots). A value with a line break could previously add directives such as `!include` to the diagram source after it was sanitized, which bypassed the safe mode and `KROKI_PLANTUML_INCLUDE_WHITELIST` ([GHSA-559w-4jv3-qqf9](https://github.com/yuzutech/kroki/security/advisories/GHSA-559w-4jv3-qqf9))
- Server image: `kroki-server.jar` and `logback.xml` are now owned by `root` instead of `kroki`, the user the server runs as. Code that a diagram manages to run in the container, through a vulnerability in a diagram library, can no longer replace the server or its logging configuration, and so no longer survives a restart of the container. A `logback.xml` mounted as a volume or copied with `COPY` in a derived image works as before, but editing the file in place (a `RUN` instruction in a derived image, or `docker exec`) now requires `root` (`USER root`, `docker exec -u root`) ([#2331](https://github.com/yuzutech/kroki/pull/2331))
- Bytefield: the `bytefield` process no longer inherits the environment variables of the server, it only gets `PATH`, `SystemRoot` and `NODE_OPTIONS`. The Node.js Permission Model does not restrict `process.env`, so a diagram that escaped the bytefield-svg sandbox could have read the environment of the server, which may hold secrets ([#2331](https://github.com/yuzutech/kroki/pull/2331))
- Prevent `bytefield` diagrams from executing arbitrary commands on the server (unauthenticated remote code execution). A function called without a receiver got the JavaScript global object as `this`, so a diagram could reach `process` with `((fn [] (this-as t t)))` or with a method of the ClojureScript runtime that returns `this`, read with `aget` and called as a plain function (`((aget (list 1 2) "U"))`), write a Java agent to `/tmp` with `node:sqlite` (which the Node.js Permission Model does not restrict), and load it in the JVM of the server through the Java Attach mechanism. The `bytefield` binary now runs in strict mode, where `this` is `undefined` in such a call, and strips the global object of everything Node.js adds to it (`process`, `fetch`, `WebSocket`...). The server starts it with `--no-experimental-sqlite`, and the JVM of the `yuzutech/kroki` image runs with `-XX:+DisableAttachMechanism` ([GHSA-7675-xc8p-w6v2](https://github.com/yuzutech/kroki/security/advisories/GHSA-7675-xc8p-w6v2))
- Prevent `tikz` diagrams from executing arbitrary commands on the server (unauthenticated remote code execution) when the output format is `svg`. A diagram could write a virtual font with `\write`, then make dvisvgm load it by path with a font map special (`\special{pdf:mapline=cmr10 cmr10 <../evil.vf}`), which bypassed the fix for GHSA-h3hf-44rq-5jfq since the font was still in the parent of the directory dvisvgm runs from. The PostScript special inside the font then reached Ghostscript and its `%pipe%` device. The `pdf:mapline` and `pdf:mapfile` specials are now removed from the DVI file, a font loaded by path is rejected, and everything the TeX job wrote is deleted before dvisvgm runs ([GHSA-8584-8g4g-wj58](https://github.com/yuzutech/kroki/security/advisories/GHSA-8584-8g4g-wj58))
- diagrams.net: an element whose `id` is `__proto__` is no longer decoded into `Array.prototype`. The draw.io codec looked up the id of every element in an array, so `<mxGeometry id="__proto__" .../>` wrote its attributes on the prototype of every array of the export page, which the fix for GHSA-f7pc-7m8x-4w8m did not prevent. The maps the codec resolves ids in no longer have a prototype ([GHSA-h2gg-hcg2-xfcx](https://github.com/yuzutech/kroki/security/advisories/GHSA-h2gg-hcg2-xfcx))

### Diagram libraries

- Update D2 to 0.11.0 ([#2341](https://github.com/yuzutech/kroki/pull/2341))
- Update Lini to 1.2.0 ([#2348](https://github.com/yuzutech/kroki/pull/2348))
- Update Graphviz to 16.1.3 ([#2334](https://github.com/yuzutech/kroki/pull/2334))
- Update WaveDrom to 3.11.1 ([#2349](https://github.com/yuzutech/kroki/pull/2349))
- Update Vega to 6.4.2 ([#2339](https://github.com/yuzutech/kroki/pull/2339))
- Update PlantUML to 1.2026.10 ([#2338](https://github.com/yuzutech/kroki/pull/2338))
- Update bpmn-js to 18.33.1 ([#2340](https://github.com/yuzutech/kroki/pull/2340))
- Update Mermaid to 12.4.1 ([#2347](https://github.com/yuzutech/kroki/pull/2347))

## [0.38.0] - 2026-12-11

### Added

- Mermaid: the size of the page used to convert a diagram can be set with the `KROKI_MERMAID_VIEWPORT_WIDTH` and `KROKI_MERMAID_VIEWPORT_HEIGHT` environment variables (default: 800x600 pixels, up to 8192 pixels), so that wide diagrams are less scaled down in PNG and Gantt charts can be made wider ([#2327](https://github.com/yuzutech/kroki/pull/2327))
- `GET /{diagram_type}/source/{source_encoded}` returns the diagram source encoded in the URL as plain text, without converting the diagram ([#2322](https://github.com/yuzutech/kroki/pull/2322))
- Nomnoml and WaveDrom: JSON error responses include the `line` and the `column` of a syntax error in the diagram source ([#2317](https://github.com/yuzutech/kroki/pull/2317))
- Graphviz: JSON error responses include the `line` of a syntax error in the diagram source ([#2312](https://github.com/yuzutech/kroki/pull/2312))
- Pikchr: JSON error responses include the `line` and the `column` of the error in the diagram source ([#2313](https://github.com/yuzutech/kroki/pull/2313))

### Changed

- A diagram source encoded in the URL of a `GET` request is now rejected with a `400` status when it inflates to more than 1 MiB (1048576 bytes), so that a short URL cannot make the server inflate and return several megabytes. Send larger diagrams in the body of a `POST` request ([#2322](https://github.com/yuzutech/kroki/pull/2322))
- Nomnoml: the column of a parse error now starts at 1 in the error message (it used to start at 0), like the `column` of the JSON error response ([#2317](https://github.com/yuzutech/kroki/pull/2317))
- Pikchr: error messages now start with the error and its location, followed by the excerpt of the diagram source printed by Pikchr (the error used to come last), and no longer end with `(exit code 1)` ([#2313](https://github.com/yuzutech/kroki/pull/2313))
- Nomnoml, Bytefield, DBML, WaveDrom, Vega, Vega-Lite, UMLet, WireViz and Ditaa: error messages no longer include a stack trace (JavaScript, Java or Python) or the warnings of the logging library, only the error reported by the diagram library ([#2314](https://github.com/yuzutech/kroki/pull/2314))
- DBML: when a diagram is accepted by the parser but incomplete (an empty table, for instance), the error message now names the faulty element instead of the raw validation report ([#2314](https://github.com/yuzutech/kroki/pull/2314))
- A conversion that times out now returns a `504` status (instead of `500`) with a message that tells the client to simplify the diagram or retry, instead of `Internal Server Error` ([#2310](https://github.com/yuzutech/kroki/pull/2310))
- An invalid JSON request body now returns a `400` status (instead of `500`) with a message that tells where the JSON is invalid ([#2310](https://github.com/yuzutech/kroki/pull/2310))
- Requests rejected before reaching a diagram library (body too large, multipart body, invalid `Origin` header, `diagram_options` that is not an object) now return an `invalid-request` error with a message that explains the cause, instead of `Internal Server Error` ([#2310](https://github.com/yuzutech/kroki/pull/2310))
- Mermaid, BPMN, Excalidraw and diagrams.net: error messages no longer include the stack trace of the companion container, and no longer repeat the error twice ([#2311](https://github.com/yuzutech/kroki/pull/2311))
- Mermaid, BPMN, Excalidraw and diagrams.net: when a companion container fails for a reason that is not the diagram source (for instance, Mermaid is unable to capture a screenshot), the error is now returned with the status code of the companion (`500`) and the `internal` type, instead of a `400` `diagram-error` ([#2311](https://github.com/yuzutech/kroki/pull/2311))
- Mermaid: when the browser is unable to capture a screenshot of a diagram, the error message now gives the size of the diagram and its likely cause (a diagram too large to be converted to a PNG image) instead of a raw `ProtocolError` ([#2311](https://github.com/yuzutech/kroki/pull/2311))
- D2: unless Kroki is running in `UNSAFE` mode, an `icon` or an image naming a local file is now an error instead of being kept as a link in the SVG. ([#2308](https://github.com/yuzutech/kroki/pull/2308))
- D2: in `UNSAFE` mode, icons and images hosted on a private, loopback or link-local address are no longer fetched unless the `D2_ALLOW_PRIVATE_NETWORK` environment variable is set to `1`. ([#2308](https://github.com/yuzutech/kroki/pull/2308))
- D2: error messages no longer include the partially rendered SVG. ([#2308](https://github.com/yuzutech/kroki/pull/2308))

### Security

- Prevent Vega and Vega-Lite diagrams from executing arbitrary commands on the server (unauthenticated remote code execution). Vega 6.4.0 has an expression sandbox escape that lets a specification run arbitrary JavaScript in the `vega` process. The `vega` binary has no access to the file system, the network or subprocesses, but it was compiled with `--allow-ffi` (required to load the native addon of `canvas`), so the script could open the libc with `Deno.dlopen` and call `system()`. The binary now revokes the FFI permission once the addon is loaded, before it parses the specification, and is compiled with `--no-prompt` so the permission cannot be granted again ([GHSA-v656-2g75-x455](https://github.com/yuzutech/kroki/security/advisories/GHSA-v656-2g75-x455))

### Fixed

- Mermaid: the page used to convert a diagram is now 800 pixels wide and 600 pixels high, as intended, instead of 600 pixels wide and 800 pixels high. Wide diagrams (a timeline, for instance) were scaled down to 600 pixels in PNG and looked blurry. A diagram that is as wide as the page (a Gantt chart, for instance) is now 784 pixels wide instead of 584, in SVG as well as in PNG ([#2327](https://github.com/yuzutech/kroki/pull/2327))
- Mermaid: a diagram option whose value is a list (written as `[a,b,c]` or as a JSON array) no longer fails with a `500` error. A list that is neither a plain `[a,b,c]` list nor a JSON array of strings, numbers or booleans is rejected with a `400` error that explains how to write it. Note that Mermaid currently appends the items to its default list instead of replacing it ([mermaid#9133](https://github.com/mermaid-js/mermaid/issues/9133)). Boolean values are now case-insensitive (`True` used to be read as `false`) ([#2323](https://github.com/yuzutech/kroki/pull/2323))
- A diagram that uses CRLF or CR line endings is no longer rejected by the diagram libraries that only support LF (CRLF with nomnoml, CR with D2, DBML, nomnoml, Pikchr and Structurizr). Line endings are now normalized to LF before rendering ([#2326](https://github.com/yuzutech/kroki/pull/2326))
- Graphviz: error messages no longer include the partial image (binary data for a PNG) written by `dot` before it failed ([#2312](https://github.com/yuzutech/kroki/pull/2312))
- A diagram sent in a POST request with `Content-Type: application/x-www-form-urlencoded` (the default of `curl -d`) is no longer rejected with a `400` or `500` `Internal Server Error` when it is longer than 8192 bytes or contains a `%` that is not an escape sequence (a Mermaid `%%` comment, for instance) ([#2310](https://github.com/yuzutech/kroki/pull/2310))
- When a diagram binary exits before reading the whole diagram source, the error of the binary is now returned instead of a `500` `Internal Server Error` (`Broken pipe`) ([#2310](https://github.com/yuzutech/kroki/pull/2310))

### Diagram libraries

- Update D2 to 0.10.0 and use its built-in local-file controls. Manual installations can use the official D2 release. ([#2308](https://github.com/yuzutech/kroki/pull/2308))

## [0.37.1] - 2026-11-23

### Fixed

- Build the arm64 `yuzutech/kroki` image on Eclipse Temurin 21.0.13, since the arm64 image of 21.0.13.1 is not published yet (CVE-2026-114938 only affects x86) ([#2307](https://github.com/yuzutech/kroki/pull/2307))

## [0.37.0] - 2026-11-23

### Added

- Serve an OpenAPI description of the HTTP API at `/openapi.json`, generated from the diagram types and options available on the server ([#2270](https://github.com/yuzutech/kroki/pull/2270))
- Add the `type` of the error (`diagram-error`, `unsupported-format`, `timeout`...) and, when the diagram library reports it, the `line` (and `column`) of the error in the diagram source to JSON error responses. PlantUML, Structurizr and Mermaid errors include a line ([#2296](https://github.com/yuzutech/kroki/pull/2296))

### Changed

- The Mermaid, BPMN, Excalidraw and diagrams.net companion images are now based on `alpine` instead of `node:alpine`, and only include the `node` binary: `npm`, `npx`, Yarn and corepack are no longer available. If you build an image on top of one of them and install packages, install them in a `node:alpine` stage and copy the result, or add the `npm` Alpine package ([#2283](https://github.com/yuzutech/kroki/pull/2283))

### Fixed

- The line reported in PlantUML error messages is now the line of the diagram source: it was off by one when the diagram started with `@startuml`, or when the `theme` option was used, and did not account for leading blank lines and inlined C4 includes ([#2296](https://github.com/yuzutech/kroki/pull/2296))
- The lines reported in Mermaid error messages are now lines of the diagram source: Mermaid ignores comment lines and leading blank lines when counting lines ([#2296](https://github.com/yuzutech/kroki/pull/2296))
- Return a `503 Service Unavailable` error, instead of `400 Bad Request`, when a companion service is overloaded ([#2296](https://github.com/yuzutech/kroki/pull/2296))
- Fix a crash of UMLet on some linux/arm64 hosts, where any diagram containing text returned a `400 Bad Request` error, by building the UMLet and ditaa binaries with GraalVM 25.0.5 ([#2299](https://github.com/yuzutech/kroki/pull/2299))
- Fix ditaa and UMLet diagrams failing on x86-64 CPUs without AVX2 (x86-64-v2 and older): their native binaries are now built for any x86-64 CPU ([#2303](https://github.com/yuzutech/kroki/pull/2303))

### Security

- Prevent `bytefield` diagrams from executing arbitrary commands on the server (unauthenticated remote code execution). bytefield-svg evaluates the diagram source with `sci`, whose sandbox exposes `aget`/`aset`; a diagram could rebind the native `CallSite.getThis` as a property getter, walk `Error.prepareStackTrace` to a frame receiver that is the global object, reach `process` and `child_process`, and run a command. This bypassed the existing `--disallow-code-generation-from-strings` mitigation, which only blocks `eval`/`new Function`. The `bytefield` binary now freezes `Error.prepareStackTrace` so diagram code can no longer obtain `CallSite` objects (closing the escape, including the exfiltration of `process.env`), and the server runs it under the Node.js Permission Model (`--permission`), so even an unknown future escape cannot spawn a child process, access the filesystem, or start a worker ([GHSA-hwvq-g72h-v55j](https://github.com/yuzutech/kroki/security/advisories/GHSA-hwvq-g72h-v55j))
- Update the Java runtime of the server image to Eclipse Temurin 21.0.13.1, which fixes CVE-2026-114938 ("Java4Shell"), a memory corruption in the HotSpot AVX-512 Base64 decoder that can lead to remote code execution ([#2306](https://github.com/yuzutech/kroki/pull/2306))
- Render TikZ SVGs with `dvisvgm` from a directory that contains only the sanitized DVI file. In secure mode an untrusted TikZ diagram could write a virtual font (`.vf`) into its working directory, shadowing an installed one; `dvisvgm` would then resolve it and execute the PostScript specials embedded in its character packets through Ghostscript, bypassing the DVI sanitizer (which only rewrites the top-level DVI) and allowing arbitrary command execution ([GHSA-h3hf-44rq-5jfq](https://github.com/yuzutech/kroki/security/advisories/GHSA-h3hf-44rq-5jfq))
- Remove the npm CLI from the Mermaid, BPMN, Excalidraw and diagrams.net companion images. npm never runs in these containers, but vulnerability scanners reported the packages it bundles, for instance `undici`, `glob`, `minimatch`, `brace-expansion` and `ip-address` ([#2283](https://github.com/yuzutech/kroki/pull/2283))
- Install `@excalidraw/excalidraw`, `react` and `react-dom` as development dependencies in the Excalidraw companion: they are only used to build the browser bundle, and are no longer copied into the runtime image, where vulnerability scanners reported some of their dependencies, for instance `lodash-es` and `nanoid` ([#2285](https://github.com/yuzutech/kroki/pull/2285))
- Prevent D2 diagrams from reading any file readable by the server (for instance `/etc/passwd` or `/proc/self/environ`, which holds the server environment variables) and from making the server fetch an arbitrary URL (SSRF, e.g. against internal services): an `icon` or an image naming a local file or a URL was read or fetched by `d2`, and embedded in the SVG, regardless of `KROKI_SAFE_MODE`. Unless Kroki is running in `UNSAFE` mode, `d2` now runs with `--bundle=false` and with a new `--allow-local-files=false` flag, added by a patch applied when building D2 from source: images are kept as links in the SVG, and importing a file is an error ([GHSA-w5wj-qr95-xm33](https://github.com/yuzutech/kroki/security/advisories/GHSA-w5wj-qr95-xm33))

### Diagram libraries

- Update bytefield-svg to 1.12.0 ([#2290](https://github.com/yuzutech/kroki/pull/2290))
- Update Graphviz to 16.1.1 ([#2293](https://github.com/yuzutech/kroki/pull/2293))

## [0.36.0] - 2026-11-09

### Security

- Send a `Content-Security-Policy: script-src 'none'; object-src 'none'` header on every response, so that a script injected in a diagram (for instance through a diagram library that does not escape user input) cannot run on the Kroki origin when the SVG is opened directly or embedded in an `<iframe>`. The policy can be changed, or removed, with `KROKI_CONTENT_SECURITY_POLICY` ([#2281](https://github.com/yuzutech/kroki/pull/2281))
- Prevent unauthenticated remote code execution on `/tikz/svg` via `\special{ps:...}`, which was still possible despite the previous fix: because of a bug in `dvisvgm` 3.6 ([mgieseki/dvisvgm#306](https://github.com/mgieseki/dvisvgm/pull/306)), the `--no-specials=ps` option was silently ignored, so PostScript specials were still handed off to Ghostscript. PostScript specials (`ps:`, `ps::`, `pst:`, `"`, `!`, `header=`, `psfile=`, `pdffile=`...) are now removed from the DVI file before it is passed to `dvisvgm`
- Prevent a reflected cross-site scripting (XSS) on `/goat/svg` via the `svg-color-dark-scheme` and `svg-color-light-scheme` options: GoAT inserts their values as-is into a `<style>` element of the SVG, so a value containing `</style><script>...` injected an executable script in the diagram. These options now only accept CSS color values (for instance: `#FFF`, `red` or `rgb(0, 0, 0)`), other values are rejected with a 400 error
- Prevent a reflected cross-site scripting (XSS) on `/dbml/svg` via the table `url` setting: the DBML renderer turned its value into a link on the table header without checking the URL scheme, so a `javascript:` URL ran a script when the header was clicked. Links whose scheme is not `http`, `https` or `mailto` (relative links are still allowed) are now removed from the diagram
- Prevent BlockDiag, SeqDiag, ActDiag, NwDiag, PacketDiag and RackDiag diagrams from making the server fetch an arbitrary URL (SSRF, e.g. against internal services or cloud metadata endpoints) or read a local image file: a node's `icon` or `background` naming a URL or a file was fetched or read, and embedded in the output, regardless of `KROKI_SAFE_MODE`. Unless Kroki is running in `UNSAFE` mode, blockdiag now runs with its new `--no-external-images` flag and ignores these images

### Added

- Allow selecting the [TALA](https://d2lang.com/tour/layouts/#tala) layout engine, bundled since D2 0.9.0, with the D2 `layout` option (`layout=tala`). The option previously only accepted `elk` and silently fell back to the default `dagre` layout for any other value ([#2272](https://github.com/yuzutech/kroki/pull/2272))

### Changed

- Compile the server for Java 21 and document Java 21 as the minimum version for the manual install. Java 21 was already required at runtime since Structurizr 6, which is compiled for Java 21: on an older Java version, the server failed to start with an `UnsupportedClassVersionError` ([#2276](https://github.com/yuzutech/kroki/pull/2276))

### Fixed

- Apply the Symbolator `library-name` option, which was never recognized by Symbolator because of a trailing space in the argument name. As documented, the option requires `title` to be set and is ignored otherwise. The documentation of the `title` option is also fixed: it is a flag that adds the component name above the symbol, any value is ignored ([#2277](https://github.com/yuzutech/kroki/pull/2277))

### Diagram libraries

- Update BlockDiag, SeqDiag, ActDiag, NwDiag, PacketDiag and RackDiag to 3.4.3

## [0.35.0] - 2026-11-05

### Security

- Prevent remote code execution through Bytefield diagrams. `bytefield-svg` evaluates its input with [sci](https://github.com/babashka/sci) (a Clojure interpreter) on Node.js, and the sci sandbox exposes `aget`, which lets a crafted diagram traverse the JavaScript prototype chain up to the `Function` constructor and run arbitrary JavaScript (and, in the single-executable `bytefield` binary, OS commands via `process.binding`). The `bytefield` process is now started with `NODE_OPTIONS=--disallow-code-generation-from-strings`, so its V8 context rejects `new Function(...)`/`eval(...)` and the escape no longer works, while legitimate diagrams are unaffected
- Update Node.js to 24.22 in the companion images and the Node.js-based converters of the `yuzutech/kroki` image (previously 24.19), which includes the fix for the Brotli decoder vulnerability CVE-2026-111497. The vulnerable decoder was not reachable in Kroki, as no Brotli data is decompressed with `node:zlib` ([#2243](https://github.com/yuzutech/kroki/pull/2243))
- Prevent diagrams.net image-shape nodes (`shape=image;image=URL`) and background images, as well as Excalidraw image elements, from making the companion's headless Chromium fetch an attacker-controlled URL (server-side request forgery), by applying the request-interception policy already used by the Mermaid companion to the diagrams.net, Excalidraw and BPMN companions: requests are restricted to `file:`/`data:`/same-origin plus an optional operator-configured allowlist (`KROKI_DIAGRAMSNET_ALLOWED_ORIGINS`, `KROKI_EXCALIDRAW_ALLOWED_ORIGINS`, `KROKI_BPMN_ALLOWED_ORIGINS` / `KROKI_ALLOWED_ORIGINS`) unless the gateway runs in `UNSAFE` mode (`KROKI_DIAGRAMSNET_SAFE_MODE`, `KROKI_EXCALIDRAW_SAFE_MODE`, `KROKI_BPMN_SAFE_MODE` / `KROKI_SAFE_MODE`). The diagrams.net companion now also takes the safe mode from the gateway, instead of its own `KROKI_SAFE_MODE` environment variable, to decide whether to inline the images referenced by the diagram ([#2225](https://github.com/yuzutech/kroki/pull/2225))
- Reject every resource request made by Vega and Vega-Lite diagrams unless Kroki is running in `UNSAFE` mode, using a custom Vega loader. The existing check only looked for URLs at known locations of the specification, so a URL computed by a transform was not rejected. It was not exploitable in the published images, as the `vega` binary has no network or file system access ([#2246](https://github.com/yuzutech/kroki/pull/2246))

### Changed

- Update the `yuzutech/kroki` base image to Ubuntu 26.04 LTS (`eclipse-temurin:21.0.12.1_1-jre-resolute`, previously `21.0.9_10-jre-noble`), with dvisvgm 3.6 for TikZ diagrams ([#2209](https://github.com/yuzutech/kroki/pull/2209))

### Fixed

- Fix GoAT diagrams on `linux/arm64`: the `yuzutech/kroki` arm64 image shipped an x86-64 `goat` binary, because it was built for the build platform instead of the target platform ([#2186](https://github.com/yuzutech/kroki/pull/2186))
- Fix UMLet custom drawings, rendered as `java.lang.NullPointerException`, and "all in one" activity and sequence elements, rendered almost empty: UMLet is now built from the upstream 15.1 sources (Kroki reported 15.1 but shipped a fork of UMLet 15.0) ([#2223](https://github.com/yuzutech/kroki/pull/2223))
- Stop installing a C/C++ toolchain (`gcc`, `build-essential`, ...) and development packages in the `yuzutech/kroki` image, pulled by a misspelled `libgirepository` package name (about 240 MB smaller) ([#2199](https://github.com/yuzutech/kroki/pull/2199))
- Report the Pikchr and GoAT versions shipped in the image in `/health` (and in the HTTP cache key): Pikchr reported an older `pikchr.c` artifact (`7269f78c4a` instead of `85e65b9686`) and GoAT reported `undefined` instead of 0.5.1 ([#2205](https://github.com/yuzutech/kroki/pull/2205))
- Fix zombie processes piling up in the Mermaid, BPMN, Excalidraw and diagrams.net containers after a Chromium crash: `tini` now runs as PID 1 to reap them ([#2244](https://github.com/yuzutech/kroki/pull/2244))
- Fix the Excalidraw container taking 8.5 seconds to stop after its first render, and failing the conversions still loading a page at that point with a 400 error: the page and its assets are now served by a dedicated server listening on a random loopback port, which also means they are no longer exposed on port 8004 ([#2247](https://github.com/yuzutech/kroki/pull/2247))
- Fix the error returned when a Vega or Vega-Lite diagram references a URL: it recommended `KROKI_SAFE_MODE=unsafe`, which does not allow loading external resources, as the `vega` binary has no network or file system access. This limitation is now documented ([#2246](https://github.com/yuzutech/kroki/pull/2246))

### Diagram libraries

- Update D2 to 0.9.0 ([#2192](https://github.com/yuzutech/kroki/pull/2192))
- Update erd to 0.2.2, built from the upstream release sources (Kroki reported 0.2.3 but actually shipped erd 0.2.1.0) ([#2188](https://github.com/yuzutech/kroki/pull/2188))
- Update PlantUML (and C4-PlantUML) to 1.2026.9 ([#2190](https://github.com/yuzutech/kroki/pull/2190))
- Update Vega-Lite to 6.5.0 ([#2195](https://github.com/yuzutech/kroki/pull/2195))
- Update bpmn-js to 18.31.1 ([#2211](https://github.com/yuzutech/kroki/pull/2211))
- Update Structurizr to 6.2.4 ([#2216](https://github.com/yuzutech/kroki/pull/2216))
- Update WaveDrom to 3.8.0 ([#2217](https://github.com/yuzutech/kroki/pull/2217))
- Update Mermaid to 12.3.0 ([#2252](https://github.com/yuzutech/kroki/pull/2252))

## [0.34.0] - 2026-10-25

### Added

- Add support for [Lini](https://lini.rs) diagrams (`lini`), with `theme` and `static` options. Local image paths are refused unless `KROKI_SAFE_MODE` is `unsafe` ([#2169](https://github.com/yuzutech/kroki/pull/2169))
- Add a `page` option to TikZ diagrams to render only the specified page in SVG, PNG and JPEG output ([#2167](https://github.com/yuzutech/kroki/pull/2167))

### Changed

- BPMN and diagrams.net conversions are now capped (`KROKI_BPMN_MAX_CONCURRENCY` and `KROKI_DIAGRAMSNET_MAX_CONCURRENCY`, default 6) to bound Chromium memory usage, and the BPMN, diagrams.net and Excalidraw wait queues are bounded like Mermaid's (`KROKI_<SERVICE>_MAX_QUEUE_SIZE`, default 100, and `KROKI_<SERVICE>_QUEUE_TIMEOUT`, default 30s): requests beyond these limits get a `503`. `KROKI_<SERVICE>_MAX_QUEUE_SIZE` can be set to `0` to reject requests immediately when every slot is busy ([#2182](https://github.com/yuzutech/kroki/pull/2182))

### Fixed

- Fix the Mermaid service running out of memory after Chromium crashes: a failure while connecting to the browser or opening a page leaked a concurrency slot, until every request waited forever. The wait queue is now also bounded (`KROKI_MERMAID_MAX_QUEUE_SIZE`, default 100, and `KROKI_MERMAID_QUEUE_TIMEOUT`, default 30s); rejected requests get a `503` ([#2183](https://github.com/yuzutech/kroki/pull/2183))
- Fix the Excalidraw container becoming unresponsive under load (`Runtime.callFunctionOn timed out`, `Target crashed`): pages are now initialized once and reused instead of loading the Excalidraw library for every request, conversions are capped (`KROKI_EXCALIDRAW_MAX_CONCURRENCY`, default 4) and a render taking longer than `KROKI_EXCALIDRAW_CONVERT_TIMEOUT` (default 15s) returns a `408` ([#2182](https://github.com/yuzutech/kroki/pull/2182))
- Fix the BPMN and diagrams.net services leaking their browser connection when opening a page failed ([#2182](https://github.com/yuzutech/kroki/pull/2182))
- Fix the Mermaid, BPMN, diagrams.net and Excalidraw containers ignoring `SIGTERM`: Chrome was closed but the Node.js process kept running (and relaunched Chrome on the next request), so `docker stop` had to wait for its grace period and kill the container. They now stop accepting connections and exit once in-flight conversions are done, or after 8 seconds ([#2182](https://github.com/yuzutech/kroki/pull/2182))
- Reduce log noise in the Chromium-based companion containers (Mermaid, BPMN, Excalidraw, diagrams.net): Chromium output is no longer written unformatted before the JSON logger, harmless Chromium messages (D-Bus, `SharedImageManager`, rejected IPC messages, crashpad dump collection) are logged at debug level, other Chromium output is logged as `warn` instead of `error`, and diagram syntax errors (already returned as a `400`) are logged at debug level instead of `error` ([#2184](https://github.com/yuzutech/kroki/pull/2184))

### Diagram libraries

- Update bpmn-js to 18.31.0 ([#2185](https://github.com/yuzutech/kroki/pull/2185))
- Update Mermaid to 12.2.0 ([#2185](https://github.com/yuzutech/kroki/pull/2185))

## [0.33.0] - 2026-10-05

### Changed

- Mermaid diagrams now use the ELK layout engine by default, as it is bundled with Mermaid 12 (the separate `@mermaid-js/layout-elk` package is no longer included). Use `layout=dagre` (or `layout: dagre` in the diagram frontmatter config) to restore the previous layout

### Diagram libraries

- Upgrade the bundled C4-PlantUML model files from 2.7.0 to 2.14.0, adding the `$borderStyle` and `$borderThickness` parameters for `AddElementTag`/`AddRelTag` (and every other change up to 2.14.0) to the `C4 with PlantUML` diagram type ([#2145](https://github.com/yuzutech/kroki/pull/2145))
- Update bpmn-js to 18.28.0
- Update Mermaid to 12.1.0
- Update the Iconify `logos` icon pack available in Mermaid diagrams to 1.2.15
- Update PlantUML to 1.2026.8
- Update Structurizr to 6.2.3
- Update Vega to 6.4.0
- Update WaveDrom to 3.7.0

## [0.32.1] - 2026-08-12

### Security

- Prevent Vega diagrams from bypassing `KROKI_SAFE_MODE=SECURE`'s URL-loading restriction: the guard only inspected `spec.data` and the direct children of `spec.marks`, so a URL-bearing data definition nested inside a group mark (`marks[].marks[].data[].url`) reached Vega's loader unchecked, allowing SSRF and local file reads (e.g. `file:///etc/passwd`); separately, an `image` mark's `encode.*.url` (e.g. `encode.enter.url`) is fetched directly by the renderer and wasn't inspected at all, allowing SSRF (e.g. against cloud metadata endpoints) even without any `data` block. Fixed by recursively scanning every mark, however deeply nested, for a `url` on either `data` or `encode`

### Diagram libraries

- Update bpmn-js to 18.22.1

## [0.32.0] - 2026-08-03

### Added

- Add `background` and `transparent` options to Ditaa diagrams, to set the background colour of the image or make it transparent
- Add companion service discovery: a companion container not built into Kroki can now register itself as a new diagram type via `POST /services` (with a heartbeat to stay registered, since the registry is in-memory and does not survive a restart). Disabled by default, opt in with `KROKI_ENABLE_COMPANION_DISCOVERY`; secure the registration API with `KROKI_COMPANION_REGISTRATION_TOKEN`. Always disabled while `KROKI_SAFE_MODE` is `SECURE` (the default, including on kroki.io) ([#1423](https://github.com/yuzutech/kroki/issues/1423))

### Security

- Prevent unauthenticated remote code execution on `/tikz/svg` via `\special{ps:...}`: `dvisvgm` hands PostScript specials embedded in the DVI off to Ghostscript, which `dvisvgm` starts with `-dDELAYSAFER` instead of `-dSAFER`, leaving the `%pipe%` device available and allowing arbitrary command execution regardless of `KROKI_SAFE_MODE` — including `SECURE`, since that setting only restricts kpathsea (LaTeX) file access and has no effect on Ghostscript. Fixed by passing `--no-specials=ps` to `dvisvgm` so PostScript specials are never processed
- Prevent BPMN diagram source from executing arbitrary HTML/JavaScript in the companion's headless Chromium page: the diagram source was assigned to the rendering container via `innerHTML` before being handed to bpmn-js, so a crafted request to `/bpmn/svg` could inject an element (e.g. `<img onerror=...>`) that ran script in that page; combined with the browser's `--disable-web-security` flag (same-origin policy disabled), that script could issue cross-origin requests and read the responses. Fixed by clearing the container instead of parsing the diagram source as HTML, and by dropping `--disable-web-security` — the only reason it was set, local file access, is already covered by the shared `--allow-file-access-from-files` flag ([#2089](https://github.com/yuzutech/kroki/pull/2089))
- Stop the headless Chromium instance shared by the Mermaid, BPMN, Excalidraw and diagrams.net companions from phoning home to Google (`update.googleapis.com`, `clients2.google.com`, `android.clients.google.com`, `accounts.google.com`, `www.google.com`) as soon as it launches: several independent Chromium subsystems (GCM device checkin, network-time sync, the component updater, ...) each reach out to their own Google endpoint, so disabling them one flag at a time (`--disable-component-update`, `--disable-domain-reliability`, `--no-pings`) still left some contacting Google — confirmed by packet capture. Fixed by blocking DNS resolution for those exact hosts at the browser level via `--host-resolver-rules` — not a `*.google.com`/`*.googleapis.com` wildcard, so it doesn't also block legitimate diagram-triggered subresources under the same domains (e.g. `fonts.googleapis.com`), which remain governed by the existing `KROKI_*_SAFE_MODE`/`*_ALLOWED_ORIGINS` request policy

### Changed

- Update Node.js base Docker images to 24.18 (Alpine 3.24) for the Mermaid, BPMN, Excalidraw and diagrams.net companions

### Fixed

- Prevent the headless Chromium instance shared by the Mermaid, BPMN, Excalidraw and diagrams.net companions from crashing once it exhausts Docker's default 64MB `/dev/shm`, by passing `--disable-dev-shm-usage` so Chromium falls back to `/tmp`
- Raise the core's HTTP connection pool towards each companion from Vert.x's default of 5 to 10 (configurable via `KROKI_DELEGATE_MAX_POOL_SIZE`), so a degraded companion (e.g. Mermaid restarting Chromium after a crash) doesn't starve unrelated requests of a pooled connection and fail them with a `getting a connection` timeout before the companion itself is actually overloaded

### Diagram libraries

- Update Vega to 6.3.1
- Update bpmn-js to 18.22.0 ([#2114](https://github.com/yuzutech/kroki/pull/2114))
- Update Mermaid to 11.16.0 ([#2119](https://github.com/yuzutech/kroki/pull/2119))
- Update WaveDrom to 3.6.2 ([#2122](https://github.com/yuzutech/kroki/pull/2122))

## [0.31.2] - 2026-07-26

### Security

- Prevent TikZ diagrams in secure mode from reading arbitrary files on the container filesystem via `\input`, `\include`, `\openin`/`\read`, `\lstinputlisting` and similar LaTeX file-access primitives, by restricting kpathsea's `openin_any`/`openout_any` to the current working directory instead of only blocklisting `\verbatiminput`
- Prevent Mermaid flowchart image-shape nodes (`N@{ img: "URL" }`) from making the companion's headless Chromium fetch an attacker-controlled URL on `/svg` and `/png`, by wiring `KROKI_MERMAID_SAFE_MODE`/`KROKI_SAFE_MODE` into a shared Puppeteer request-interception policy (`applyNetworkPolicy`) that restricts requests to `file:`/`data:`/same-origin plus an optional operator-configured allowlist (`KROKI_MERMAID_ALLOWED_ORIGINS` / `KROKI_ALLOWED_ORIGINS`)

### Changed

- Update Node.js base Docker images to 24.18 (Bookworm) ([#2097](https://github.com/yuzutech/kroki/pull/2097))

### Fixed

- Cap concurrent Mermaid conversions (`KROKI_MERMAID_MAX_CONCURRENCY`, default 6) to bound Chromium memory usage; a burst of simultaneous requests could otherwise spin up enough renderer processes to exceed the container's memory limit and crash the service

### Diagram libraries

- Update Structurizr to 6.2.2 ([#2099](https://github.com/yuzutech/kroki/pull/2099))

## [0.31.1] - 2026-07-15

### Changed

- Update Node.js base Docker images to 24.18 (Alpine) and 24.17 (Bookworm) ([#2093](https://github.com/yuzutech/kroki/pull/2093))

### Fixed

- Preserve leading whitespace of the first line in GoAT diagrams ([#2086](https://github.com/yuzutech/kroki/pull/2086))

### Diagram libraries

- Update blockdiag to 3.4.2 ([#2085](https://github.com/yuzutech/kroki/pull/2085))

## [0.31.0] - 2026-06-11

This release adds support for GoAT diagrams and brings back the ELK and tidy-tree layouts in Mermaid 🎉

### Added

- Integrate GoAT (Go ASCII diagrams) ([#2033](https://github.com/yuzutech/kroki/pull/2033))
- Support ELK and tidy-tree alternate layouts in Mermaid ([#2080](https://github.com/yuzutech/kroki/pull/2080))

### Fixed

- Prevent browser leak and bound resource usage in companion containers ([#2076](https://github.com/yuzutech/kroki/pull/2076))

### Diagram libraries

- blockdiag (actdiag, nwdiag, packetdiag, rackdiag, seqdiag) 3.3.0
- BPMN 18.18.0
- diagrams.net 29.6.1
- Excalidraw 0.18.1
- GraphViz 14.1.3
- Mermaid 11.15.0
- PlantUML (and C4) 1.2026.6
- Structurizr 6.2.1
- Vega-Lite 6.4.3
- WaveDrom 3.6.1
