import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { HttpResponse, http } from "msw/http";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { server } from "@/__tests__/mswServer";
import { deploymentPropertyQueryClient } from "@/hooks/api/deploymentPropertyQueryClient";
import UserSelect from "../UserSelect";

const USERS_URL = "/workspace/ajax/getViewablePublicUserInfoList";
const alice = { username: "alice", firstName: "Alice", lastName: "Adams" };
const bob = { username: "bob", firstName: "Bob", lastName: "Brown" };

let requestCount = 0;

function serveUsers(firstStatus = 200) {
  server.use(
    http.get(USERS_URL, () => {
      requestCount++;
      if (requestCount === 1 && firstStatus !== 200) {
        return HttpResponse.json({ message: "boom" }, { status: firstStatus });
      }
      return HttpResponse.json({ data: [alice, bob] });
    }),
  );
}

function serveAda() {
  server.use(
    http.get(USERS_URL, () =>
      HttpResponse.json({ data: [{ username: "user3c", firstName: "Ada", lastName: "Lovelace" }] }),
    ),
  );
}

async function expectBothUsersOffered(user: ReturnType<typeof userEvent.setup>, combobox: HTMLElement) {
  await user.click(combobox);
  const listbox = await screen.findByRole("listbox");
  expect(within(listbox).getByRole("option", { name: "Alice Adams - alice" })).toBeInTheDocument();
  expect(within(listbox).getByRole("option", { name: "Bob Brown - bob" })).toBeInTheDocument();
  await user.keyboard("{Escape}");
}

describe("UserSelect", () => {
  beforeEach(() => {
    requestCount = 0;
  });

  it("three selects share one request", async () => {
    serveUsers();
    const user = userEvent.setup();
    render(
      <>
        <UserSelect updateSelected={vi.fn()} />
        <UserSelect updateSelected={vi.fn()} />
        <UserSelect updateSelected={vi.fn()} />
      </>,
    );

    for (const combobox of screen.getAllByRole("combobox")) {
      await expectBothUsersOffered(user, combobox);
    }
    expect(requestCount).toBe(1);
  });

  it("remount within the cache window does not refetch", async () => {
    serveUsers();
    const user = userEvent.setup();
    const { unmount } = render(<UserSelect updateSelected={vi.fn()} />);
    await expectBothUsersOffered(user, screen.getByRole("combobox"));
    unmount();

    render(<UserSelect updateSelected={vi.fn()} />);
    await expectBothUsersOffered(user, screen.getByRole("combobox"));
    expect(requestCount).toBe(1);
  });

  it("failed request is retried on next mount", async () => {
    serveUsers(500);
    const user = userEvent.setup();
    const { unmount } = render(<UserSelect updateSelected={vi.fn()} />);
    await vi.waitFor(() =>
      expect(deploymentPropertyQueryClient.getQueryState(["rspace.viewableUsers"])?.status).toBe("error"),
    );
    unmount();

    render(<UserSelect updateSelected={vi.fn()} />);
    await expectBothUsersOffered(user, screen.getByRole("combobox"));
    expect(requestCount).toBe(2);
  });

  it("preselected usernames are shown and reported once", async () => {
    serveUsers();
    const updateSelected = vi.fn();
    const { rerender } = render(<UserSelect selected="alice<<>>bob" updateSelected={updateSelected} />);

    expect(await screen.findByRole("button", { name: "Alice Adams - alice" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Bob Brown - bob" })).toBeInTheDocument();
    rerender(<UserSelect selected="alice<<>>bob" updateSelected={updateSelected} />);
    expect(updateSelected).toHaveBeenCalledExactlyOnceWith([alice, bob], "username");
  });

  it("a username the viewer cannot see stays selected, shown by its username", async () => {
    serveAda();
    const updateSelected = vi.fn();
    render(<UserSelect selected="nosuchuser" updateSelected={updateSelected} />);

    expect(await screen.findByText("nosuchuser")).toBeVisible();
    expect(updateSelected).toHaveBeenCalledWith([{ username: "nosuchuser" }], "username");
    expect(screen.getByRole("combobox")).toBeVisible();
  });

  it("usernames the viewer can and cannot see are all kept, in order", async () => {
    serveAda();
    const updateSelected = vi.fn();
    render(<UserSelect selected="user3c<<>>nosuchuser" updateSelected={updateSelected} />);

    expect(await screen.findByText("Ada Lovelace - user3c")).toBeVisible();
    expect(screen.getByText("nosuchuser")).toBeVisible();
    expect(updateSelected).toHaveBeenCalledWith(
      [expect.objectContaining({ username: "user3c" }), { username: "nosuchuser" }],
      "username",
    );
  });

  it("a selected owner stays selected when a refetch replaces its option", async () => {
    let aliceLastName = "Adams";
    server.use(http.get(USERS_URL, () => HttpResponse.json({ data: [{ ...alice, lastName: aliceLastName }, bob] })));
    const user = userEvent.setup();
    const updateSelected = vi.fn();
    render(<UserSelect selected="alice" updateSelected={updateSelected} />);
    expect(await screen.findByRole("button", { name: "Alice Adams - alice" })).toBeInTheDocument();

    aliceLastName = "Archer";
    await deploymentPropertyQueryClient.refetchQueries({ queryKey: ["rspace.viewableUsers"] });

    await user.click(screen.getByRole("combobox"));
    const listbox = await screen.findByRole("listbox");
    expect(within(listbox).getByRole("option", { name: "Alice Archer - alice" })).toHaveAttribute(
      "aria-selected",
      "true",
    );
    expect(within(listbox).getByRole("option", { name: "Bob Brown - bob" })).toHaveAttribute("aria-selected", "false");
    expect(updateSelected).toHaveBeenCalledOnce();
  });

  it("a restored owner's chip takes their name once a refetch lists them", async () => {
    const carol = { username: "carol", firstName: "Carol", lastName: "Clark" };
    let users = [alice];
    server.use(http.get(USERS_URL, () => HttpResponse.json({ data: users })));
    const updateSelected = vi.fn();
    render(<UserSelect selected="carol" updateSelected={updateSelected} />);
    expect(await screen.findByRole("button", { name: "carol" })).toBeInTheDocument();

    users = [alice, carol];
    await deploymentPropertyQueryClient.refetchQueries({ queryKey: ["rspace.viewableUsers"] });

    expect(await screen.findByRole("button", { name: "Carol Clark - carol" })).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "carol" })).not.toBeInTheDocument();
    expect(updateSelected).toHaveBeenCalledExactlyOnceWith([{ username: "carol" }], "username");
  });
});
