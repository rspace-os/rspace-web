import { act, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { HttpResponse, http } from "msw/http";
import React from "react";
import { describe, expect, test } from "vitest";
import { server } from "@/__tests__/mswServer";
import MyLabGroupsDialog from "../MyLabGroupsDialog";

describe("MyLabGroupsDialog", () => {
  test("Add stays disabled until the add request finishes, so it cannot be sent twice", async () => {
    let finishRequest = () => {};
    server.use(
      http.get("/groups/ajax/invitableUsers/1", () =>
        HttpResponse.json({ data: [{ username: "alice", fullName: "Alice Smith" }] }),
      ),
      http.post(
        "/groups/admin/addUser",
        () =>
          new Promise<Response>((resolve) => {
            finishRequest = () => resolve(HttpResponse.text("Users added"));
          }),
      ),
    );
    const user = userEvent.setup();
    const dialog = React.createRef<MyLabGroupsDialog>();
    const sysadminProps = { role: "admin", groupId: 1, groupUniqueId: "g1", groupType: "LAB_GROUP" };
    render(<MyLabGroupsDialog ref={dialog} {...sysadminProps} />);
    act(() => dialog.current?.openDialog());

    await user.click(await screen.findByText(/Alice Smith/));
    // The arrow buttons that move users between the lists have no accessible name; the first one
    // moves the selected users to the chosen list.
    await user.click(screen.getAllByRole("button", { name: "" })[0]);
    const add = screen.getByRole("button", { name: /actions\.add/ });
    await user.click(add);

    expect(add).toBeDisabled();
    finishRequest();
    expect(await screen.findByText("Users added")).toBeVisible();
  });
});
