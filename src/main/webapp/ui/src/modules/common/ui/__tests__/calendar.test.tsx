import { render, screen } from "@testing-library/react";
import { createInstance } from "i18next";
import ICU from "i18next-icu";
import { I18nextProvider } from "react-i18next";
import { afterEach, describe, expect, it, vi } from "vitest";
import common from "@/modules/common/i18n/locales/en-US/common.json";
import { Calendar } from "../calendar";

async function i18nIn(language: string) {
  const i18n = createInstance();
  await i18n.use(ICU).init({
    lng: language,
    resources: { [language]: { common } },
    defaultNS: "common",
    ns: ["common"],
    keySeparator: ".",
    nsSeparator: ":",
    interpolation: { escapeValue: false },
    react: { useSuspense: false },
  });
  return i18n;
}

describe("Calendar", () => {
  afterEach(() => vi.restoreAllMocks());

  it.each([
    ["en-US", "March 2025", "Monday, March 3, 2025", "Monday"],
    ["fr-FR", "mars 2025", "lundi 3 mars 2025", "lundi"],
  ])("names months, weekdays and days in the %s UI language", async (language, caption, day, firstWeekday) => {
    // The week starts on the browser region's first day: a Monday-first region, unlike the Sunday default.
    const resolvedOptions = Intl.DateTimeFormat.prototype.resolvedOptions;
    vi.spyOn(Intl.DateTimeFormat.prototype, "resolvedOptions").mockImplementation(function (this: Intl.DateTimeFormat) {
      return { ...resolvedOptions.call(this), locale: "en-GB" };
    });
    render(
      <I18nextProvider i18n={await i18nIn(language)}>
        <Calendar mode="single" month={new Date(2025, 2, 1)} />
      </I18nextProvider>,
    );

    expect(screen.getByText(caption)).toBeVisible();
    // DayPicker hides the weekday row.
    expect(screen.getAllByRole("columnheader", { hidden: true })[0]).toHaveAccessibleName(firstWeekday);
    expect(screen.getByRole("button", { name: day })).toBeVisible();
  });
});
