import { afterEach, beforeEach, describe, expect, test } from "vitest";
import "@/__tests__/__mocks__/matchMedia";
import "@/__tests__/__mocks__/useOauthToken";
import "@/__tests__/__mocks__/useWhoAmI";
import "@/__tests__/__mocks__/useWebSocketNotifications";
import { render, screen, waitFor } from "@testing-library/react";
import MockAdapter from "axios-mock-adapter";
import { stubAppChrome } from "@/__tests__/helpers/appChrome";
import axios from "@/common/axios";
import { SimplePageWithAppBar } from "../index.story";
import useUiNavigationData from "../useUiNavigationData";

const mockAxios = new MockAdapter(axios);

function navigationDataRequests(): number {
  return mockAxios.history.get.filter(({ url }) => url === "/api/v1/userDetails/uiNavigationData").length;
}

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
    mockAxios.reset();
    stubAppChrome(mockAxios);
    mockAxios.onAny().reply(200, {});
  });

  afterEach(() => {
    mockAxios.reset();
  });

  test("A page app bar, a dialog app bar and their help buttons share one request", async () => {
    render(
      <>
        <SimplePageWithAppBar variant="page" currentPage="Workspace" />
        <SimplePageWithAppBar variant="dialog" currentPage="Some dialog" />
      </>,
    );
    await waitForLoaded();

    expect(navigationDataRequests()).toBe(1);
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
    expect(navigationDataRequests()).toBe(1);
  });
});
