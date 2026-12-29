import { act } from "@testing-library/react";
import { useEffect } from "react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { getIslandRoot, hasIslandRoot } from "../islandRoots";

function Probe({ onUnmount }: { onUnmount: () => void }) {
  useEffect(() => onUnmount, [onUnmount]);
  return null;
}

function mountProbe(): { container: HTMLDivElement; onUnmount: ReturnType<typeof vi.fn> } {
  const container = document.createElement("div");
  document.body.appendChild(container);
  const onUnmount = vi.fn();
  act(() => {
    getIslandRoot(container).render(<Probe onUnmount={onUnmount} />);
  });
  return { container, onUnmount };
}

const flushObservers = () => act(async () => {});

describe("islandRoots", () => {
  afterEach(async () => {
    document.body.innerHTML = "";
    await flushObservers();
  });

  it("unmounts a root once its container leaves the document", async () => {
    const { container, onUnmount } = mountProbe();

    container.remove();
    await flushObservers();

    expect(onUnmount).toHaveBeenCalledTimes(1);
    expect(hasIslandRoot(container)).toBe(false);
  });

  it("keeps a root whose container is moved within the same task", async () => {
    const { container, onUnmount } = mountProbe();
    const destination = document.createElement("section");
    document.body.appendChild(destination);

    container.remove();
    destination.appendChild(container);
    await flushObservers();

    expect(onUnmount).not.toHaveBeenCalled();
    expect(hasIslandRoot(container)).toBe(true);
  });

  it("returns the same root for the same container", () => {
    const container = document.createElement("div");
    document.body.appendChild(container);

    expect(getIslandRoot(container)).toBe(getIslandRoot(container));
  });

  it("forgets a container reinserted in a later task, so its owner mounts it again", async () => {
    const { container, onUnmount } = mountProbe();

    container.remove();
    await flushObservers();
    document.body.appendChild(container);
    await flushObservers();

    expect(onUnmount).toHaveBeenCalledTimes(1);
    expect(hasIslandRoot(container)).toBe(false);
  });
});
