import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { waitFor } from "@testing-library/react";
import { HttpResponse, http } from "msw";
import { beforeAll, describe, expect, it } from "vitest";
import { legacyMsg } from "@/__tests__/helpers/legacyI18n";
import { runLegacyScript } from "@/__tests__/helpers/runLegacyScript";
import { server } from "@/__tests__/mswServer";

type LegacyGlobals = typeof globalThis & {
  $: ((ready: () => void) => void) & { fn: Record<string, unknown> };
  RS: object;
  createURL: (path: string) => string;
};

const legacy = globalThis as LegacyGlobals;

function loadScript(path: string) {
  runLegacyScript(readFileSync(resolve(__dirname, "../../../scripts", path), "utf8"));
}

const LISTS = [
  {
    name: "sent requests",
    list: "myrequestList",
    link: "page_link",
    path: "/dashboard/ajax/listMyRequests",
    badge: "sentRequestsBadge",
  },
  {
    name: "received messages",
    list: "messageList",
    link: "mor_pagelink",
    path: "/dashboard/ajax/allMessages",
    badge: "messagesBadge",
  },
  {
    name: "notifications",
    list: "notificationList",
    link: "ntfcn_pagelink",
    path: "/dashboard/ajax/listNotifications",
    badge: "notificationsBadge",
  },
];

beforeAll(async () => {
  loadScript("bower_components/jquery/dist/jquery.min.js");
  legacy.$.fn.dialog = () => legacy.$;
  legacy.RS = { msg: legacyMsg, webResultCache: { get: () => undefined, put: () => {}, clearAll: () => {} } };
  legacy.createURL = (path) => path;
  loadScript("tinymce/tinymce5109/dompurify.min.js");
  loadScript("pages/messaging/notifications.js");
  loadScript("pages/messaging/messages.js");
  loadScript("pages/messaging/myrequests.js");
  await new Promise<void>((ready) => legacy.$(() => ready()));
});

describe("Messaging badges after paging", () => {
  it.each(LISTS)("shows the $name total of the page the user opens", async ({ list, link, path, badge }) => {
    server.use(
      http.get(`*${path}`, () =>
        HttpResponse.text(
          `<input type="hidden" class="messagingListing" data-listing-url="${path}" data-total="10" data-badge-id="${badge}" />`,
        ),
      ),
    );
    document.body.innerHTML = `<span id="${badge}">11</span><div class="${list}"><a class="${link}" id="page_${path}?pageNumber=1">2</a></div>`;

    document.querySelector<HTMLElement>(`.${link}`)?.click();

    await waitFor(() => expect(document.getElementById(badge)).toHaveTextContent("10"));
  });
});

describe("Messaging listings after a change", () => {
  it("drops a notification listing that predates a delete", async () => {
    let releaseSort: () => void = () => {};
    const sortHeld = new Promise<void>((release) => {
      releaseSort = release;
    });
    let sortAnswered = false;
    const fragment = (total: number, text: string) =>
      `<input type="hidden" class="messagingListing" data-listing-url="/dashboard/ajax/listNotifications" data-total="${total}" data-badge-id="notificationsBadge" /><p>${text}</p>`;
    server.use(
      http.get("*/dashboard/ajax/listNotifications", async () => {
        await sortHeld;
        sortAnswered = true;
        return HttpResponse.text(fragment(11, "before delete"));
      }),
      http.post("*/dashboard/ajax/markAsRead", () => HttpResponse.text(fragment(1, "after delete"))),
    );
    document.body.innerHTML = `<span id="notificationsBadge">11</span><div class="notificationList"><a class="notifcnOrderBy" id="orderBy_creationTime">Date</a><a id="deleteAllOnPageLink">Delete all displayed</a></div>`;

    document.querySelector<HTMLElement>(".notifcnOrderBy")?.click();
    document.querySelector<HTMLElement>("#deleteAllOnPageLink")?.click();
    await waitFor(() => expect(document.getElementById("notificationsBadge")).toHaveTextContent("1"));
    releaseSort();
    await waitFor(() => expect(sortAnswered).toBe(true));
    await new Promise((settled) => setTimeout(settled, 50));

    expect(document.getElementById("notificationsBadge")).toHaveTextContent("1");
    expect(document.querySelector(".notificationList")).toHaveTextContent("after delete");
  });
});
