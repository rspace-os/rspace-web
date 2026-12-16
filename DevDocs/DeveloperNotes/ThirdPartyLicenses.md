# Third-party licenses file

Every WAR built with `-DgenerateReactDist` (all CI and release builds) ships `ui/dist/third-party-licenses.txt`, served at `/ui/dist/third-party-licenses.txt` without login and linked from the About RSpace dialog. It lists each third-party component the WAR contains, with its license and the full license texts and notices.

## How it is built

The `generateReactDistFiles` Maven profile (`-DgenerateReactDist`, used by every WAR build) builds it from three sources:

| Source | Covers | Produced by |
|---|---|---|
| `target/third-party/bom.json` and `target/third-party/jars/` | Runtime jars in `WEB-INF/lib` | `cyclonedx-maven-plugin` (SBOM with license texts) and `maven-dependency-plugin` `unpack-dependencies` (each jar's own LICENSE and NOTICE files), both in `generate-resources` |
| `ui/dist/.vite/licenses.json` | npm packages in the Vite bundle | Vite's `build.license` option |
| `scripts/third-party/vendored.json` | Code committed under `src/main/webapp/scripts` and `styles`, npm packages copied rather than bundled (TinyMCE), and license fixes for jars and npm packages with missing or wrong license data | Kept by hand |

`pnpm run licenses` (`scripts/third-party-licenses.ts`) merges them in `prepare-package`. A component's texts are its own license files, plus any declared text they do not already contain (the SBOM's text for a jar, the standard text for an npm package), so a file that only names its license still gets the full text. Blank texts and the SBOM's `404: Not Found` placeholders are dropped. A component with no text falls back to `scripts/third-party/licenses/spdx/<SPDX id>.txt` when its license is a single SPDX id. Each distinct text is printed once.

The SBOM step needs network access, so `mvn -o package -DgenerateReactDist` fails.

## When the build fails

The script fails when an override matches no shipped component, when a shipped component has no license, no license text, or only texts with no copyright holder (a template such as `Copyright (c) <year> <owner>`, or the bare OFL-1.1 text), or when a path in `vendored.json` no longer exists. Fix it in `scripts/third-party/vendored.json`:

- **New jar or npm package with no or wrong license data**: add an entry under `overrides`, keyed `groupId:artifactId` or by npm package name, with the license and, if the package ships none, its license text fetched verbatim from the project at that version, with the URL in `source`. When the project publishes no license file naming a copyright holder, set `noCopyrightHolder` to say so; the standard text then stands in.
- **Vendored code added, changed or removed**: add, update or remove its `vendored` entry. Prefer the folder's own LICENSE file; otherwise use `{ "header": "<file>" }` for a source file whose first comment holds the copyright notice, plus the standard license text. Put texts fetched from upstream in `scripts/third-party/licenses/`, verbatim, with the URL in `source`; standard SPDX texts go in `licenses/spdx/`. Set `modified` when we change the copy.

To run it locally: `pnpm run build`, then the two Maven goals as configured in the profile (or `mvn package -DgenerateReactDist -DskipTests`), then `pnpm run licenses`. `pnpm run test:scripts` runs its unit tests.
