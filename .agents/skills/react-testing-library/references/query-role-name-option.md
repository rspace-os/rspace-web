---
title: Use name Option with getByRole
impact: CRITICAL
impactDescription: prevents test failures when element order changes
tags: query, getByRole, name, accessible-name
---

## Use name Option with getByRole

When multiple elements share the same role, use the `name` option to filter by accessible name. This prevents brittle tests that break when element order changes.

> **In RSpace the name is an i18n key**, for example
> `{ name: "common:actions.import" }`. The tests start i18next in `cimode` mode.
> An English name such as `/submit/i` matches no element. Refer to
> [`rspace-overrides`](rspace-overrides.md).

**Incorrect (relies on element order):**

```tsx
render(
  <nav>
    <button>Cancel</button>
    <button>Submit</button>
  </nav>
)

const buttons = screen.getAllByRole('button')
const submitButton = buttons[1]
// Breaks if button order changes
```

**Correct (targets by accessible name):**

```tsx
render(
  <nav>
    <button>Cancel</button>
    <button>Submit</button>
  </nav>
)

const submitButton = screen.getByRole('button', { name: 'Submit' })
// Always finds the right button regardless of order
```

**Tip:** Prefer an exact string. It matches the whole accessible name,
case-sensitively. Use a RegExp only when the string would be less readable,
such as part of a long name (see `rspace-pr-standards`):

```tsx
screen.getByRole('button', { name: 'common:actions.import' })
```

Reference: [Testing Library - getByRole name option](https://testing-library.com/docs/queries/byrole#name)
