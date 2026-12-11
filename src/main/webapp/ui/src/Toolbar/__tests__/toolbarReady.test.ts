import type { i18n as I18n } from "i18next";
import { describe, expect, test, vi } from "vitest";
import { toolbarReady } from "../toolbarReady";

function fakeI18n() {
  const listeners = new Set<() => void>();
  const instance = {
    isInitialized: false,
    on: (_event: string, listener: () => void) => listeners.add(listener),
    off: (_event: string, listener: () => void) => listeners.delete(listener),
    loadNamespaces: vi.fn(() => Promise.resolve()),
  };
  return {
    instance,
    listeners,
    initialize: () => {
      instance.isInitialized = true;
      for (const listener of [...listeners]) listener();
    },
  };
}

const flush = () => new Promise((resolve) => setTimeout(resolve, 0));

describe("toolbarReady", () => {
  test("waits for i18next to initialise even after the namespaces have loaded", async () => {
    const i18n = fakeI18n();
    const resolved = vi.fn();
    void toolbarReady(["common"], Promise.resolve(), i18n.instance as unknown as I18n).then(resolved);

    await flush();
    expect(i18n.instance.loadNamespaces).toHaveBeenCalledWith(["common"]);
    expect(resolved).not.toHaveBeenCalled();

    i18n.initialize();
    await flush();
    expect(resolved).toHaveBeenCalledTimes(1);
    expect(i18n.listeners.size).toBe(0);
  });

  test("waits for DOM ready when i18next is already initialised", async () => {
    const i18n = fakeI18n();
    i18n.instance.isInitialized = true;
    let domReady = () => {};
    const resolved = vi.fn();
    void toolbarReady(
      ["common"],
      new Promise<void>((resolve) => {
        domReady = resolve;
      }),
      i18n.instance as unknown as I18n,
    ).then(resolved);

    await flush();
    expect(resolved).not.toHaveBeenCalled();

    domReady();
    await flush();
    expect(resolved).toHaveBeenCalledTimes(1);
  });
});
