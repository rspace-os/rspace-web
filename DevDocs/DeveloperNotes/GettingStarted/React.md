# Getting started as a React developer

In general, we use [TypeScript](https://www.typescriptlang.org/) and
[Biome](https://biomejs.dev/) to make development less error prone and more
convenient. Biome is a single fast tool that both formats and lints the frontend,
replacing the previous ESLint + Prettier setup.

## Do
- Type new and modified code with TypeScript. Run `pnpm run tsc` to type-check
  the whole project (`tsc --noEmit`).
- If your editor does not format with Biome on save, run `pnpm run lint:fix` on
  modified files before committing.
- When you add a new npm package that ships its own types, no extra step is
  needed; otherwise install the community types, e.g. `pnpm add -D @types/<package-name>`.

## Notes
- Native `fetch` calls to APIs authenticated with a browser UI token should use
  `fetchWithUiToken` from `modules/common/utils/fetchWithUiToken`. A rejected
  token triggers a session-token refresh and validation. For the same user,
  GET requests retry once and later requests use the stored replacement even
  if their hook or query still holds the expired token. A changed identity
  reloads the tab to discard the previous Operate As user's caches and UI state.
  Axios calls (including `axios.create` instances) imported from `common/axios`
  use the same recovery for same-origin API requests. Pending writes are never
  replayed. An expired browser session navigates to login; public document views
  reload their existing URL to restore the anonymous session. Other refresh or
  validation failures leave the original error with the caller. Concurrent
  failures share recovery only when their tokens match.
- Biome formats and lints JavaScript, TypeScript, JSX/TSX, JSON, and CSS (not Markdown).
- Type-checking is done by `tsc`; Biome handles linting and formatting. Both run
  in CI and in the pre-commit hook, and any Biome info/warning/error fails the
  check (`pnpm run lint:ci`).

## React page fonts

`src/main/webapp/ui/src/fonts.ts` loads the pinned `@fontsource-variable/roboto`
weight axis in normal and italic and exports the shared font family. The shared
MUI theme imports this module, so every theme consumer loads the font, including
standalone pages and the Ketcher dialog. Entrypoints do not need font imports.
The variable package ships only WOFF2 files and names its family `Roboto Variable`,
with legacy `Roboto` and system fonts as fallbacks.

`StyledTinyMceEditor` also injects the processed Fontsource CSS into its iframe
through `content_style`, using the shared font family. Iframes cannot inherit
font-face definitions from the parent document.

## Editor set up

### VSCode
1. Make sure you have the latest version of VS Code.
2. Install the Biome plugin `biomejs.biome`. VSCode will then automatically
   format code on save. You can also trigger formatting manually:
   - Windows `Shift + Alt + F`
   - Mac `Shift + Option + F`
   - Ubuntu `Ctrl + Shift + I`

   The workspace `.vscode/settings.json` already sets Biome as the default
   formatter and enables fix-all / organize-imports on save.

#### VSCode __recommendations__
- Additional plugins:
  1. npm - `eg2.vscode-npm-script`
  1. npm-intellisense - `christian-kohler.npm-intellisense`
- Replace VSCode with VSCodium. VSCodium is a drop-in replacement for VSCode
  without Microsoft telemetry and tracking.

### WebStorm / Intellij
- WebStorm/IntelliJ provide decent TypeScript inspections out of the box.
- Install the Biome plugin from `File > Settings/Preferences > Plugins`, then
  enable "Run Biome on save" (or trigger the "Reformat with Biome" action) so
  formatting and safe lint fixes are applied automatically.

### Other editors
Biome ships a language server. If your editor does not have a dedicated Biome
plugin, point its Language Server Protocol integration at `biome lsp-proxy`, or
run `pnpm run lint` / `pnpm run lint:fix` from the command line.


## General Notes

Some notes on things to watch out for with using React in this codebase.


### Effects, refs and memoization

`useEffect`, `useRef`, `useMemo`, `useCallback` and `memo` are discouraged, not
banned. Most uses have a better home:

- Server state: React Query (queries and mutations), not an effect that
  fetches into `useState`.
- URL and navigation state: router state, search params and loaders, where the
  page uses a router.
- Shared client state: React context or the module's existing store (MobX in
  legacy areas), not an effect that copies state between components.
- Form state and validation: TanStack Form for new forms.
- Reacting to a user action: the event handler, not an effect that watches a
  flag.
- DOM access: a ref (object or callback), only where a DOM node is truly
  needed (focus, measuring, mounting a third-party widget).
- A value that must persist across renders without affecting them, such as a
  timer ID to cancel on unmount: a ref.

In code you add or rewrite, keep a hand-written effect, ref or memoization
only when none of these fits, and justify it in a one-line comment next to it.
Leave untouched legacy uses alone. Memoize only for a measured
cost or a library that needs a stable identity; plain re-renders are usually
fast enough.

### Lazy loading components

React has a mechanism for lazily loading sections of the UI, so that only users
who use a part of the UI incur the costs of downloading the code that makes
that part of the UI work. This is implemented using the `lazy` function and the
`Suspense` component. This technique is used a few times in the codebase,
especially where some feature is implemented using a library such as editing
images or visualising data on a map.

One thing to note about this technique, however, is that if ANY other part of
the codebase imports the lazily loaded code in the usual manner then it causes
the bundler to entirely ignore the lazy loading. This does make some sense as if
the code has already been loaded in the main bundle then there is no need to
dynamically loaded the same code again but it does mean that it is very easy to
inadvertently break some lazy loading through spooky action at a distance.

Let's say we have a component called BigInfrequentlyUsedFeature that is lazy loaded
```
  const LazyBigInfrequentlyUsedFeature = lazy(() => import("./BigInfrequentlyUsedFeature"));
```
This will dynamically create a new JS bundle in ../../../src/main/webapp/ui/dist
that will be fetched only once `LazyBigInfrequentlyUsedFeature` is rendered.
However, if some other code imports BigInfrequentlyUsedFeature in the usual
manner then it will be included in the main bundle and the new bundle will not
be generated. In other words, if a component is EVER imported lazily then it
MUST ALWAYS be imported lazily (either directly or indirectly). This is a
problem as it may not always be immediately obvious if a given component (or any
component that it relies all the way down the component tree) is being lazily
loaded somewhere else in the codebase.

If that wasn't bad enough, the component itself doesn't even have to be
imported; if ANYTHING is imported in the usual manner from the same module as
the lazily loaded component then it will invalidate the lazily loading. Let's
say that the module `BigInfrequentlyUsedFeature`, in addition to the default
export of the `BigInfrequentlyUsedFeature` component itself, also exports as
constant `SOME_CONSTANT`. If `SOME_CONSTANT` is imported ANYWHERE by code in the
main bundle then the lazily loading will not work.

All of this is to say, that whilst lazy loading components is a powerful
feature, and something we ought to use more to keep the bundle sizes small, it
is also a feature that doens't have any guardrails. Which components are lazily
loaded must be carefully evaluated to minimise the risk that the additional
complexity in the code results in no change to page load performance simply
because the lazy loading is just not happening.
