import { act, within } from "@testing-library/react";
import type React from "react";
import { useEffect } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

const userDetails = vi.hoisted(() => ({
  renders: [] as Array<number>,
  unmounts: [] as Array<number>,
}));

vi.mock("@/components/UserDetails", () => ({
  default: function UserDetailsStub({ userId }: { userId: number }) {
    userDetails.renders.push(userId);
    useEffect(
      () => () => {
        userDetails.unmounts.push(userId);
      },
      [userId],
    );
    return <span>{`user ${userId}`}</span>;
  },
}));

vi.mock("@/modules/common/i18n/I18nRoot", () => ({
  default: ({ children }: { children: React.ReactNode }) => <>{children}</>,
}));

const chip = (userId: number) => `<div class="user-details" data-user-id="${userId}" data-username="u${userId}"></div>`;

const flushObservers = () => act(async () => {});

const findText = (text: string) => within(document.body).findByText(text);

async function loadEntrypoint() {
  vi.resetModules();
  await act(async () => {
    await import("../UserDetailsEntrypoint");
  });
  return import("@/util/islandRoots");
}

describe("UserDetailsEntrypoint", () => {
  beforeEach(() => {
    userDetails.renders.length = 0;
    userDetails.unmounts.length = 0;
    // A fresh body, so the observers of the entrypoint loaded by an earlier test watch a detached node.
    document.documentElement.replaceChild(document.createElement("body"), document.body);
    document.body.innerHTML = `<table id="file_table"><tbody><tr><td>${chip(1)}</td></tr></tbody></table>`;
  });

  afterEach(async () => {
    document.body.innerHTML = "";
    await flushObservers();
  });

  it("unmounts a chip when the listing replaces its HTML", async () => {
    await loadEntrypoint();
    await findText("user 1");

    const table = document.getElementById("file_table");
    if (!table) throw new Error("Expected the listing table");
    table.innerHTML = `<tbody><tr><td>${chip(2)}</td></tr></tbody>`;
    await flushObservers();

    expect(userDetails.unmounts).toContain(1);
    await findText("user 2");
  });

  it("never mounts a chip that is added and removed in one task", async () => {
    const { hasIslandRoot } = await loadEntrypoint();
    await findText("user 1");

    const cell = document.querySelector("td");
    if (!cell) throw new Error("Expected a table cell");
    cell.insertAdjacentHTML("beforeend", chip(2));
    const second = cell.lastElementChild;
    if (!second) throw new Error("Expected the second chip");
    second.remove();
    await flushObservers();

    expect(userDetails.renders).not.toContain(2);
    expect(hasIslandRoot(second)).toBe(false);
  });
});
