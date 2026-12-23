---
title: Use within() to Scope Queries
impact: HIGH
impactDescription: isolates queries to specific containers, prevents false matches
tags: query, within, scope, container
---

## Use within() to Scope Queries

When testing components with repeated structures, use `within()` to scope queries to a specific container. This prevents matching elements from other parts of the DOM.

**Incorrect (queries entire document):**

```tsx
render(
  <div>
    <article aria-labelledby="post-1-title">
      <h2 id="post-1-title">First Post</h2>
      <button>Delete</button>
    </article>
    <article aria-labelledby="post-2-title">
      <h2 id="post-2-title">Second Post</h2>
      <button>Delete</button>
    </article>
  </div>
)

const deleteButton = screen.getByRole('button', { name: 'Delete' })
// Error: Found multiple elements with role "button"
```

**Correct (scoped to specific container):**

```tsx
render(
  <div>
    <article aria-labelledby="post-1-title">
      <h2 id="post-1-title">First Post</h2>
      <button>Delete</button>
    </article>
    <article aria-labelledby="post-2-title">
      <h2 id="post-2-title">Second Post</h2>
      <button>Delete</button>
    </article>
  </div>
)

const firstPost = screen.getByRole('article', { name: 'First Post' })
const deleteButton = within(firstPost).getByRole('button', { name: 'Delete' })
// Finds only the delete button within first post
```

Reference: [Testing Library - within](https://testing-library.com/docs/dom-testing-library/api-within)
