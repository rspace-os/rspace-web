# RSpace PR standards: reference

Examples for the rules in [SKILL.md](SKILL.md).

## Replace before you write

Write the comparison down before adding code. Keep it short.

```ts
// Hand-written
function groupBy<T>(items: T[], key: (t: T) => string) {
  const out: Record<string, T[]> = {};
  for (const item of items) (out[key(item)] ??= []).push(item);
  return out;
}

// es-toolkit (already a dependency)
import { groupBy } from "es-toolkit";
```

Places to look, in order:

1. Dependencies already in `package.json` or `pom.xml`.
2. Built-ins: `Intl`, `structuredClone`, `URL`, `AbortSignal.timeout`,
   `java.time`, `java.util.stream`.
3. Framework features: React Query, router loaders and search params, Spring
   validation and conversion, Liquibase preconditions.
4. A well-maintained new library. Adding one is fine when it replaces code we
   would otherwise maintain; say why in the PR.

The same applies to tests and tooling: for example, use the shared
`expectAccessible` helper (axe-core through `@sa11y/vitest`) instead of a
home-made accessibility checker.

## Effects, refs and memoization

```tsx
// Avoid: copies server data into local state with an effect
const [items, setItems] = useState<Item[]>([]);
useEffect(() => {
  void fetchItems().then(setItems);
}, []);

// Prefer: React Query owns the server state
const { data: items } = useQuery(itemsQuery());
```

```tsx
// Avoid: an effect that reacts to a user action
useEffect(() => {
  if (saved) showToast();
}, [saved]);

// Prefer: do it in the handler
const onSave = async () => {
  await save();
  showToast();
};
```

When an effect, ref or memo stays, add a one-line reason next to it:

```tsx
// Stable ref callback: the chart library mounts into this node and must be destroyed with it.
const mountChart = useCallback((node: HTMLDivElement) => {
  const chart = createChart(node);
  return () => chart.destroy();
}, []);
// ...
<div ref={mountChart} />
```

## No nested ternaries

```ts
// Avoid
const label = status === "ok" ? t("status.ok") : status === "late" ? t("status.late") : t("status.none");

// Prefer a switch (or an early return); literal t() calls keep the keys extractable
function statusLabel(status: Status): string {
  switch (status) {
    case "ok":
      return t("status.ok");
    case "late":
      return t("status.late");
    case "none":
      return t("status.none");
  }
}
```

## Typed objects over strings

```ts
// Avoid
search({ where: "owner = 'me' AND type = 'SAMPLE'" });

// Prefer
search({ where: { owner: "me", type: "SAMPLE" } });
```

## i18n

```ts
// Avoid: English fixed in an adapter, far from where it is shown
throw new Error("The record was changed by someone else");

// Prefer: carry a typed code and translate it where it is shown, with literal t() calls
type SaveErrorCode = "conflict" | "forbidden";
throw new SaveError("conflict");
// ...
function saveErrorMessage(code: SaveErrorCode): string {
  switch (code) {
    case "conflict":
      return t("save.errors.conflict");
    case "forbidden":
      return t("save.errors.forbidden");
  }
}
```

## Tests

- A test earns its place when it would fail for a real defect a user or caller
  could see. Tests of private helpers, of types, or that copy the code's own
  branches rarely do.
- When a file mixes several components or modules, split it along those units.
  Length near 200 lines is the hint to check.
- Register request handlers per test: `server.use(...)` in jsdom tests,
  `worker.use(...)` in Browser Mode specs.
- A string in an accessible-name query or in `toHaveTextContent` matches the
  whole text, case-sensitively, after trimming and collapsing whitespace, so it
  fails when the copy changes. A loose RegExp hides that, and can match a
  second element that contains the same word. `toMatchTextContent` checks a
  substring even when given a string, so use `toHaveTextContent` for whole text.

```tsx
// Prefer
screen.getByRole("button", { name: "common:actions.save" });
expect(alert).toHaveTextContent("common:booking.overlap");
// A RegExp reads better for part of a long server message
expect(alert).toMatchTextContent(/overlaps an existing booking/);
```

## PR description outline

```markdown
## What and why
Two or three sentences.

## Changes
- One line per change, with the reason.

## Review guide
Start with [Main.tsx](https://github.com/rspace-os/rspace-web/blob/<branch>/path/to/Main.tsx),
then [api.ts](https://github.com/rspace-os/rspace-web/blob/<branch>/path/to/api.ts).

## Checks
What ran, results, and anything not verified.
```
