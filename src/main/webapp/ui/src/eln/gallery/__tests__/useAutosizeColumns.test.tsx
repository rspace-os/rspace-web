import type { useGridApiRef } from "@mui/x-data-grid";
import { renderHook } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { useAutosizeColumns } from "../components/LinkedDocumentsPanel";

function stubApiRef() {
  const autosizeColumns = vi.fn(() => Promise.resolve());
  const apiRef = { current: { autosizeColumns } } as unknown as ReturnType<typeof useGridApiRef>;
  return { apiRef, autosizeColumns };
}

describe("useAutosizeColumns", () => {
  beforeEach(() => {
    vi.useFakeTimers();
  });
  afterEach(() => {
    vi.useRealTimers();
  });

  it("sizes the columns shortly after rows arrive", () => {
    const { apiRef, autosizeColumns } = stubApiRef();

    renderHook(() => useAutosizeColumns(apiRef, [{ id: 1 }]));
    vi.advanceTimersByTime(10);

    expect(autosizeColumns).toHaveBeenCalledTimes(1);
  });

  it("schedules nothing without rows", () => {
    const { apiRef, autosizeColumns } = stubApiRef();

    renderHook(() => useAutosizeColumns(apiRef, null));
    vi.advanceTimersByTime(10);

    expect(autosizeColumns).not.toHaveBeenCalled();
  });

  it("cancels a pending sizing when the section unmounts first", () => {
    const { apiRef, autosizeColumns } = stubApiRef();
    const { unmount } = renderHook(() => useAutosizeColumns(apiRef, [{ id: 1 }]));

    unmount();
    vi.advanceTimersByTime(10);

    expect(autosizeColumns).not.toHaveBeenCalled();
  });
});
