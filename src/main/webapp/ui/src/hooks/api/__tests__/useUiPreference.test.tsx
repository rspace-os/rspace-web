import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { delay, HttpResponse, http } from "msw";
import { describe, expect, test, vi } from "vitest";
import { server } from "@/__tests__/mswServer";
import useUiPreference, { PREFERENCES, UiPreferences } from "../useUiPreference";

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
