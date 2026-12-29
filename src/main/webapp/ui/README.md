# RSpace Frontend

This is the modern parts of the frontend application for RSpace, built with
React and TypeScript. The application serves both as a Single Page Application
(SPA) for Inventory, Gallery, and the Apps page, and provides React islands
embedded within the ELN (Electronic Laboratory Notebook) JSP-based pages.

The [Vite config](./vite.config.ts) defines multiple entry points for these
different application parts -- see the `bundleEntries` object for the complete
list of bundles and their purposes.

Keep entry files mount-only: they find their DOM container, call `createRoot`,
and render inline JSX, but define no components and export nothing. Put
components and shared types in their own modules. Every entry that renders
React, and nothing else, is named `*Entrypoint.tsx`, where Biome rejects
component definitions. A component defined in an entry makes it a Fast Refresh
boundary, so a hot update re-executes it and mounts React twice. Entries that
only expose functions to legacy scripts, such as `legacyI18n.ts` and
`GalleryUtilsEntrypoint.ts`, render nothing and stay plain `.ts`.

The root [package.json](../../../../package.json) defines the dependencies and
scripts for development, testing, and building the application.

## Architecture

The codebase has evolved over time, and as such contains a mix of architectural
patterns. Many of the older pages are still based on JSPs with jQuery, with much
of their JavaScript code in [../scripts](../scripts), with the exception of the
React islands which can be found in [src/CreateGroup](./src/CreateGroup),
[src/Gallery](./src/Gallery) (this is the old Gallery),
[src/my-rspace](./src/my-rspace), [src/system-groups](./src/system-groups),
[src/system-ror](./src/system-ror), and [src/Toolbar](./src/Toolbar).
[src/tinyMCE](./src/tinyMCE) contains TinyMCE plugins, written in React, that
are used in the ELN for the main rich text editor.

Inventory, the Gallery, the Apps page, and some other newer parts of the ELN are
fully React and TypeScript and also live in this directory. They can be found in
[src/Inventory](./src/Inventory), [src/eln](./src/eln),
[src/eln-dmp-integration](./src/eln-dmp-integration), and
[src/eln-inventory-integration](./src/eln-inventory-integration).

Other important directories include:
- [dist](./dist): The output directory for built files.
- [\_\_tests\_\_](./__tests__): Helper and setup functions for Jest.
- [src/assets](./src/assets): Static assets such as images and branding.
- [src/components](./src/components): Reusable React components used across the
  application.
- [src/hooks](./src/hooks): Custom React hooks for shared logic, in particular
  wrappers for calling our API.
- [src/stores](./src/stores): State management code, including type definitions,
  model classes, React Contexts, and global stores. For more information, see
  the `src/stores/*/README.md` files.
- [src/util](./src/util): Utility functions used across the application.

Some of the older React code still uses legacy patterns such as class components
and MobX stores, while newer code uses functional components with hooks and React
Context for state management. New code should avoid using MobX stores, and
instead use React Context and custom hooks for state management.

## Building the code

To build the codebase you will need to have standalone pnpm installed; pnpm
downloads the Node.js version pinned in the root `package.json`. Maven
builds the production frontend bundle by default. This can be quite slow and is
not necessary for frontend development, instead run the maven command with
`-DreactDevMode=true` but in a separate terminal at the repo root run
`pnpm install --frozen-lockfile` and then `pnpm run serve` to start a process that watches
for changes to the React code and recompiles it as necessary. This is much
faster and provides a better development experience, with shorter feedback loops
and source maps for easier debugging.

The frontend build now uses Vite by default. `pnpm run build` and
`pnpm run serve` both target the Vite configuration in `vite.config.ts`,
emitting the main browser bundles into `dist`. Production builds use hashed
filenames, while the development watch build keeps stable filenames to reduce
stale-asset issues during JSP-driven development.

Server-rendered pages use the server-side `rst:bundle` tag, which caches and
reads `dist/.vite/manifest.json` to render the required
`modulepreload`, stylesheet, and module script tags for each bundle. Legacy
TinyMCE 5 pages also use `scripts/viteBundleLoader.mjs` plus bundle-name globals
defined in the JSP headers to preload the Vite-built TinyMCE helper and plugin
entrypoints before TinyMCE initialises.

In production, `StaticAssetCacheControlFilter` serves everything under
`/ui/dist/chunks/` and `/ui/dist/assets/` and the manifest's `isEntry` files
with `Cache-Control: public, max-age=31536000, immutable`, and
`.vite/manifest.json` and all `.map` files with `no-cache` (a map keeps its
asset's hashed name even when only its line mappings change). The header goes only on 2xx and 304
responses, never on errors for those paths. Keep `[hash]` in the `entryFileNames`,
`chunkFileNames` and `assetFileNames` patterns in `vite.config.ts`, and only emit
unhashed files (such as `legacyMessages.*.js` or `tinymce/`) outside `chunks/`
and `assets/`.

When `-DreactDevMode=true`, JSP-emitted asset URLs stay root-relative
(`/ui/dist/...`). `ViteDevServerProxyServlet` reverse-proxies those requests
from Jetty to the Vite dev server, so the browser never sees the dev server's
origin for HTTP module fetches. The dev server's port can be overridden via
the optional Maven/system flag
`-DviteDevServerOrigin=http://127.0.0.1:5174` (or
`VITE_DEV_SERVER_PORT` env var for the Vite side). The HMR WebSocket is **not**
proxied — the `@vite/client` script connects directly to the dev server using
`hmr.clientPort` from `vite.config.ts`.

### Storybook

Run `pnpm storybook` from the repository root to browse the component catalog,
or `pnpm storybook:build` to produce a static build. The attributed MUI v9
stories live in `src/modules/common/ui/material-ui`; see its `UPSTREAM.md` for
provenance. `pnpm storybook:test` runs the stories in Chromium; set
`VITEST_BROWSERS` (for example `chromium,firefox,webkit`) to choose engines, as
for `pnpm test-browser`.

To review the built catalog inside a local RSpace development server, run
`pnpm run storybook:build`, set `dev.storybook.preview.enabled=true` in
`deployment.properties`, and open `/public/storybook` on that instance.
The route serves the WAR's `WEB-INF/storybook` bundle first, falling back to the
gitignored `storybook-static` directory for local development. It is not
registered when the property is false. When enabled, `/public/storybook` is
unauthenticated and must only be exposed on local/dev instances.

Check **STORYBOOK** in Jenkins to build and bundle the catalog in the WAR.
For a local WAR build, run
`mvn clean package -DgenerateReactDist -DgenerateStorybook=true -DskipTests=true`.
The checkbox defaults off. Omitting `generateStorybook`, or setting it to
`false`, excludes Storybook even if a local static build exists. Use a clean
build when changing the option. Bundling does not enable the public route:
set `dev.storybook.preview.enabled=true` in the local/dev instance's
`deployment.properties` to expose it on a local/dev instance. Leave it disabled
on deployed production instances because the route is unauthenticated.

## Testing Strategy

### Testing Frameworks

#### Component Tests (Playwright)
Most new React tests (since mid-2025) have been written using Playwright's
component testing capabilities. This allows for more realistic testing of React
components than jest as the tests are run in an actual browser. Whilst slower to
run than Jest unit tests, they provide better confidence that components work as
expected, in particular when it comes to accessibility. The config for Playwright
can be found in the [playwright-ct.config.ts](./playwright-ct.config.ts) file.

Many of the tests have been written using a BDD-style approach, allowing for
the test code to closely align with the feature specification and user stories.
The test code can be found alongside the component code in files with a
`.spec.tsx` suffix. Many of the tests also use a `.story.tsx` file to define
different setups for the componenent as Playwright has restrictions on what
can be done in the test file itself. These story files can also act as a form of
documentation for the component, showing different ways it can be used.

#### Unit Tests (Vitest)
Much of the rest of the React codebase is tested using Vitest unit tests. These
tests are generally faster to run than Playwright component tests, but can be
less realistic as they often require more mocking and stubbing of dependencies.
The most compelling reason to avoid relying only on unit tests, however, is simply how
frustrating it is to assert properties about a UI that you cannot see. The
config for Vitest can be found in the [Vite config](./vite.config.ts).

The test files can be found in `__tests__` directories alongside the code under test.
This directory usually contains either a file for each file under test in the
parent directory, or else a directory for each file inside of which there will
be a file for each class, module, function, or other construct that can be
tested in isolation.

#### End-to-End Tests (Cypress)
End-to-end tests for the entire RSpace application, including both frontend and
backend, are written using a mixture of Cypress, Selenium, and Playwright and
live in separate repositories.

### Testing Libraries

There are also a few testing libraries that we use.

#### Testing Library
Testing library provides a uniform API for querying the DOM in both Jest and
Playwright tests. It encourages testing the application in a way that is closer
to how a user would interact with it, rather than testing implementation details.

#### Axios Mock Adapter
This library is used to mock Axios requests in Jest tests. It allows us to
define expected requests and responses, making it easier to test components that
make HTTP requests. In playwright, this is handled by the built-in
`router.route` API.

#### Fast Check
Fast Check is a property-based testing library that allows us to define
properties that should hold true for our code, and then generates test cases to
verify those properties. This can help to catch edge cases that may not be
covered by traditional unit tests. It is very handy when testing business logic
in utility functions and model classes, where there are lots of edge cases to
consider. It can be made to work with React components in both Jest and
Playwright, but this is quite difficult to set up and due to performance
constraints usually means that only a few generated values can be asserted for
each property, limiting the usefulness of the approach. It is definitely worth
considering when a component is particularly complex, but if the logic can be
extracted out and tested separately then that is probably wiser than spending
the time to set it up for components.

#### jest-axe
Unlike Playwright which has AxeBuilder built-in for asserting accessiblity, Jest
requires that we import jest-axe separately. They both perform much the same
job, but Playwright is a slightly better tool as it can catch more issues given
that it actually runs in the browser.

### Jenkins
We have four steps in the Jenkins pipeline for running frontend tests:
- Jest Tests (feature branch)
- Jest Tests (main branch)
- Playwright Component Tests (feature branch)
- Playwright Component Tests (main branch)

The main branch steps run all the tests when the build is running against the
`main` branch. The feature branch steps run only the tests that have been
changed since `main`, substantially speeding up the development feedback loop.

## Further Documentation

For detailed information about specific areas

### Directories
- Type definitions: See [src/stores/definitions/README.md](src/stores/definitions/README.md)
- Model classes: See [src/stores/models/README.md](src/stores/models/README.md)
- React Contexts: See [src/stores/contexts/README.md](src/stores/contexts/README.md)
- Global state management: See [src/stores/stores/README.md](src/stores/stores/README.md)
- Custom Hooks: See [src/hooks/README.md](src/hooks/README.md)
- Gallery: See [src/eln/gallery/README.md](src/eln/gallery/README.md)
- Apps Page: See [src/eln/apps/README.md](src/eln/apps/README.md)
- Public Pages: See [src/components/PublicPages/README.md](src/components/PublicPages/README.md)
- Inventory Context Menu: See [src/Inventory/components/ContextMenu/README.md](src/Inventory/components/ContextMenu/README.md)

### Topics
- Accessibility: See [../../../../DevDocs/DeveloperNotes/GettingStarted/Accessibility.md](../../../../DevDocs/DeveloperNotes/GettingStarted/Accessibility.md)
- Link Navigation in Inventory: See [src/Inventory/NavigationInInventory.md](src/Inventory/NavigationInInventory.md)
- Adding Form Fields in Inventory: See [src/Inventory/AddingNewFormFields.md](src/Inventory/AddingNewFormFields.md)
- Adding new integrations to the Apps page: See [src/eln/apps/AddingANewIntegration.md](src/eln/apps/AddingANewIntegration.md)
- Odd things to watch out for with Material UI: See [./QuirksOfMaterialUi.md](./QuirksOfMaterialUi.md)
