/** Full-page navigation. Tests spy on this object, because jsdom does not let them replace `window.location`. */
export const browserLocation = {
  assign: (url: string) => window.location.assign(url),
  reload: () => window.location.reload(),
};
