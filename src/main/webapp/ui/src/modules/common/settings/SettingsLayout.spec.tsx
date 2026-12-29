import "@/modules/common/styles/index.css";
import { cleanup, render } from "@testing-library/react";
import { createPortal } from "react-dom";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import { page, userEvent } from "vitest/browser";
import { expectNoAxeViolations } from "@/__tests__/pageObjects/accessibility";
import { SettingsLayoutStory, SettingsLayoutWithoutSidebarStory } from "./SettingsLayout.story";

const search = page.getByRole("combobox", { name: "Search settings" });
const option = (name: string) => page.getByRole("option", { name: new RegExp(`^${name}`) });
const section = (name: string) =>
  page.getByRole("navigation", { name: "Settings sections" }).getByRole("button", { name: new RegExp(`^${name}`) });
const save = page.getByRole("button", { name: "Save" });
const discard = page.getByRole("button", { name: "Discard" });
const allDay = page.getByRole("checkbox", { name: "Open all day" });
const zone = page.getByRole("textbox", { name: "Time zone" });
const email = page.getByRole("checkbox", { name: "Email alerts" });

beforeEach(async () => {
  await page.viewport(1200, 700);
});

afterEach(cleanup);

describe("Search", () => {
  test("choosing a result with the keyboard scrolls to the setting and focuses its control", async () => {
    render(<SettingsLayoutStory onSave={vi.fn()} />);
    await search.fill("timezone");
    await expect.element(option("Time zone")).toMatchTextContent("Region");
    await userEvent.keyboard("{Enter}");
    await expect.element(zone).toHaveFocus();
    await expect.element(zone).toBeInViewport({ ratio: 1 });
    await expect.element(section("Region")).toHaveAttribute("aria-current", "location");
    await expect.element(option("Time zone")).not.toBeInTheDocument();
    await expect.element(search).toHaveValue("timezone");
  });

  test("a setting that another one disables says so and leads to that one", async () => {
    render(<SettingsLayoutStory onSave={vi.fn()} />);
    await search.fill("opens");
    await expect.element(option("Opens at")).toMatchTextContent("Turn off “Open all day” first");
    await option("Opens at").click();
    await expect.element(allDay).toHaveFocus();
    await allDay.click();
    await search.click();
    await expect.element(option("Opens at")).not.toMatchTextContent("Turn off");
    await option("Opens at").click();
    await expect.element(page.getByLabelText("Opens at")).toHaveFocus();
  });

  test("says when nothing matches", async () => {
    render(<SettingsLayoutStory onSave={vi.fn()} />);
    await search.fill("zzz");
    await expect.element(page.getByText("No setting matches “zzz”.", { exact: false })).toBeVisible();
  });
});

test("the section menu follows scrolling and moves to a section's heading", async () => {
  render(<SettingsLayoutStory onSave={vi.fn()} />);
  await expect.element(section("Hours")).toHaveAttribute("aria-current", "location");
  await section("Region").click();
  await expect.element(page.getByRole("heading", { name: "Region" })).toHaveFocus();
  await expect.element(section("Region")).toHaveAttribute("aria-current", "location");
  await expect
    .poll(() => page.getByRole("heading", { name: "Region" }).element().getBoundingClientRect().top)
    .toBeLessThan(60);
  // The last section is too short to reach the top of the window.
  await expect
    .poll(() => {
      // Scrolling is ignored until the jump above settles, so each attempt scrolls again.
      window.scrollBy({ top: -10, behavior: "instant" });
      window.scrollTo({ top: document.documentElement.scrollHeight, behavior: "instant" });
      return section("Alerts").element().getAttribute("aria-current");
    })
    .toBe("location");
});

describe("Saving", () => {
  test("one save bar saves every changed form, then hands focus back to the last edited control", async () => {
    const onSave = vi.fn();
    render(<SettingsLayoutStory onSave={onSave} />);
    await expect.element(save).not.toBeInTheDocument();
    await zone.fill("Europe/London");
    await email.click();
    await expect.element(section("Region")).toMatchTextContent("(unsaved changes)");
    await expect.element(section("Alerts")).toMatchTextContent("(unsaved changes)");
    await expect.element(section("Hours")).not.toMatchTextContent("(unsaved changes)");
    // Let the save bar fade in before measuring contrast.
    await Promise.all(document.getAnimations().map((animation) => animation.finished));
    await expectNoAxeViolations();
    await save.click();
    expect(onSave.mock.calls).toEqual([
      ["hours", { allDay: true, opensAt: "09:00", zone: "Europe/London" }],
      ["alerts", { email: true }],
    ]);
    await expect.element(page.getByRole("button", { name: "Saved" })).toBeDisabled();
    await expect.element(email).toHaveFocus();
    await expect.element(page.getByRole("button", { name: "Saved" })).not.toBeInTheDocument();
  });

  test("Enter saves the form being edited", async () => {
    const onSave = vi.fn();
    render(<SettingsLayoutStory onSave={onSave} />);
    await zone.fill("Asia/Tokyo");
    await userEvent.keyboard("{Enter}");
    expect(onSave).toHaveBeenCalledExactlyOnceWith("hours", { allDay: true, opensAt: "09:00", zone: "Asia/Tokyo" });
  });

  test("an invalid setting blocks saving, and Show leads to it", async () => {
    render(<SettingsLayoutStory onSave={vi.fn()} />);
    await zone.fill("");
    await expect.element(save).toBeDisabled();
    window.scrollTo({ top: 0, behavior: "instant" });
    await page.getByRole("button", { name: "Show" }).click();
    await expect.element(zone).toHaveFocus();
    await expect.element(zone).toBeInViewport({ ratio: 1 });
  });

  test("Discard restores every form", async () => {
    const onSave = vi.fn();
    render(<SettingsLayoutStory onSave={onSave} />);
    await zone.fill("Asia/Tokyo");
    await email.click();
    await discard.click();
    await expect.element(zone).toHaveValue("UTC");
    await expect.element(email).not.toBeChecked();
    await expect.element(save).not.toBeInTheDocument();
    expect(onSave).not.toHaveBeenCalled();
  });
});

test("on a narrow page, focused controls stay clear of the sticky menu", async () => {
  await page.viewport(390, 700);
  render(<SettingsLayoutStory onSave={vi.fn()} />);
  await search.fill("email");
  await userEvent.keyboard("{Enter}");
  await expect.element(email).toHaveFocus();
  await expect.element(section("Alerts")).toBeInViewport({ ratio: 0.9 });
  const menu = page.getByRole("navigation", { name: "Settings sections" });
  await expect
    .poll(() => email.element().getBoundingClientRect().top - menu.element().getBoundingClientRect().bottom)
    .toBeGreaterThan(0);
  expect(document.documentElement.scrollWidth).toBeLessThanOrEqual(390);
});

test("without sections, shows only the form and its save bar", async () => {
  const onSave = vi.fn();
  render(<SettingsLayoutWithoutSidebarStory onSave={onSave} />);
  await email.click();
  await expect.element(search).not.toBeInTheDocument();
  await expect.element(page.getByRole("navigation", { name: "Settings sections" })).not.toBeInTheDocument();
  await save.click();
  expect(onSave).toHaveBeenCalledExactlyOnceWith({ email: true });
});

test("works inside a shadow root", async () => {
  const host = document.body.appendChild(document.createElement("div"));
  const shadowRoot = host.attachShadow({ mode: "open" });
  const onSave = vi.fn();
  render(createPortal(<SettingsLayoutStory onSave={onSave} />, shadowRoot));
  await search.fill("zone");
  await userEvent.keyboard("{Enter}");
  await expect.poll(() => shadowRoot.activeElement).toBe(zone.element());
  await zone.fill("Asia/Tokyo");
  await save.click();
  expect(onSave).toHaveBeenCalledOnce();
  await expect.poll(() => shadowRoot.activeElement).toBe(zone.element());
  host.remove();
});
