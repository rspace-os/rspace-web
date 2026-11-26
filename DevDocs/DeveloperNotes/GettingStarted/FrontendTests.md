# Frontend unit tests

We use [Vitest](https://vitest.dev/) for frontend unit tests. Before committing
to main, ensure that the relevant tests pass.

## Running

To run the tests, perform the following command from the repo root:
`pnpm run test`. The `cross-env` wrapper means the same command works on
Windows, macOS, and Linux.

A file-name filter can be appended to run only matching tests. For example,
`pnpm run test ContainerModel` runs the ContainerModel tests.

### Test environments

`pnpm run test` runs three Vitest projects, configured in
`src/main/webapp/ui/vite.config.ts`:

- `jsdom` runs every `*.test.*` file in a simulated browser DOM, after
  `src/__tests__/setup.ts`. That setup starts the MSW server (unhandled
  requests fail the test), loads the `common` translation catalogue and
  switches i18n to `cimode`, so components render translation keys.
- `node` runs the pure utility suites in the `src/util/__tests__/` folders
  listed in `nodeTestFiles` (`iterators`, `set`, `optional`, `result`,
  `ArrayUtils`, `Util`, `StringUtils` and `parsers`). These run in plain Node,
  without `setup.ts`, so they have no DOM, MSW or i18n, and start faster. The
  `jsdom` project excludes them.
- `scripts` runs the REST API v2 generator script tests and invalidation checks
  in plain Node, because Orval loads esbuild at import time (see
  `scripts/api-v2-valibot/README.md`).

Add a folder to `nodeTestFiles` only when none of its tests need the DOM,
network mocks or translations; put any test that does in another folder.
`--project node` or `--project jsdom` runs one project, for example
`pnpm run test --project node`.

`vitest doctor` picked each project's pool. `node` runs without per-file
isolation, so its tests must not leave state behind. `jsdom` uses the
`vmForks` pool, which runs each test file inside jsdom's own VM context and
caps each worker at `vmMemoryLimit`. That context brings three rules:

- jsdom's `location` cannot be stubbed. Navigate through
  `modules/common/utils/pageLocation` and spy on it in tests.
- Load legacy page scripts with `runLegacyScript` from
  `src/__tests__/helpers`, not `node:vm`'s `runInThisContext`.
- Errors from `fetch` come from Node's realm, so `instanceof Error` can return
  false. Use `getErrorMessage` from `src/util/error.ts` to read their messages.

### Other useful arguments

Appending `--verbose` outputs a detailed listing of each test. pnpm passes
arguments directly to the script, so do not add a standalone `--`; unlike npm,
pnpm forwards it as a literal argument instead of stripping it, and Vitest
treats it as the end of its options, silently discarding a following test
filter. For example: `pnpm run test --verbose ContainerModel`.

The argument `-o` only runs the tests that Vitest thinks could have been impacted
by the changes that are being tracked by git. This drastically reduces the time
it takes to run the tests before committing.

The argument `--color` will always output with colours, even if the output is
not a tty. For example, when piping into less use `--color` and `-R`
```
pnpm run test --color | less -R
```

## Browser component tests

Run `pnpm test-browser` from the repository root for Chromium, Firefox and
WebKit, or set `VITEST_BROWSERS=firefox` for one engine. CI runs each engine as
a separate job. Every spec file runs in every engine.

Network is mocked with MSW. Add handlers per test with `worker.use(...)`;
`resetHandlers()` restores the app-shell defaults after each test. Components
that fire un-awaited requests can opt in to `suppressFireAndForget404(...)`.
The suite uses its own Vite `cacheDir`, so it can run alongside `pnpm test`.
`retry: 2` absorbs timing misses; a test that fails every attempt is real.

### Service-worker lifecycle

The `msw/vite` plugin runs in `worker-only` mode and serves
`/mockServiceWorker.js` from the installed `msw` package. The worker script
always matches the library version, and there is no committed copy to
regenerate.

Each spec file gets a new iframe and its own handlers, but one service-worker
registration serves the whole origin. Two rules follow:

- Don't call `worker.stop()` in teardown. It only closes the current iframe's
  client, and closing the browser context already cleans up.
- Keep `fileParallelism: false`, so only one file uses the shared registration
  at a time. The CI matrix provides engine parallelism instead.

A resolved `start()` or a set `navigator.serviceWorker.controller` does not
prove that MSW intercepts requests. When you debug a leaked request, assert on
response bodies.

Vite optimizer reloads are a separate cause of flakiness. A reload during a run
leaves duplicate React instances, and MSW changes cannot fix that.
`optimizeDeps.entries` scans every spec, even in focused runs, to prevent them.

## Storybook composition examples

For the complete Storybook workflow, including authoring, verification, and
RSpace preview deployment, see [Storybook](../Storybook.md).

Run `pnpm storybook` from the repository root. MUI compound examples are under
each component family's **Composition** entry, with sources in
`src/modules/common/ui/material-ui/components/*/*.compound.stories.tsx`
relative to the frontend directory. Controls change the demonstrated props;
the examples keep interactive state locally.

Run `pnpm storybook:test .compound.stories.tsx` to check these examples in
Chromium. Their `play` functions exercise interactions, and their
`a11y.test: "error"` setting makes accessibility violations fail the tests.
The separate open-dialog story checks portal content while it is visible.
Keep compound components inside their MUI parent and supply accessible names
and relationships when adding examples.

## Writing

New tests should be written to a `__tests__` directory adjacent to the source
code file in a script with extension ".test.js". Included below is a template
to start off writing new react tests.

```ts
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import { cleanup, render } from "@testing-library/react";

beforeEach(() => {
  vi.clearAllMocks();
});

afterEach(cleanup);

describe("<filename>", () => {

  describe("test suite", () => {

    test("individual test", () => {

      expect(true).toBe(true);

    });

  });

});
```

Be sure to also run Biome (`pnpm run lint`) and type checking over any new or modified tests.

### Shared test setup

`src/__tests__/setup.ts`, `src/__tests__/browserSetup.ts` and `.storybook/preview.tsx` run before every jsdom test file, every Browser Mode spec and every story, so anything they import is loaded everywhere. Keep them feature-neutral: they may import the i18n singleton, the REST API v2 token provider and the global styles, but nothing else under `src/modules/`, which includes the `.json` catalogs in `common/i18n/locales/`. A Biome `noRestrictedImports` override in `biome.jsonc` enforces this.

Load a feature's test catalog or fixtures from the spec, story or fixture that renders them, through `registerTestCatalog()` (see [i18n](../i18n.md)). This keeps each test's dependencies visible, so a test cannot pass only because setup happened to load what it needs; it keeps test-only translation keys out of unrelated suites and the Storybook bundle; and a change in one feature cannot break the tests of another.

Biome replaces the global rule options inside an override, so the override repeats the two global import groups (`@fortawesome/free-*` and the `@mui` barrels). Change both places together.

### User interactions

Use `userEvent` for every user interaction so tests exercise the same event
sequence as a browser user. Create one instance per test and await each call.

```ts
import userEvent from "@testing-library/user-event";
import { screen } from "@testing-library/react";

const user = userEvent.setup();
await user.click(screen.getByRole("button"));
```

### Debugging issues with `act`

`act` is used to ensure that react re-renders after some user interaction has
been simulated. `userEvent` calls `act` automatically, so interactions normally
do not need to be wrapped manually.

An `act` warning usually points to asynchronous work that the test has not
awaited. Await the `userEvent` call and then use `findBy*` queries or `waitFor`
to observe the resulting UI state before making assertions.

### Using fast-check

[Fast-check] is a library for doing property and model based testing, where
random values are generated and are used as inputs to the test. This stands
in contrast to regular unit testing that is example-based. Property-based
testing has the advantage that it asserts a stronger guarantee that the code is
correct, but has the disadvantage that the test code can be more complex and
the tests can take longer to run (especially those that render react code).

For examples of such tests, search the code base for `import fc from "fast-check"`

Here are some useful links for working with fast-check tests:
* [Arbitraries]: documentation on all the built-in functions that generate
  random values from a specified set e.g. an arbitrary string, or an arbitrary
  number less than 100.
* [API-reference]: comprehensive documentation of the entire API that the
  library exposes. There are lots of useful arguments to the various functions
  that are documented here.

[Fast-check]: https://fast-check.dev/
[Arbitraries]: https://fast-check.dev/docs/core-blocks/arbitraries/
[API-reference]: https://fast-check.dev/api-reference/index.html

## Debugging with git bisect

When a test is failing it can be useful to identify the commit whose changes
caused the test to begin failing. This can efficiently be done using git
bisect, which performs a binary search over a chain of commits; useful in all
sorts of circumstances -- it is definitely worth taking the time to read the
manual for git bisect (`man git-bisect`). Specifically here, git bisect has the
functionality to have a script tell it which commits come before or after the
bad change based on the exit code of the passed command; see the manual's
section on "Bisect run".

First, identify a regex that covers the failing test(s); best to be specific as
possible to minimise the time spent running the tests. Let's call it
<failing-test>.

Second, identify some commit in the past where the test was known to pass;
doesn't need to be too specific as the each additional commit in the chain only
adds time logarithmically. Let's call that <good-commit>.

Finally, run the following commands from the root of the repo.
```
git bisect start
git bisect bad
git bisect good <good-commit>
git bisect run pnpm run test <failing-test>
```

As an aside, if this process identifies a squashed commit from a PR, GitHub
keeps references to the HEAD of all branches that were used in a PR, which can
be browsed with the command `git ls-remote`. To further identify the commit
within a PR that began to cause the tests to fail (or any git bisect
investigation), run the following command to fetch the HEAD of squashed branch:
```
git fetch origin refs/pull/<PR-number>/head:<local-name>
```
e.g.
```
git fetch origin refs/pull/500/head:origin/refs/pull/500/head
git checkout origin/refs/pull/500/head
```
will leave HEAD pointing to the HEAD of the branch as it was before squashing
and merging. You can now perform the same bisect steps as above, with the known
good commit being the merge base of HEAD and the branch into which the PR was
merged (this can either be found manually or using `git merge-base`).

### New UI font loading

The new UI stylesheet imports local Fontsource variable fonts in
`modules/common/styles/fonts.css`. The browser uses `unicode-range` to request
only slices matching visible text, including text entered into inputs. English
UI pages can therefore render CJK content without downloading every CJK font.
Untagged CJK content defaults to Traditional Chinese; document language rules
choose the regional family for Chinese, Japanese, and Korean locales. Legacy
MUI pages keep their existing typography because they do not import this stylesheet.

Run `pnpm test-browser src/modules/common/ui/fonts.spec.tsx` to check English,
CJK content, and typed input in Chromium, Firefox, and WebKit. Font assets use
hashed, CSS-relative URLs so they resolve beneath a servlet context prefix.
