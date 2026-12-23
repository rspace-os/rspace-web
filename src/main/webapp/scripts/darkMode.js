/*
 * Dark mode for pages that React does not render: the decorated JSP pages
 * (through common/legacyDarkMode.jsp), pages without a decorator, and pages
 * opened in frames such as TinyMCE plugin dialogs. Load it with a
 * parser-blocking <script> at the end of <head>, after the page's stylesheets
 * and after styles/dark/generated/sheets.js.
 *
 * - Applies the stored mode before first paint, and copies it to the
 *   `rs-color-mode` cookie, from which the server renders the dark
 *   stylesheets (<axt:stylesheet>). The mode is stored in MUI's two keys,
 *   shared with ui/src/colorScheme.ts: `mui-mode` (light, dark or system)
 *   and `mui-color-scheme-dark` (dark or amoled). AMOLED is `mui-mode` dark
 *   with the amoled scheme; it shows the dark stylesheets plus the `amoled`
 *   class on <html>, which their AMOLED rules key on. The mapping must match
 *   storageKeysFor and colorModeFrom in colorScheme.ts.
 * - Adds any dark stylesheet the server could not know about: for stylesheets
 *   linked by scripts, on pages without a server (frames), or when the mode
 *   differs from the cookie. Each goes straight after its source stylesheet;
 *   the rules for <style> blocks and the hand-written legacy-dark.css stay
 *   after every other stylesheet.
 * - Switches to dark only once those stylesheets have loaded, so the page
 *   never shows light panels under dark text. React roots on the page wait
 *   for the same moment through window.rsDarkMode.whenReady.
 * - Follows changes made in other documents (storage events) and to the
 *   system setting, and marks <html> with data-dark-mode so the page's React
 *   roots follow too. Changes made on this page go through
 *   window.rsDarkMode.setMode (common/colorModeSwitch.jsp) or colorScheme.ts,
 *   which apply them themselves. The latest choice always wins: a slow
 *   stylesheet load for an earlier one never repaints it.
 *
 * The dark rules are @scope rules. A browser without @scope keeps the page
 * light and marks it data-dark-mode-unsupported instead.
 */
(function () {
  var root = document.documentElement;
  if (typeof window.CSSScopeRule === "undefined") {
    root.classList.add("light");
    root.setAttribute("data-dark-mode-unsupported", "");
    return;
  }
  root.setAttribute("data-dark-mode", "");

  var src = document.currentScript ? document.currentScript.src : location.origin + "/scripts/darkMode.js";
  var query = src.indexOf("?") === -1 ? "" : src.slice(src.indexOf("?"));
  // The webapp root, including any context path.
  var base = new URL("..", src).pathname;
  var sheets = window.RS_DARK_SHEETS || [];
  var LAST = ["generated/templates.css", "legacy-dark.css"];

  var MODE_KEY = "mui-mode";
  var SCHEME_KEY = "mui-color-scheme-dark";

  /* The values of the two keys for a mode (storageKeysFor in colorScheme.ts). */
  function keysFor(mode) {
    if (mode === "amoled") return { mode: "dark", scheme: "amoled" };
    return { mode: mode === "light" || mode === "dark" ? mode : "system", scheme: "dark" };
  }

  /*
   * The mode the two keys stand for (colorModeFrom in colorScheme.ts). The
   * amoled scheme counts only with dark mode, never in system mode.
   */
  function modeFrom(muiMode, scheme) {
    if (muiMode === "dark") return scheme === "amoled" ? "amoled" : "dark";
    return muiMode === "light" ? "light" : "system";
  }

  /*
   * colorScheme.ts guards Storage.prototype.setItem so only the stored choice
   * reaches MUI's keys; this script writes the choice itself, so it keeps the
   * setItem from before that guard.
   */
  var setItem = Storage.prototype.setItem;
  function store(key, value) {
    setItem.call(window.localStorage, key, value);
  }

  function storedMode() {
    try {
      return modeFrom(window.localStorage.getItem(MODE_KEY), window.localStorage.getItem(SCHEME_KEY));
    } catch (e) {
      return "system"; // storage unavailable; follow the system preference
    }
  }

  function isDark(mode) {
    return mode === "dark" || mode === "amoled" || (mode !== "light" && window.matchMedia("(prefers-color-scheme: dark)").matches);
  }

  function saveCookie(mode) {
    var value = mode === "light" || mode === "dark" || mode === "amoled" ? mode : "system";
    document.cookie = "rs-color-mode=" + value + "; path=/; max-age=31536000; SameSite=Lax";
  }

  function pathOf(link) {
    var path = new URL(link.href, location.href).pathname;
    return path.indexOf(base) === 0 ? path.slice(base.length) : null;
  }

  function darkLink(path, last) {
    var link = document.createElement("link");
    link.rel = "stylesheet";
    link.media = "screen";
    link.href = base + "styles/dark/" + path + query;
    link.setAttribute("data-dark-mode-sheet", "");
    if (last) link.setAttribute("data-dark-mode-last", "");
    return link;
  }

  /*
   * Makes sure every dark stylesheet the page needs exists and applies to the
   * screen, and returns the ones still loading.
   */
  function ensureDarkSheets() {
    var have = {};
    var dark = document.querySelectorAll("link[data-dark-mode-sheet]");
    for (var i = 0; i < dark.length; i++) {
      dark[i].media = "screen";
      have[pathOf(dark[i])] = dark[i];
    }
    var sources = document.querySelectorAll('link[rel~="stylesheet"][href]:not([data-dark-mode-sheet])');
    for (var j = 0; j < sources.length; j++) {
      var path = pathOf(sources[j]);
      if (path === null || sheets.indexOf(path) === -1) continue;
      var darkPath = "styles/dark/generated/" + path;
      if (!have[darkPath]) {
        have[darkPath] = darkLink("generated/" + path, false);
        sources[j].after(have[darkPath]);
      }
    }
    var others = document.querySelectorAll('link[rel~="stylesheet"]:not([data-dark-mode-last])');
    var tail = others.length ? others[others.length - 1] : document.head;
    var container = document.head.contains(tail) ? document.head : document.body || document.head;
    for (var k = 0; k < LAST.length; k++) {
      var lastPath = "styles/dark/" + LAST[k];
      var link = have[lastPath] || darkLink(LAST[k], true);
      have[lastPath] = link;
      // Keep shared rules after the source stylesheets on the head or body,
      // outside fragments that can be replaced independently.
      if (link.parentNode !== container || link.compareDocumentPosition(tail) & Node.DOCUMENT_POSITION_FOLLOWING) {
        container.appendChild(link);
      }
      tail = link;
    }
    var pending = [];
    for (var key in have) {
      if (!have[key].sheet) pending.push(have[key]);
    }
    return pending;
  }

  /* Calls back once the links have loaded (or failed), or after 3 seconds. */
  function whenLoaded(links, callback) {
    var left = links.length;
    var done = false;
    function finish() {
      if (done) return;
      done = true;
      callback();
    }
    if (!left) return finish();
    for (var i = 0; i < links.length; i++) {
      links[i].addEventListener("load", function () {
        if (--left === 0) finish();
      });
      links[i].addEventListener("error", function () {
        if (--left === 0) finish();
      });
    }
    setTimeout(finish, 3000);
  }

  function setDark(dark, amoled) {
    root.classList.toggle("dark", dark);
    root.classList.toggle("light", !dark);
    root.classList.toggle("amoled", dark && amoled);
  }

  /* Counts mode choices; only the latest one's stylesheet load may show it. */
  var choice = 0;

  /*
   * Calls back once `mode` can be shown without light panels flashing, unless
   * another choice comes first.
   */
  function whenReady(mode, callback) {
    var thisChoice = ++choice;
    function latest() {
      if (thisChoice === choice) callback();
    }
    if (isDark(mode)) whenLoaded(ensureDarkSheets(), latest);
    else latest();
  }

  /* Applies a mode. In dark mode, the class changes once the styles are ready. */
  function apply(mode, callback) {
    whenReady(mode, function () {
      setDark(isDark(mode), mode === "amoled");
      if (callback) callback();
    });
  }

  /* Whether this script is dispatching storage events, which its own listener skips. */
  var dispatching = false;

  var reactHandlesSystemMode = false;

  window.rsDarkMode = {
    whenReady: whenReady,
    useReactSystemMode: function () {
      reactHandlesSystemMode = true;
    },
    /**
     * Stores and shows a mode chosen on this page, and tells the page's React
     * roots (scheme first, as colorScheme.ts does).
     */
    setMode: function (mode) {
      var keys = keysFor(mode);
      try {
        store(SCHEME_KEY, keys.scheme);
        store(MODE_KEY, keys.mode);
      } catch (e) {
        // storage unavailable; the choice lasts for this page only
      }
      saveCookie(mode);
      apply(mode, function () {
        dispatching = true;
        try {
          window.dispatchEvent(new StorageEvent("storage", { key: SCHEME_KEY, newValue: keys.scheme }));
          window.dispatchEvent(new StorageEvent("storage", { key: MODE_KEY, newValue: keys.mode }));
        } finally {
          dispatching = false;
        }
      });
    },
    /** The stored mode: system, light, dark or amoled. */
    storedMode: storedMode,
  };

  var mode = storedMode();
  // A leftover amoled scheme without dark mode would show in the React roots'
  // system mode; reset it before they read it.
  try {
    var scheme = window.localStorage.getItem(SCHEME_KEY);
    if (scheme !== null && scheme !== keysFor(mode).scheme) store(SCHEME_KEY, keysFor(mode).scheme);
  } catch (e) {
    // storage unavailable; nothing stored to reset
  }
  saveCookie(mode);
  if (isDark(mode)) {
    // Stylesheets the server rendered block rendering by themselves; any the
    // page has to add do not, so it stays hidden until all have loaded.
    setDark(true, mode === "amoled");
    var pending = ensureDarkSheets();
    if (pending.length) {
      root.style.visibility = "hidden";
      whenLoaded(pending, function () {
        root.style.visibility = "";
      });
    }
  } else {
    setDark(false, false);
  }

  // Changes from other documents. Same-page events (no storageArea) come from
  // colorScheme.ts or setMode, which apply the change themselves, or from
  // colorScheme.ts while printing, which must not reach the page. The two
  // keys change one after the other, so each event re-reads both. On pages
  // with React roots, colorScheme.ts's listener runs after this one and calls
  // whenReady for the same change, which supersedes this apply by design: it
  // sets the same classes and also color-scheme and the rspace-ds-theme key.
  window.addEventListener("storage", function (event) {
    if (dispatching || !event.storageArea) return;
    if (event.key !== MODE_KEY && event.key !== SCHEME_KEY) return;
    var current = storedMode();
    saveCookie(current);
    apply(current);
  });
  // Not a new choice, so it must not cancel one still loading; it applies
  // only while the mode is still system.
  window.matchMedia("(prefers-color-scheme: dark)").addEventListener("change", function () {
    if (reactHandlesSystemMode || storedMode() !== "system") return;
    function show() {
      if (storedMode() === "system") setDark(isDark("system"), false);
    }
    if (isDark("system")) whenLoaded(ensureDarkSheets(), show);
    else show();
  });
  // Stylesheets the parser links later come with the server's dark links,
  // which follow them; once parsing ends, the <style>-block and hand-written
  // rules move after them all.
  document.addEventListener("DOMContentLoaded", function () {
    if (root.classList.contains("dark")) ensureDarkSheets();
  });
  // Stylesheets that scripts link later.
  new MutationObserver(function (records) {
    if (document.readyState === "loading" || !root.classList.contains("dark")) return;
    for (var i = 0; i < records.length; i++) {
      var added = records[i].addedNodes;
      for (var j = 0; j < added.length; j++) {
        if (added[j].nodeName === "LINK" && !added[j].hasAttribute("data-dark-mode-sheet")) {
          ensureDarkSheets();
          return;
        }
      }
    }
  }).observe(document, { childList: true, subtree: true });
})();
