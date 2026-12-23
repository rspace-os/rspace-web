---
name: rspace-pr-standards
description: >-
  Code, test and PR-text standards for RSpace pull requests that reviewers otherwise have to ask for again. Use when writing, reviewing, simplifying or cleaning up React/TypeScript or Java changes, adding or trimming tests, or writing a PR description, including requests like "simplify", "clean up", "check #NNNN for...", or "find other instances". Use it before showing work for review, even when the request does not name these standards.
---

# RSpace PR standards

These rules come from review comments that kept repeating. Apply them while you
write, not after review. AGENTS.md still applies; this skill adds to it. Read
[REFERENCE.md](REFERENCE.md) for examples.

## Before writing code

- **Replace before you write.** Before adding a helper, hook, script or
  validator, look for an existing dependency, a built-in, or a framework
  feature that already does it (es-toolkit, Valibot, TanStack Query and Form,
  axe-core, MSW, Spring, Maven plugins, the JDK, browser APIs). Compare the
  options with a few lines of example code and pick the smallest correct one.
- **Generate from the contract.** If an OpenAPI spec or other generator covers
  the shape, generate the types and clients instead of writing them by hand.
  Regenerate generated files with their tool; never hand-merge them. Name new
  generated files `*.generated.*` where the generator lets you choose, and
  mark them `linguist-generated` in `.gitattributes`.
- **Keep shared code generic.** Shared modules, test setup and API layers must
  not name a feature. If the work is not feature-specific, put it in a separate PR.

## Code rules

- **Delete what is not needed:** re-exports and barrel files, compatibility
  shims for code that never shipped, speculative code for later phases,
  single-use helpers, and lint overrides that no longer suppress anything.
- **React effects, refs and memoization are discouraged, not banned.** Prefer
  React Query for server state; router state and loaders for URL state, where
  the page uses a router; React context or the module's store for shared
  state; TanStack Form for new forms; and event handlers for user actions. Use
  a ref only for a DOM node that is truly needed, or for a value that must
  persist across renders without affecting them, such as a timer ID. In code the PR adds or
  rewrites, justify each remaining `useEffect`, `useRef`, `useMemo`,
  `useCallback` or `memo` in one line; leave untouched legacy uses alone. See
  `DevDocs/DeveloperNotes/GettingStarted/React.md`.
- **One source of truth.** Keep a field's config and behaviour in one place, and
  keep data apart from presentation. Do not assume one instance per page (one
  table, one form). Pass dependencies in (React context, the router's context
  where the page uses one, Spring injection) instead of module-level
  singletons.
- **Simple structure.** No nested ternaries: use a `switch`, a lookup record or
  an early return. Split large files along their units. Remove duplicated
  helpers. Use the design system's props and tokens instead of style overrides
  and hard-coded values.
- **Names.** Use semantic names that follow nearby new code. When renaming,
  rename at every use; do not add `as` aliases. No hashes or opaque ids in
  identifiers. Move files when a new layout makes their meaning clearer.
- **Types and contracts.** Use typed objects over strings. Use generated
  types over hand-written copies. Make guarantees explicit and opt-in (a
  response lists the fields it guarantees instead of implying them), and
  respect semver for anything external developers call. Use standard formats:
  RFC 3339 timestamps and ISO 8601 durations.
- **Java.** No fully qualified names in code, except where two types share a
  simple name. Do not use experimental Lombok features (such as `onMethod_`
  and `onParam_`). Do not add Scala dependencies; port a small library to Java
  instead, if its licence allows, keeping its attribution.
- **i18n from the first line.** New code has no bare English in user-visible
  text, including adapters, config and error messages. Resolve messages at
  display time. After fixing one miss, search the whole PR for others.
- **Dependencies.** When adding or bumping a dependency, use the latest
  version the repository's minimum release age allows. Never downgrade through
  an override; remove overrides that no longer apply. Run
  `pnpm dedupe --check` when the lockfile changes; if it fails, dedupe and say
  so in the PR. Link each kept workaround to its upstream issue.

## Tests

- Follow `react-testing-library` for `*.test.tsx` and `rspace-browser-tests`
  for `*.spec.tsx`.
- Add the fewest tests that cover the change's behaviour, and no tests that
  restate the code. Do not add regression tests for unreleased code that
  nothing calls yet; keep the checks AGENTS.md requires.
- In tests you add or rewrite, mock HTTP with MSW handlers, not `fetch` or
  Axios mocks; leave untouched tests alone.
- Split test files that cover several units. Around 200 lines is a signal to
  split, not a limit.
- Keep shared setup (`setup.ts`, browser setup, MSW defaults) feature-neutral.
- Do not change what an existing test exercises without saying why.
- Match names and text with exact strings, such as
  `{ name: "common:actions.save" }`, not a RegExp like `/save/i`. Use a RegExp
  only when the string would be less readable, such as part of a long message
  or text with a changing value.

## PR text

- Write a short, plain description: what changed, why each change was made, and
  a brief review guide with links to the key files. In a stack, keep the
  descriptions consistent with each other.
- Leave out incidental AI and tooling references: model names, `.claude`
  paths, sandbox details and review-bot workflows. Keep any attribution
  AGENTS.md or the team requires.

## Before you report

- Apply every finding to the whole PR, not only the line that was pointed at.
