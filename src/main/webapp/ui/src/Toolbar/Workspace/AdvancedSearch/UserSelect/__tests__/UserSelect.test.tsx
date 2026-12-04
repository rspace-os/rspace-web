import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { HttpResponse, http } from "msw/http";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { server } from "@/__tests__/mswServer";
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
    await vi.waitFor(() => expect(requestCount).toBe(1));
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
});
