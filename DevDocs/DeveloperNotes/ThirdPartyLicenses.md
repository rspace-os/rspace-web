# Third-party licenses file

Every WAR built with `-DgenerateReactDist` (all CI and release builds) ships `ui/dist/third-party-licenses.txt`, served at `/ui/dist/third-party-licenses.txt` without login and linked from the About RSpace dialog. It lists each third-party component the WAR contains, with its license and the full license texts and notices.

## How it is built

The `generateReactDistFiles` Maven profile (`-DgenerateReactDist`, used by every WAR build) builds it from three sources:

| Source | Covers | Produced by |
|---|---|---|
| `target/third-party/bom.json` and `target/third-party/jars/` | Runtime jars in `WEB-INF/lib` | `cyclonedx-maven-plugin` (SBOM with license texts) and `maven-dependency-plugin` `unpack-dependencies` (each jar's own LICENSE and NOTICE files), both in `generate-resources` |
| `ui/dist/.vite/licenses.json` and `ui/dist/.vite/bundled-packages.json` | npm packages in the Vite bundle | Vite's `build.license` option (one license file per package), and the `rspace:bundled-packages` plugin in `vite.config.ts` (each package's folder, so the script can read its NOTICE files). The WAR excludes both files |
| `scripts/third-party/vendored.json` | Code committed under `src/main/webapp/scripts` and `styles`, fonts in `src/main/resources/fonts`, Java source files copied from other projects, npm packages copied rather than bundled (TinyMCE), and license fixes for jars and npm packages with missing or wrong license data | Kept by hand |

`pnpm run licenses` (`scripts/third-party-licenses.ts`) merges them in `prepare-package`. A component's texts are its own license files, plus any declared text they do not already contain (the SBOM's text for a jar, the standard text for an npm package), so a file that only names its license still gets the full text. Blank texts and `404: Not Found` texts are dropped; cyclonedx-core-java ships that text for deprecated SPDX ids such as `GPL-2.0`, and the SBOM copies it. A component with no text falls back to `scripts/third-party/licenses/spdx/<SPDX id>.txt` when its license is a single SPDX id. Each distinct text is printed once.

The SBOM step needs network access, so `mvn -o package -DgenerateReactDist` fails.

## When the build fails

The script fails when:

- a shipped component has no license, no license text, or only texts with no copyright holder (a template such as `Copyright (c) <year> <owner>`, or the bare OFL-1.1 text);
- an MIT, BSD or ISC component has no text that names a copyright holder;
- an override matches no shipped component, or the package's own license data (its license id and license files) differs from the `checked` value its upstream texts were checked against;
- an unpacked jar folder has no SBOM entry, or a bundled npm package has NOTICE files but no entry in Vite's license data;
- a path in `vendored.json` no longer exists.

Fix it in `scripts/third-party/vendored.json`:

- **New jar or npm package with no or wrong license data**: add an entry under `overrides`, keyed `groupId:artifactId` or by npm package name, with the license and, if the package ships none, its license text fetched verbatim from the project at that version, with the URL in `source`. Override texts replace the package's own, so they record in `checked` what the package itself said when they were checked; the failure message gives the value to copy. A version bump that keeps the same license data passes. When it fails on `checked`, look at the new version's license files, update the override's text if needed, then copy the new `checked` value. An override with only a `license` keeps the package's own texts and adds the standard text for that license. When the project publishes no license file naming a copyright holder, name the holder it does publish (for example a package.json `author` or a jar manifest's `Bundle-Vendor`) and say where in `source`; set `noCopyrightHolder` only when there is none.
- **Vendored code added, changed or removed**: add, update or remove its `vendored` entry. Prefer the folder's own LICENSE file; otherwise use `{ "header": "<file>" }` for a source file whose first comment holds the copyright notice, plus the standard license text. For a font with no license file, copy the copyright and license records from its own metadata (the `name` table). Put texts fetched from upstream in `scripts/third-party/licenses/`, verbatim, with the URL in `source`; standard SPDX texts go in `licenses/spdx/`. Set `modified` when we change the copy.

To run it locally: `pnpm run build`, then the two Maven goals as configured in the profile (or `mvn package -DgenerateReactDist -DskipTests`), then `pnpm run licenses`. `pnpm run test:scripts` runs its unit tests.
