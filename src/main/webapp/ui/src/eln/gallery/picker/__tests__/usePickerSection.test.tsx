import { act, renderHook } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";

const { mockSetPreference } = vi.hoisted(() => ({ mockSetPreference: vi.fn() }));
vi.mock("@/hooks/api/useUiPreference", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/hooks/api/useUiPreference")>()),
  default: () => ["Chemistry", mockSetPreference],
}));

import usePickerSection from "../usePickerSection";

describe("usePickerSection", () => {
  beforeEach(() => {
    mockSetPreference.mockReset();
  });

  it("opens on the remembered section and remembers the next one", () => {
    const { result } = renderHook(() => usePickerSection());

    expect(result.current[0]).toBe("Chemistry");
    act(() => result.current[1]("Images"));
    expect(mockSetPreference).toHaveBeenCalledWith("Images");
  });

  it("stays on the only section the caller allows, without overwriting the remembered one", () => {
    const { result } = renderHook(() => usePickerSection("NetworkFiles"));

    expect(result.current[0]).toBe("NetworkFiles");
    // the breadcrumb's section root sets the section again
    act(() => result.current[1]("NetworkFiles"));
    expect(result.current[0]).toBe("NetworkFiles");
    expect(mockSetPreference).not.toHaveBeenCalled();
  });
});
