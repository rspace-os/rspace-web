<!-- intent-skills:start -->
# TanStack Intent - before editing files, run the matching guidance command.
tanstackIntent:
  - id: "@tanstack/router-core#router-core"
    run: "pnpm dlx @tanstack/intent@latest load @tanstack/router-core#router-core"
    for: "Framework-agnostic core concepts for TanStack Router: route trees, createRouter, createRoute, createRootRoute, createRootRouteWithContext, addChildren, Register type declaration, route matching, route sorting, file naming conventions. Entry point for all router skills."
  - id: "@tanstack/router-core#router-core/auth-and-guards"
    run: "pnpm dlx @tanstack/intent@latest load @tanstack/router-core#router-core/auth-and-guards"
    for: "Route protection with beforeLoad, redirect()/throw redirect(), isRedirect helper, authenticated layout routes (_authenticated), non-redirect auth (inline login), RBAC with roles and permissions, auth provider integration (Auth0, Clerk, Supabase), router context for auth state."
  - id: "@tanstack/router-core#router-core/code-splitting"
    run: "pnpm dlx @tanstack/intent@latest load @tanstack/router-core#router-core/code-splitting"
    for: "Automatic code splitting (autoCodeSplitting), .lazy.tsx convention, createLazyFileRoute, createLazyRoute, lazyRouteComponent, getRouteApi for typed hooks in split files, codeSplitGroupings per-route override, splitBehavior programmatic config, critical vs non-critical properties."
  - id: "@tanstack/router-core#router-core/data-loading"
    run: "pnpm dlx @tanstack/intent@latest load @tanstack/router-core#router-core/data-loading"
    for: "Route loader option, loaderDeps for cache keys, staleTime/gcTime/ defaultPreloadStaleTime SWR caching, pendingComponent/pendingMs/ pendingMinMs, errorComponent/onError/onCatch, beforeLoad, router context and createRootRouteWithContext DI pattern, router.invalidate, Await component, deferred data loading with unawaited promises."
  - id: "@tanstack/router-core#router-core/navigation"
    run: "pnpm dlx @tanstack/intent@latest load @tanstack/router-core#router-core/navigation"
    for: "Link component, useNavigate, Navigate component, router.navigate, ToOptions/NavigateOptions/LinkOptions, from/to relative navigation, activeOptions/activeProps, preloading (intent/viewport/render), preloadDelay, navigation blocking (useBlocker, Block), createLink, linkOptions helper, scroll restoration, MatchRoute."
  - id: "@tanstack/router-core#router-core/not-found-and-errors"
    run: "pnpm dlx @tanstack/intent@latest load @tanstack/router-core#router-core/not-found-and-errors"
    for: "notFound() function, notFoundComponent, defaultNotFoundComponent, notFoundMode (fuzzy/root), errorComponent, CatchBoundary, CatchNotFound, isNotFound, NotFoundRoute (deprecated), route masking (mask option, createRouteMask, unmaskOnReload)."
  - id: "@tanstack/router-core#router-core/path-params"
    run: "pnpm dlx @tanstack/intent@latest load @tanstack/router-core#router-core/path-params"
    for: "Dynamic path segments ($paramName), splat routes ($ / _splat), optional params ({-$paramName}), prefix/suffix patterns ({$param}.ext), useParams, params.parse/stringify, pathParamsAllowedCharacters, i18n locale patterns."
  - id: "@tanstack/router-core#router-core/search-params"
    run: "pnpm dlx @tanstack/intent@latest load @tanstack/router-core#router-core/search-params"
    for: "validateSearch, search param validation with Zod/Valibot/ArkType adapters, fallback(), search middlewares (retainSearchParams, stripSearchParams), custom serialization (parseSearch, stringifySearch), search param inheritance, loaderDeps for cache keys, reading and writing search params."
  - id: "@tanstack/router-core#router-core/ssr"
    run: "pnpm dlx @tanstack/intent@latest load @tanstack/router-core#router-core/ssr"
    for: "Non-streaming and streaming SSR, RouterClient/RouterServer, renderRouterToString/renderRouterToStream, createRequestHandler, defaultRenderHandler/defaultStreamHandler, HeadContent/Scripts components, head route option (meta/links/styles/scripts), ScriptOnce, automatic loader dehydration/hydration, memory history on server, data serialization, document head management."
  - id: "@tanstack/router-core#router-core/type-safety"
    run: "pnpm dlx @tanstack/intent@latest load @tanstack/router-core#router-core/type-safety"
    for: "Full type inference philosophy (never cast, never annotate inferred values), Register module declaration, from narrowing on hooks and Link, strict:false for shared components, getRouteApi for code-split typed access, addChildren with object syntax for TS perf, LinkProps and ValidateLinkOptions type utilities, as const satisfies pattern."
<!-- intent-skills:end -->

# AGENTS.md

RSpace is a Java/Spring application (built for Java 17, runs on 17 or 21) with a React/TypeScript frontend, MUI, Axios, pnpm, Liquibase, Hibernate, and MariaDB.

RSpace runs as a single application server against one database. Don't add handling, tests, or deployment steps for multiple application nodes. Concurrency within one server (several tabs, users, or transactions) still applies.

Applies repository-wide; nested `AGENTS.md` files take precedence.

## Project map

- `src/main/java/` - backend Java code
- `src/test/java/` - backend tests
- `src/main/webapp/ui/src/` - React/TypeScript frontend
- `src/main/resources/` - configuration, message bundles, and Liquibase resources
- `src/main/resources/sqlUpdates/` - database changesets
- `DevDocs/DeveloperNotes/` - developer documentation
- `.agents/skills/` - repository-local playbooks

Core models, utilities, audit-trail code, and test utilities live here. Keep `JacksonUtil` binary compatible: `snapgene-java-client` is compiled against the copy in `rspace-core-util` 2.0.0 and calls this repo's copy at runtime.

<important if="building, testing, linting, generating code, or running the app">

Run frontend commands from the repository root. Scripts enter `src/main/webapp/ui`, where Vite owns module aliases. Pass pnpm script options directly, without a standalone `--`.

| Command | Purpose |
|---|---|
| `pnpm install --frozen-lockfile` | Install frontend dependencies |
| `pnpm test` | Run Vitest unit tests (jsdom, plus a Node project for pure utilities) |
| `pnpm test src/components/MyComponent/__tests__/MyComponent.test.tsx` | Run one unit-test file |
| `pnpm test --verbose <filter>` | Run tests with an option and filter |
| `pnpm test-browser` | Run Browser Mode tests in Chromium, Firefox, and WebKit |
| `pnpm test-browser src/components/MyComponent.spec.tsx` | Run one Browser Mode test file |
| `VITEST_BROWSERS=chromium pnpm test-browser <file>` | Run a Browser Mode file in Chromium |
| `pnpm tsc` | Type-check the frontend |
| `pnpm lint` | Run the read-only Biome check |
| `pnpm lint:fix` | Apply Biome fixes |
| `pnpm serve` | Serve the frontend |
| `pnpm run i18n:extract --sync-primary` | Extract and sync primary English translations |
| `pnpm run i18n:types` | Generate i18n types |
| `pnpm run i18n:lint` | Lint translation catalogs |
| `mvn test -Dtest=MyClassName -Dfast=true` | Run one pure backend unit-test class |
| `mvn clean test -Dfast=true` | Run all pure backend unit tests |
| `mvn test -Dtest=MyClassName` | Run one Spring transactional test class |
| `mvn clean test` | Run unit and Spring tests; DB-backed tests use a throwaway MariaDB in Docker |
| `mvn clean verify` | Run verification including `*IT`; DB-backed tests use a throwaway MariaDB in Docker |
| `mvn clean package -DgenerateReactDist -DskipTests=true` | Build a WAR with the frontend |

Never run `mvn install`, `./mvnw install`, `install:install-file`, or deploy goals; local artifacts can shadow JitPack. Use `compile`, `package`, `test`, or `verify`. For sibling-project changes, push, wait for the remote build, then update the pinned commit hash.
</important>

<important if="editing repository files">

- Keep changes scoped; preserve unrelated work.
- Read nested `AGENTS.md` files before editing.
- Use `rg` and `rg --files` for searches.
- Use explicit Java imports, including static imports. Avoid wildcard imports.
- Only edit vendored code, minified files, build output, `target/`, `dist/`, or `node_modules/` when explicitly targeted.
- Put plans and scratch notes in gitignored `.claude/`.
- Add dependencies only when necessary.
- Update nearby developer documentation when behavior or workflows change.
</important>

<important if="working on a security issue or handling customer or user data">

`rspace-os/rspace-web` is public: every commit pushed there is disclosed.

- Put all work on an undisclosed vulnerability, local commits included, in the private `ResearchSpace-ELN/rspace-web-closed-source` repository, branched from `develop`. Contributors without access to it should contact the `rspace-os/rspace-web` maintainers privately before sharing any details.
- Describe security changes by the behavior they change. Keep exploit steps, payloads, and attack timing figures for private channels.
- Use made-up data in code, tests, and fixtures. Call a customer "a customer"; keep real user data and production hostnames out.
</important>

<important if="asked to post or edit a GitHub comment">

Every GitHub comment posted or edited by a coding agent must begin with this attribution preamble: `> Written by [coding agent name], an AI coding agent.` Replace the placeholder with the agent's name.
</important>

<important if="changing backend layers or transactions">

Backend dependencies flow downward: `Controller -> Service (*Manager) -> DAO -> Hibernate/MariaDB`.

Shared `api/v2` code never names a feature; features register errors, endpoint specs, JSON body types and docs through the v2 hooks.

- Controllers validate input and call services, never DAOs.
- Name transactional Spring services `*Manager` for AOP in `applicationContext-service.xml`.
- Other services may use `@Transactional`; `TransactionAdviceStartupCheck` verifies advice at startup.
- DAOs require an active transaction.
- Keep imports consistent with this downward dependency flow.
- Add, remove or move folders and notebooks that have content through `FolderManager`; `Folder.addChild`/`removeChild` update only the child's own ACL.
- Load and change each record in one pass: queries flush the session and a loaded document usually counts as changed, so a document loaded before a query and changed after it is written twice (see `DevDocs/DeveloperNotes/Transactions.md`).
</important>

<important if="changing frontend code">

Use React functional components with TypeScript. Prefer React Query for new server state; MobX remains in legacy areas. Sanitize user-generated HTML with DOMPurify.
</important>

<important if="writing frontend tests">

- Use Vitest and Testing Library. Follow `react-testing-library` for `*.test.tsx` and `rspace-browser-tests` for `*.spec.tsx`.
- Import `render` and `within` from `@testing-library/react`. Reuse `findTableCell` / `getIndexOfTableCell` from `@/__tests__/tableQueries` and `expectAccessible` from `@/__tests__/accessibility`.
- For jsdom, register MSW handlers with `server` from `src/__tests__/mswServer.ts`. `src/__tests__/setup.ts` enables it; unhandled requests fail tests.
- Use `toBeAccessible` for accessibility checks and `silenceConsole()` for expected console errors.
- Prefer semantic jest-dom assertions such as `toBeInTheDocument`, `toHaveAttribute`, and `toBeDisabled`.
- Assign mocked methods to a local before `vi.mocked` to avoid unbound-method lint errors.
- Name MUI `Select` controls inside `FormField` through `SelectDisplayProps`; query by role and name.
</important>

<important if="writing backend tests">

- Use JUnit 6 Jupiter imports from `org.junit.jupiter`.
- Surefire discovers `Test*`, `*Test`, `*Tests`, and `*TestCase`. `*IT` requires the `integration-tests` execution in `pom.xml` or explicit `-Dtest=`. Other names are not discovered.
- DAO tests extend `SpringTransactionalTest`.
- Commit-dependent service tests extend `RealTransactionSpringTestBase`; name them `*IT.java`.
- Controller tests extend `MVCTestBase`; name them `*IT.java`.
- Context-only tests need `@WithSpringContext` plus `@DefaultTestContext` or `@ContextConfiguration`. Keep Spring's default test execution listeners.
- For multiple configurations, use one outer class and a `@Nested` class per configuration. Put `@TestPropertySource` and `@ContextConfiguration` on nested classes.
- Gate whole classes unavailable in CI with `@EnabledIfSystemProperty`; method-level gates still load Spring.
- Use JUnit's `assertThrows` directly, keeping setup outside its executable. For exceptions already captured by MockMvc, use `assertInstanceOf` on `getResolvedException()`.
- Use JUnit assertions for equality, booleans, nullness, identity, type, and exceptions. AssertJ is appropriate for collection, map, string-content, `Optional`, numeric-comparison, and file assertions. Do not replace named JUnit assertions with AssertJ equivalents or replace `assertThrows` with `assertThatThrownBy`.
- Do not add direct Hamcrest assertions. Hamcrest remains as compile support for Spring's matcher-typed MockMvc signatures. Use `MVCTestBase` helpers such as `viewNameContains`, `modelAttributeContains`, `modelAttributeDoesNotContain`, and `headerContains`.
- Keep `MockitoExtension`'s strict stubs. An unused stub means the setup is wrong; delete it or move it into the test that uses it. Do not use Mockito `lenient()`, `@MockitoSettings(strictness = LENIENT)`, or `@Mock(strictness = LENIENT)`. When you remove a stub that let a path through, prove the short-circuit with `verifyNoInteractions` or `never()`; an unstubbed mock returns `false` and can hide a deleted guard.
</important>

<important if="changing user-visible behavior">

- Put backend user-facing text in the `server.*.json` catalogs under `src/main/webapp/ui/src/modules/common/i18n/locales/en-US/`; resolve through the injected message source. Do not add properties bundles. Exempt logs and internal messages.
- Frontend English catalogs live in `src/main/webapp/ui/src/modules/common/i18n/locales/en-US/`; use semantic keys. Follow `DevDocs/DeveloperNotes/i18n.md`.
- New frontend text: use `t()` with literal `defaultValue`, run `pnpm run i18n:extract --sync-primary`, review catalogs, remove `defaultValue`, then run `pnpm run i18n:types`, `pnpm run i18n:lint`, and `pnpm run tsc`. Never use `--sync-all`.
- Wrap raw JSX text in `t()` before extraction. Use ICU syntax for interpolation and plurals.
</important>

<important if="changing schema or persistence">

Add Liquibase changesets under `src/main/resources/sqlUpdates/`; never change an existing schema through baseline edits. Follow `DatabaseChangeGuidelines.md`. Default to `context="run"`; use `dev-test` and `cloud` only for environment-specific data. Prefer supported soft deletion.
</important>

<important if="adding Java or changing its errors, resources, or entities">

- Use try-with-resources for streams and files.
- Log caught exceptions at WARN or ERROR. Never log sensitive data or leave empty catch blocks.
- Add Javadoc to service interface methods and non-trivial entity methods.
</important>

<important if="finishing code or configuration changes">

Run focused tests. Frontend changes require `pnpm tsc`, focused tests for behavior changes, and `pnpm lint` for linted or formatted code. Run the full suite only when broader verification is warranted.
</important>

<important if="finishing a coding round">

Remove duplicate tests and comments that restate code. Keep a minimal check for non-trivial logic and coverage or comments required for security, accessibility, data safety, constraints, or explicit requirements.
</important>

<important if="verifying runtime behavior">

Use both MCP servers against this worktree's Docker Dev Stack. Tool-name prefixes come from each user's MCP config, so find the tools by server:

- Playwright MCP (`@playwright/mcp`) for repeatable flows and accessibility snapshots.
- Chrome DevTools MCP (`chrome-devtools-mcp`) for console/network errors, layout/reflow, performance traces, and Lighthouse.

Cover happy paths and likely regressions, including accessibility, failed requests, layout shifts, responsiveness, and performance. Report unavailable tools; do not claim full browser verification without both. Fixture and settings changes are allowed in this throwaway stack.
</important>

<important if="running RSpace locally">

For Jetty setup, see `DevDocs/DeveloperNotes/GettingStarted/GettingStarted.md`. For Docker, read `docker/dev/README.md` and `rspace-dev-stack` before using `docker/dev/rspace-dev`. It runs MariaDB, JVM, and Node per worktree. `down` is reversible; confirm before `nuke` deletes local data.
</important>

<important if="using or creating skills, or consulting workflows">

Read matching `.agents/skills/` playbooks. Keep skills concise; put details in sibling `REFERENCE.md` files.

Useful references:

- Setup and workflows: `DevDocs/DeveloperNotes/GettingStarted`
- Transactions: `DevDocs/DeveloperNotes/Transactions.md`
- Security: `DevDocs/DeveloperNotes/SecurityAndPermissions.md`
- Logging: `DevDocs/DeveloperNotes/Logging.md`
- CI: `.github/workflows/lint-and-test.yml` and `Jenkinsfile`
</important>

<important if="adding Zustand stores to the modules frontend">

- One small store per domain in `src/modules/common/stores/`, created by an
  exported `create<Name>Store()` factory (`createStore` from `zustand/vanilla`)
  wrapped in `devtools` with a stable name, and delivered through React context
  (`<NameStoreProvider>` plus a `use<Name>Store(selector)` hook that throws
  outside the provider). No module-level global stores.
- Subscribe with single-value selectors; use `useShallow` when a component
  needs several fields. Never subscribe to the whole store.
- Server state belongs in React Query, not in a store. Do not mirror query
  results into zustand; derive router state from router hooks, not a store.
- Persist user preferences inside the store's actions (or `persist`
  middleware), not in ad-hoc per-hook localStorage code.

</important>
