import { ClockIcon } from "lucide-react";
import { expect, test } from "vitest";
import { type SettingsEntry, searchSettings } from "../settingsSearch";

const sections = [
  { id: "hours", title: "Opening hours", icon: ClockIcon },
  { id: "display", title: "Display", icon: ClockIcon },
];
const entries: SettingsEntry[] = [
  { id: "start", section: "hours", label: "Day starts at", keywords: "time" },
  { id: "zone", section: "display", label: "Time zone", keywords: "utc" },
  { id: "format", section: "display", label: "Preferred time format", keywords: "24-hour" },
  { id: "language", section: "display", label: "Français" },
];
const find = (query: string) => searchSettings(query, entries, sections).map(({ id }) => id);

test.each([
  ["timezone", ["zone"]],
  ["24h", ["format"]],
  ["francais", ["language"]],
  ["format time", ["format"]],
  ["opening", ["start"]],
  ["nothing here", []],
  ["  ", []],
])("%j finds %j", (query, ids) => {
  expect(find(query)).toEqual(ids);
});

test("labels that start with the query come first, then other label matches, then keyword matches", () => {
  expect(find("time")).toEqual(["zone", "format", "start"]);
});
