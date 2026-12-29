import { render, renderHook, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { delay, HttpResponse, http } from "msw";
import type React from "react";
import { describe, expect, test, vi } from "vitest";
import { server } from "@/__tests__/mswServer";
import useUiPreference, { PREFERENCES, UiPreferences } from "../useUiPreference";

const wrapper = ({ children }: { children: React.ReactNode }) => <UiPreferences>{children}</UiPreferences>;

const PREFERENCE_URL = "/userform/ajax/preference";

function SortControl() {
  const [orderBy, setOrderBy] = useUiPreference<string>(PREFERENCES.GALLERY_SORT_BY, {
    defaultValue: "modificationDate",
  });
  const [sortOrder, setSortOrder] = useUiPreference<string>(PREFERENCES.GALLERY_SORT_ORDER, {
    defaultValue: "DESC",
  });
  return (
    <button
      type="button"
      onClick={() => {
        setSortOrder("ASC");
        setOrderBy("name");
      }}
    >
      {`${orderBy} ${sortOrder}`}
    </button>
  );
}

describe("useUiPreference", () => {
  test("the setter rejects and logs when the server does not save", async () => {
    const warn = vi.spyOn(console, "warn").mockImplementation(() => {});
    server.use(
      http.get("/userform/ajax/preference", () => HttpResponse.json({})),
      http.post("/userform/ajax/preference", () => new HttpResponse(null, { status: 500 })),
    );
    const { result } = renderHook(
      () => useUiPreference<string | null>(PREFERENCES.WORKSPACE_DEFAULT_SEARCH, { defaultValue: null }),
      { wrapper },
    );
    await waitFor(() => expect(result.current).not.toBeNull());

    await expect(result.current[1]("x")).rejects.toThrow();
    expect(warn).toHaveBeenCalled();
    warn.mockRestore();
  });

  test("Two preferences changed together are both saved", async () => {
    let stored: Record<string, { value: unknown }> = {};
    server.use(
      http.get(PREFERENCE_URL, async () => {
        const snapshot = stored;
        // A slow read lets a second save start before the first one has written.
        await delay(20);
        return HttpResponse.json(snapshot);
      }),
      http.post(PREFERENCE_URL, async ({ request }) => {
        stored = JSON.parse(String((await request.formData()).get("value"))) as typeof stored;
        return new HttpResponse(null, { status: 200 });
      }),
    );
    const user = userEvent.setup();
    render(
      <UiPreferences>
        <SortControl />
      </UiPreferences>,
    );

    await user.click(await screen.findByRole("button", { name: "modificationDate DESC" }));

    expect(screen.getByRole("button", { name: "name ASC" })).toBeInTheDocument();
    await vi.waitFor(() => {
      expect(stored.GALLERY_SORT_BY?.value).toBe("name");
      expect(stored.GALLERY_SORT_ORDER?.value).toBe("ASC");
    });
  });
});
