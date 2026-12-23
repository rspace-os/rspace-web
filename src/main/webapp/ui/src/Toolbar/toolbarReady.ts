import type { FlatNamespace, i18n as I18n } from "i18next";
import i18n from "@/modules/common/i18n";
import { domReady } from "@/util/domReady";

function initialized(instance: I18n): Promise<void> {
  if (instance.isInitialized) return Promise.resolve();
  return new Promise((resolve) => {
    const done = () => {
      instance.off("initialized", done);
      resolve();
    };
    instance.on("initialized", done);
  });
}

/**
 * Resolves once the DOM is ready and i18next has initialised and loaded
 * `namespaces`. Gating the entrypoint's own first mount on this keeps it from
 * suspending into its skeleton, whose reveal React throttles by about 300 ms.
 * It does not cover every first render: legacy code (coreEditor.js,
 * journal.js) calls `window.renderToolbar` itself at jQuery ready or on entry
 * load, which can create the root before this resolves; the entrypoint's later
 * call then only re-renders it. react-i18next treats a namespace as loaded
 * only after i18next has initialised, which can come after `loadNamespaces`
 * resolves. `loadNamespaces` resolves even when a catalogue fails to load.
 */
export function toolbarReady(
  namespaces: readonly FlatNamespace[],
  ready: Promise<void> = domReady,
  instance: I18n = i18n,
): Promise<void> {
  return Promise.all([ready, initialized(instance), instance.loadNamespaces([...namespaces])]).then(() => {});
}
