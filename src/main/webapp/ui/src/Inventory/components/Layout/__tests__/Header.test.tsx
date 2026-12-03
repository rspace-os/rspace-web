import { afterEach, beforeEach, expect, test } from "vitest";
import "@/__tests__/__mocks__/matchMedia";
import "@/__tests__/__mocks__/useOauthToken";
import "@/__tests__/__mocks__/useWhoAmI";
import "@/__tests__/__mocks__/useWebSocketNotifications";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { act, render, screen } from "@testing-library/react";
import MockAdapter from "axios-mock-adapter";
import { observable, runInAction } from "mobx";
import { stubAppChrome } from "@/__tests__/helpers/appChrome";
import { server } from "@/__tests__/mswServer";
import axios from "@/common/axios";
import { languagePreferenceHandlers } from "@/modules/common/language/__tests__/languageMocks";
import { makeMockRootStore } from "../../../../stores/stores/__tests__/RootStore/mocking";
import { storesContext } from "../../../../stores/stores-context";
import Header from "../Header";

const mockAxios = new MockAdapter(axios);

beforeEach(() => {
  mockAxios.reset();
  stubAppChrome(mockAxios);
  mockAxios.onAny().reply(200, {});
  server.use(...languagePreferenceHandlers());
});

afterEach(() => {
  mockAxios.reset();
});

test("the sidebar toggle follows the sidebar when something else closes it", async () => {
  const uiStore = observable({
    sidebarOpen: true,
    toggleSidebar() {
      this.sidebarOpen = !this.sidebarOpen;
    },
  });
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <storesContext.Provider value={makeMockRootStore({ uiStore })}>
        <Header sidebarId="sidebar" />
      </storesContext.Provider>
    </QueryClientProvider>,
  );
  expect(await screen.findByRole("button", { name: "common:appBar.closeSidebar" })).toHaveAttribute(
    "aria-expanded",
    "true",
  );

  act(() => {
    runInAction(() => {
      uiStore.sidebarOpen = false;
    });
  });

  expect(await screen.findByRole("button", { name: "common:appBar.openSidebar" })).toHaveAttribute(
    "aria-expanded",
    "false",
  );
});
