import { beforeEach, describe, expect, test } from "vitest";
import "@/__tests__/__mocks__/matchMedia";
import "@/__tests__/__mocks__/useOauthToken";
import "@/__tests__/__mocks__/useWhoAmI";
import "@/__tests__/__mocks__/useWebSocketNotifications";
import { render, screen, waitFor } from "@testing-library/react";
import { HttpResponse, http } from "msw/http";
import { uiNavigationData } from "@/__tests__/helpers/appChrome";
import { server } from "@/__tests__/mswServer";
import { SimplePageWithAppBar } from "../index.story";
import useUiNavigationData from "../useUiNavigationData";

let navigationDataRequests = 0;
let respondToNavigationData: Promise<void> = Promise.resolve();

async function waitForLoaded() {
  await waitFor(() => {
    expect(screen.getAllByRole("button", { name: "common:appBar.accountMenu" })[0]).toBeEnabled();
  });
}

function UserDetails() {
  const uiNavigationData = useUiNavigationData();
  if (uiNavigationData.tag !== "success") return null;
  const { fullName, email, orcidId } = uiNavigationData.value.userDetails;
  return (
    <ul>
      <li>{fullName}</li>
      <li>{email}</li>
      <li>{orcidId}</li>
    </ul>
  );
}

describe("useUiNavigationData", () => {
  beforeEach(() => {
    navigationDataRequests = 0;
    respondToNavigationData = Promise.resolve();
    server.use(
      http.get("/api/v1/userDetails/uiNavigationData", async () => {
        navigationDataRequests += 1;
        await respondToNavigationData;
        return HttpResponse.json(uiNavigationData());
      }),
      http.get("/session/ajax/livechatProperties", () => HttpResponse.json({ livechatEnabled: false })),
    );
  });

  test("A page app bar, a dialog app bar and their help buttons share one request", async () => {
    render(
      <>
        <SimplePageWithAppBar variant="page" currentPage="Workspace" />
        <SimplePageWithAppBar variant="dialog" currentPage="Some dialog" />
      </>,
    );
    await waitForLoaded();

    expect(navigationDataRequests).toBe(1);
  });

  test("A component mounted after the user details change shows the new values without another request", async () => {
    render(<SimplePageWithAppBar variant="page" currentPage="Workspace" />);
    await waitForLoaded();

    window.dispatchEvent(new CustomEvent("USER_RENAME", { detail: { fullName: "Renamed User" } }));
    window.dispatchEvent(new CustomEvent("USER_SET_EMAIL", { detail: { email: "renamed@example.com" } }));
    window.dispatchEvent(new CustomEvent("USER_SET_ORCID", { detail: { orcidId: "0000-0002-1825-0097" } }));
    render(<UserDetails />);

    expect(await screen.findByText("Renamed User")).toBeInTheDocument();
    expect(screen.getByText("renamed@example.com")).toBeInTheDocument();
    expect(screen.getByText("0000-0002-1825-0097")).toBeInTheDocument();
    expect(navigationDataRequests).toBe(1);
  });

  test("A rename while the request is in flight is not overwritten by the response", async () => {
    let respond = () => {};
    respondToNavigationData = new Promise((resolve) => {
      respond = resolve;
    });
    render(<UserDetails />);
    await waitFor(() => {
      expect(navigationDataRequests).toBe(1);
    });

    window.dispatchEvent(new CustomEvent("USER_RENAME", { detail: { fullName: "Renamed User" } }));
    respond();
    expect(await screen.findByText("Renamed User")).toBeInTheDocument();

    render(<UserDetails />);
    await waitFor(() => {
      expect(screen.getAllByText("Renamed User")).toHaveLength(2);
    });
    expect(screen.queryByText("user user")).not.toBeInTheDocument();
    expect(navigationDataRequests).toBe(1);
  });
});
