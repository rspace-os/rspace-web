import "@/stores/stores/RootStore";
import "@/__tests__/__mocks__/useOauthToken";
import { render, screen } from "@testing-library/react";
import { runInAction } from "mobx";
import { HttpResponse, http } from "msw";
import { afterEach, beforeEach, describe, expect, test } from "vitest";
import { server } from "@/__tests__/mswServer";
import useWhoAmI from "@/hooks/api/useWhoAmI";
import { resetWhoAmIInvalidationForTests } from "@/hooks/api/whoAmIQuery";
import getRootStore from "../../getRootStore";

beforeEach(() => {
  runInAction(() => {
    getRootStore().authStore.isSynchronizing = false;
  });
});

afterEach(() => {
  resetWhoAmIInvalidationForTests();
});

function Consumer() {
  const user = useWhoAmI();
  return <output>{user.tag === "success" ? user.value.label : ""}</output>;
}

function countRequests() {
  const counts = { whoami: 0, isOperatedAs: 0 };
  server.use(
    // ElnApiService appends a trailing slash to the resource.
    http.get(/\/api\/v1\/userDetails\/whoami\/?$/, () => {
      counts.whoami++;
      return HttpResponse.json({
        id: 1,
        username: "user1a",
        firstName: "Test",
        lastName: "User",
        email: "user1a@example.com",
        hasPiRole: false,
        hasSysAdminRole: false,
        workbenchId: 1,
      });
    }),
    http.get(/\/api\/v1\/userDetails\/isOperatedAs\/?$/, () => {
      counts.isOperatedAs++;
      return HttpResponse.json(false);
    }),
  );
  return counts;
}

describe("fetchCurrentUser", () => {
  test("reuses the user that useWhoAmI has already loaded", async () => {
    const counts = countRequests();
    render(<Consumer />);
    expect(await screen.findByText("Test User (user1a)")).toBeInTheDocument();

    const currentUser = await getRootStore().peopleStore.fetchCurrentUser();

    expect(currentUser?.username).toBe("user1a");
    expect(currentUser?.isOperated).toBe(false);
    expect(counts).toEqual({ whoami: 1, isOperatedAs: 1 });
  });

  test("shares its request with a useWhoAmI mounted afterwards", async () => {
    const counts = countRequests();

    const currentUser = await getRootStore().peopleStore.fetchCurrentUser();
    render(<Consumer />);

    expect(currentUser?.username).toBe("user1a");
    expect(await screen.findByText("Test User (user1a)")).toBeInTheDocument();
    expect(counts).toEqual({ whoami: 1, isOperatedAs: 1 });
  });
});
