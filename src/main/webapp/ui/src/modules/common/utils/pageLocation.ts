/**
 * The page's location, for code whose tests must observe navigation. jsdom's `location` and its
 * methods are unforgeable, so under Vitest's VM pools a test cannot stub them; it spies on these.
 */
export const pageLocation = {
  /** Undefined once a test's page has been torn down. */
  current: (): Location | undefined => globalThis.location,
  assign: (url: string): void => globalThis.location.assign(url),
  reload: (): void => globalThis.location.reload(),
};
