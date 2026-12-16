/**
 * The Inventory search URL that lists records with the given tag. The query is
 * encoded because tags may contain characters such as `#`, `&` and `+`.
 */
export function tagSearchUrl(tag: string): string {
  return `/inventory/search?${new URLSearchParams({ query: `l: (tags:"${tag}")` }).toString()}`;
}
