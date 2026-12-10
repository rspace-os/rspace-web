import { screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, test, vi } from "vitest";
import { renderWithRealI18n } from "@/__tests__/helpers/realI18n";
import commonEn from "@/modules/common/i18n/locales/en-US/common.json";
import UpdateBanner from "../UpdateBanner";

const i18nConfig = { resources: { common: commonEn }, defaultNS: "common" };

describe("UpdateBanner", () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  test("Names the version and links to the changelog", async () => {
    await renderWithRealI18n(<UpdateBanner version="v2.30.0" />, i18nConfig);

    expect(screen.getByRole("status")).toHaveTextContent(
      "Your server has been recently updated to RSpace v2.30.0. Check out the new features outlined in our changelog.",
    );
    expect(screen.getByRole("link", { name: "outlined in our changelog" })).toHaveAttribute(
      "href",
      expect.stringContaining("mx11qvqg0i-changelog"),
    );
  });

  test("Closing it stores the version as a plain string", async () => {
    const user = userEvent.setup();
    await renderWithRealI18n(<UpdateBanner version="v2.30.0" />, i18nConfig);

    await user.click(screen.getByRole("button", { name: "Close update banner" }));

    expect(screen.queryByRole("status")).not.toBeInTheDocument();
    expect(window.localStorage.getItem("rspaceBannerClosed")).toBe("v2.30.0");
  });

  test("Stays hidden when closed for the same version", async () => {
    window.localStorage.setItem("rspaceBannerClosed", "v2.30.0");
    await renderWithRealI18n(<UpdateBanner version="v2.30.0" />, i18nConfig);

    expect(screen.queryByRole("status")).not.toBeInTheDocument();
  });

  test("Shows again when closed for an earlier version", async () => {
    window.localStorage.setItem("rspaceBannerClosed", "v2.29.0");
    await renderWithRealI18n(<UpdateBanner version="v2.30.0" />, i18nConfig);

    expect(screen.getByRole("status")).toBeVisible();
  });

  test("Still shows and closes when storage is blocked", async () => {
    const user = userEvent.setup();
    vi.spyOn(Storage.prototype, "getItem").mockImplementation(() => {
      throw new DOMException("blocked", "SecurityError");
    });
    vi.spyOn(Storage.prototype, "setItem").mockImplementation(() => {
      throw new DOMException("blocked", "SecurityError");
    });
    await renderWithRealI18n(<UpdateBanner version="v2.30.0" />, i18nConfig);

    await user.click(screen.getByRole("button", { name: "Close update banner" }));

    expect(screen.queryByRole("status")).not.toBeInTheDocument();
  });
});
