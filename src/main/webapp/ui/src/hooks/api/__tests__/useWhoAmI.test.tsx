import "@/__tests__/__mocks__/useOauthToken";
import { act, render, screen, waitFor } from "@testing-library/react";
import { HttpResponse, http } from "msw";
import React from "react";
import { afterEach, describe, expect, test } from "vitest";
import { server } from "@/__tests__/mswServer";
import type { Person } from "@/stores/definitions/Person";
import type { Fetched } from "@/util/fetchingData";
import { deploymentPropertyQueryClient } from "../deploymentPropertyQueryClient";
import useWhoAmI from "../useWhoAmI";
import { resetWhoAmIInvalidationForTests, whoAmIQueryKey } from "../whoAmIQuery";

afterEach(() => {
  resetWhoAmIInvalidationForTests();
});

function Consumer({ label = "user" }: { label?: string }) {
  const user = useWhoAmI();
  return (
    <>
      <output aria-label={label}>
        {user.tag === "success" ? user.value.label : user.tag === "error" ? user.error : ""}
      </output>
      <output aria-label={`${label} email`}>{user.tag === "success" ? user.value.email : ""}</output>
    </>
  );
}

function attrs({ firstName = "Test", email = "user1a@example.com" } = {}) {
  return {
    id: 1,
    username: "user1a",
    firstName,
    lastName: "User",
    email,
    hasPiRole: false,
    hasSysAdminRole: false,
    workbenchId: 1,
  };
}

function countRequests(respond: () => Response) {
  const counter = { count: 0 };
  server.use(
    http.get("/api/v1/userDetails/whoami", () => {
      counter.count++;
      return respond();
    }),
  );
  return counter;
}

describe("useWhoAmI", () => {
  test("two components in separate roots share one whoami request", async () => {
    const requests = countRequests(() => HttpResponse.json(attrs()));

    render(<Consumer label="first" />);
    render(<Consumer label="second" />);

    await waitFor(() => {
      expect(screen.getByRole("status", { name: "first" })).toHaveTextContent("Test User (user1a)");
      expect(screen.getByRole("status", { name: "second" })).toHaveTextContent("Test User (user1a)");
    });
    expect(requests.count).toBe(1);
  });

  test("a remounted component does not refetch", async () => {
    const requests = countRequests(() => HttpResponse.json(attrs()));

    const { unmount } = render(<Consumer />);
    expect(await screen.findByText("Test User (user1a)")).toBeInTheDocument();
    unmount();

    render(<Consumer />);
    expect(await screen.findByText("Test User (user1a)")).toBeInTheDocument();
    expect(requests.count).toBe(1);
  });

  test("returns an error and retries on the next mount after a failure", async () => {
    let fail = true;
    const requests = countRequests(() => (fail ? new HttpResponse(null, { status: 500 }) : HttpResponse.json(attrs())));

    const { unmount } = render(<Consumer />);
    expect(await screen.findByText("Request failed with status code 500")).toBeInTheDocument();
    unmount();

    fail = false;
    render(<Consumer />);
    expect(await screen.findByText("Test User (user1a)")).toBeInTheDocument();
    expect(requests.count).toBe(2);
  });

  test("returns the same result object across an unrelated rerender", async () => {
    countRequests(() => HttpResponse.json(attrs()));
    const results: Array<Fetched<Person>> = [];
    let rerenderParent: () => void = () => {};
    function Recorder() {
      results.push(useWhoAmI());
      return null;
    }
    function Parent() {
      const [, setCount] = React.useState(0);
      rerenderParent = () => setCount((c) => c + 1);
      return (
        <>
          <Recorder />
          <Consumer />
        </>
      );
    }

    render(<Parent />);
    expect(await screen.findByText("Test User (user1a)")).toBeInTheDocument();
    const loaded = results.at(-1);
    act(() => rerenderParent());

    expect(results.at(-1)?.tag).toBe("success");
    expect(Object.is(results.at(-1), loaded)).toBe(true);
  });

  test("a rename event refreshes the user for current and later mounts", async () => {
    let firstName = "Test";
    const requests = countRequests(() => HttpResponse.json(attrs({ firstName })));

    const { unmount } = render(<Consumer />);
    expect(await screen.findByText("Test User (user1a)")).toBeInTheDocument();
    expect(requests.count).toBe(1);

    firstName = "Renamed";
    act(() => {
      window.dispatchEvent(new CustomEvent("USER_RENAME", { detail: { fullName: "Renamed User" } }));
    });
    expect(await screen.findByText("Renamed User (user1a)")).toBeInTheDocument();
    expect(requests.count).toBe(2);
    unmount();

    render(<Consumer />);
    expect(await screen.findByText("Renamed User (user1a)")).toBeInTheDocument();
    expect(requests.count).toBe(2);
  });

  test("an email change awaiting verification rereads the unchanged user", async () => {
    const requests = countRequests(() => HttpResponse.json(attrs()));

    render(<Consumer />);
    expect(await screen.findByText("Test User (user1a)")).toBeInTheDocument();

    act(() => {
      window.dispatchEvent(new CustomEvent("USER_SET_EMAIL", { detail: { email: "new@example.com" } }));
    });
    await waitFor(() => expect(requests.count).toBe(2));
    await waitFor(() => expect(deploymentPropertyQueryClient.isFetching({ queryKey: whoAmIQueryKey })).toBe(0));
    expect(screen.getByRole("status", { name: "user" })).toHaveTextContent("Test User (user1a)");
    expect(screen.getByRole("status", { name: "user email" })).toHaveTextContent("user1a@example.com");
  });

  test("a rename during the first request rereads the user for current and later mounts", async () => {
    let firstName = "Test";
    let releaseFirst: () => void = () => {};
    const firstHeld = new Promise<void>((resolve) => {
      releaseFirst = resolve;
    });
    const requests = { count: 0 };
    server.use(
      http.get("/api/v1/userDetails/whoami", async () => {
        requests.count++;
        const body = attrs({ firstName });
        if (requests.count === 1) await firstHeld;
        return HttpResponse.json(body);
      }),
    );

    const { unmount } = render(<Consumer />);
    await waitFor(() => expect(requests.count).toBe(1));

    firstName = "Renamed";
    act(() => {
      window.dispatchEvent(new CustomEvent("USER_RENAME", { detail: { fullName: "Renamed User" } }));
    });
    releaseFirst();

    expect(await screen.findByText("Renamed User (user1a)")).toBeInTheDocument();
    expect(requests.count).toBe(2);
    unmount();

    render(<Consumer />);
    expect(await screen.findByText("Renamed User (user1a)")).toBeInTheDocument();
    expect(requests.count).toBe(2);
  });

  test("a rename during a first request that fails rereads the user", async () => {
    let releaseFirst: () => void = () => {};
    const firstHeld = new Promise<void>((resolve) => {
      releaseFirst = resolve;
    });
    const requests = { count: 0 };
    server.use(
      http.get("/api/v1/userDetails/whoami", async () => {
        requests.count++;
        if (requests.count === 1) {
          await firstHeld;
          return new HttpResponse(null, { status: 500 });
        }
        return HttpResponse.json(attrs({ firstName: "Renamed" }));
      }),
    );

    render(<Consumer />);
    await waitFor(() => expect(requests.count).toBe(1));

    act(() => {
      window.dispatchEvent(new CustomEvent("USER_RENAME", { detail: { fullName: "Renamed User" } }));
    });
    releaseFirst();

    expect(await screen.findByText("Renamed User (user1a)")).toBeInTheDocument();
    expect(requests.count).toBe(2);
  });

  test("a second rename during a reread makes one more request, not two", async () => {
    let firstName = "Test";
    let releaseSecond: () => void = () => {};
    const secondHeld = new Promise<void>((resolve) => {
      releaseSecond = resolve;
    });
    const requests = { count: 0 };
    server.use(
      http.get("/api/v1/userDetails/whoami", async () => {
        requests.count++;
        const body = attrs({ firstName });
        if (requests.count === 2) await secondHeld;
        return HttpResponse.json(body);
      }),
    );

    render(<Consumer />);
    expect(await screen.findByText("Test User (user1a)")).toBeInTheDocument();

    firstName = "First";
    act(() => {
      window.dispatchEvent(new CustomEvent("USER_RENAME", { detail: { fullName: "First User" } }));
    });
    await waitFor(() => expect(requests.count).toBe(2));
    firstName = "Second";
    act(() => {
      window.dispatchEvent(new CustomEvent("USER_RENAME", { detail: { fullName: "Second User" } }));
    });
    releaseSecond();

    expect(await screen.findByText("Second User (user1a)")).toBeInTheDocument();
    // Gives a cancelled loop time to send its extra request, if one is left running.
    await new Promise((resolve) => setTimeout(resolve, 100));
    expect(requests.count).toBe(3);
  });

  test("a failed reread after a rename keeps the last loaded user", async () => {
    let fail = false;
    const requests = countRequests(() => (fail ? new HttpResponse(null, { status: 500 }) : HttpResponse.json(attrs())));

    render(<Consumer />);
    expect(await screen.findByText("Test User (user1a)")).toBeInTheDocument();

    fail = true;
    act(() => {
      window.dispatchEvent(new CustomEvent("USER_RENAME", { detail: { fullName: "Renamed User" } }));
    });
    await waitFor(() => expect(requests.count).toBe(2));
    await waitFor(() => expect(deploymentPropertyQueryClient.isFetching({ queryKey: whoAmIQueryKey })).toBe(0));
    expect(screen.getByRole("status", { name: "user" })).toHaveTextContent("Test User (user1a)");
  });
});
