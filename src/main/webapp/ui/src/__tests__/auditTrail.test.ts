import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { runInNewContext } from "node:vm";
import { expect, it } from "vitest";
import { legacyMsg } from "@/__tests__/helpers/legacyI18n";

function convert(events: Record<string, unknown>[]) {
  const response = {
    data: { results: events.map((event) => ({ timestamp: 0, event, data: { action: event.action } })) },
  };
  const source = readFileSync(resolve(__dirname, "../../../scripts/pages/audit.js"), "utf8");
  runInNewContext(`${source}\n_convertAuditTrailResults(response);`, {
    $: () => ({ ready: () => undefined }),
    document: {},
    RS: { msg: legacyMsg },
    response,
  });
}

it("shows the action, type, link and details a server decorator words", () => {
  const event: Record<string, unknown> = {
    action: "WRITE",
    domain: "BOOKING",
    description: "subject=alice",
    details: "Status: Cancelled; On behalf of alice",
    displayAction: "Cancelled",
    displayDomain: "Bookings",
    resourceHref: "/booking/calendar/bookings/12",
    data: { data: { id: "bookings:12" } },
  };

  convert([event]);

  expect(event).toMatchObject({
    description: "Status: Cancelled; On behalf of alice",
    displayAction: "Cancelled",
    displayDomain: "Bookings",
    resourceHref: "/booking/calendar/bookings/12",
  });
});

it("keeps the raw action, type, description and global ID link of an undecorated event", () => {
  const event: Record<string, unknown> = {
    action: "WRITE",
    domain: "RECORD",
    description: "Renamed",
    details: null,
    data: { data: { id: "SD3" } },
  };

  convert([event]);

  expect(event).toMatchObject({
    description: "Renamed",
    displayAction: "WRITE",
    displayDomain: "RECORD",
    resourceHref: "/globalId/SD3",
  });
});
