import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { HttpResponse, http } from "msw";
import type { ReactNode } from "react";
import { describe, expect, it } from "vitest";
import { expectAccessible } from "@/__tests__/accessibility";
import { server } from "@/__tests__/mswServer";
import type { ResourceAccessAssignmentDocument } from "@/modules/common/api/v2/generated/models/resourceAccessAssignmentDocument";
import type { ResourceAccessDocument } from "@/modules/common/api/v2/generated/models/resourceAccessDocument";
import type { ResourceAccessAdapter } from "../domain";
import { ResourceAccessEditor } from "../ResourceAccessEditor";
import { accessMutationOptions, accessResource } from "./fixtures/accessResource";

const adapter: ResourceAccessAdapter = {
  ownerRole: "STEWARD",
  defaultRole: "CONTRIBUTOR",
  allUsersRole: "READER",
  allUsersLabel: "All people",
  leaveLabel: "Leave collection",
  roles: [
    { key: "STEWARD", label: "Steward", allowedGranteeKinds: ["USER", "GROUP"] },
    {
      key: "CONTRIBUTOR",
      label: "Contributor",
      allowedGranteeKinds: ["USER", "GROUP"],
    },
    { key: "READER", label: "Reader", allowedGranteeKinds: ["USER", "GROUP", "AUDIENCE"] },
  ],
};

const owner = {
  grantee: {
    kind: "USER" as const,
    id: 11,
    key: "user:11",
    name: "Ada Owner",
    detail: "ada",
    available: true,
    effectiveRole: "STEWARD",
    roleSources: [],
  },
  role: "STEWARD",
};

const second = {
  grantee: {
    kind: "USER" as const,
    id: 12,
    key: "user:12",
    name: "Bob Steward",
    detail: "bob",
    available: true,
    effectiveRole: "STEWARD",
    roleSources: [],
  },
  role: "STEWARD",
};

function document(
  version = 3,
  assignments: ResourceAccessAssignmentDocument[] = [owner],
  callerKey = "user:11",
  inherited = false,
): ResourceAccessDocument {
  return {
    scheme: "test-collection",
    version,
    assignments,
    inherited,
    caller: {
      effectiveRole: "STEWARD",
      roleSources: [],
      granteeKey: callerKey,
      capabilities: { canManageAssignments: true, canManageOwners: true, canLeave: false },
    },
  };
}

function wrapper() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } });
  return ({ children }: { children: ReactNode }) => (
    <QueryClientProvider client={client}>{children}</QueryClientProvider>
  );
}

function editor() {
  return render(
    <ResourceAccessEditor
      resource={accessResource}
      mutationOptions={accessMutationOptions}
      resourceId={9}
      adapter={adapter}
    />,
    {
      wrapper: wrapper(),
    },
  );
}

/** The editor with a query client the test can refetch through. */
function editorWithClient() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } });
  render(
    <QueryClientProvider client={client}>
      <ResourceAccessEditor
        resource={accessResource}
        mutationOptions={accessMutationOptions}
        resourceId={9}
        adapter={adapter}
      />
    </QueryClientProvider>,
  );
  return client;
}

const reader = {
  grantee: { ...second.grantee, id: 13, key: "user:13", name: "Cy Reader", effectiveRole: "READER" },
  role: "READER",
};

/**
 * The table and the narrow-screen card list both mount; only CSS hides one, and jsdom does not
 * evaluate the container query. Scoping to the table keeps every query unambiguous.
 */
function table() {
  return within(screen.getByRole("table"));
}

function row(name: string) {
  return within(table().getByText(name).closest("tr") as HTMLElement);
}

describe("ResourceAccessEditor", () => {
  it("uses name initials when an assignment includes a parenthesized username", async () => {
    server.use(
      http.get("/api/v2/test-resources/9/access", () =>
        HttpResponse.json(
          document(3, [{ ...owner, grantee: { ...owner.grantee, name: "Maria van den Heuvel (maria)" } }]),
        ),
      ),
    );
    editor();

    await screen.findByRole("table");

    expect(row("Maria van den Heuvel (maria)").getByText("MH")).toBeInTheDocument();
  });

  it("announces loading without exposing assignment controls before access resolves", async () => {
    const response = Promise.withResolvers<Response>();
    server.use(http.get("/api/v2/test-resources/9/access", () => response.promise));
    const { container } = editor();
    try {
      expect(await screen.findByRole("status")).toHaveTextContent("common:resourceAccess.loading");
      expect(screen.getByRole("status")).toHaveClass("sr-only");
      expect(screen.queryByRole("button")).not.toBeInTheDocument();
      expect(screen.queryByText("Ada Owner")).not.toBeInTheDocument();
      await expectAccessible(container);
    } finally {
      response.resolve(new HttpResponse(null, { status: 403 }));
    }
    expect(await screen.findByRole("alert")).toHaveTextContent("common:resourceAccess.loadError");
    expect(screen.queryByRole("status")).not.toBeInTheDocument();
  });

  it.each([401, 403, 404])("hides cached assignments after a same-token %i denial", async (status) => {
    const client = new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } });
    const queryKey = accessResource.access.queryKey(9);
    let accessRequests = 0;
    server.use(
      http.get("/api/v2/test-resources/9/access", () => {
        accessRequests += 1;
        if (accessRequests === 1 || accessRequests === 4) return HttpResponse.json(document(3, [owner, second]));
        return new HttpResponse(null, { status: accessRequests === 2 ? status : 503 });
      }),
    );

    render(
      <QueryClientProvider client={client}>
        <ResourceAccessEditor
          resource={accessResource}
          mutationOptions={accessMutationOptions}
          resourceId={9}
          adapter={adapter}
        />
      </QueryClientProvider>,
    );

    await screen.findByRole("table");
    expect(table().getByText("Ada Owner")).toBeVisible();
    await act(async () => {
      await client.refetchQueries({ queryKey, type: "active" });
    });

    expect(accessRequests).toBe(2);
    expect(await screen.findByRole("alert")).toHaveTextContent("common:resourceAccess.loadError");
    expect(screen.queryByRole("table")).not.toBeInTheDocument();
    expect(screen.queryByText("Ada Owner")).not.toBeInTheDocument();

    await act(async () => {
      await client.refetchQueries({ queryKey, type: "active" });
    });
    expect(accessRequests).toBe(3);
    expect(screen.getByRole("alert")).toHaveTextContent("common:resourceAccess.loadError");
    expect(screen.queryByRole("table")).not.toBeInTheDocument();
    expect(screen.queryByText("Ada Owner")).not.toBeInTheDocument();

    await act(async () => {
      await client.refetchQueries({ queryKey, type: "active" });
    });
    expect(accessRequests).toBe(4);
    expect(await screen.findByRole("table")).toBeInTheDocument();
    expect(table().getByText("Ada Owner")).toBeVisible();
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });

  it("renders assignments without any mutation controls in read-only mode", async () => {
    let directoryRequests = 0;
    let mutationRequests = 0;
    server.use(
      http.get("/api/v2/test-resources/9/access", () => HttpResponse.json(document(3, [owner, second]))),
      http.get("/api/v2/test-resources/9/access/grantees", () => {
        directoryRequests += 1;
        return HttpResponse.json({ docs: [] });
      }),
      http.put("/api/v2/test-resources/9/access", () => {
        mutationRequests += 1;
        return HttpResponse.json(document());
      }),
      http.delete("/api/v2/test-resources/9/access/me", () => {
        mutationRequests += 1;
        return new HttpResponse(null, { status: 204 });
      }),
    );

    const { baseElement } = render(
      <ResourceAccessEditor
        resource={accessResource}
        mutationOptions={accessMutationOptions}
        resourceId={9}
        adapter={adapter}
        readOnly
      />,
      { wrapper: wrapper() },
    );

    await screen.findByRole("table");
    expect(table().getByText("Ada Owner")).toBeVisible();
    expect(table().getAllByText("Steward").length).toBeGreaterThan(0);
    expect(screen.queryByLabelText("common:resourceAccess.addUserOrGroup")).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "common:resourceAccess.roleFor" })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "common:resourceAccess.saveChanges" })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "common:resourceAccess.leaveSelf" })).not.toBeInTheDocument();
    expect(directoryRequests).toBe(0);
    expect(mutationRequests).toBe(0);
    await expectAccessible(baseElement);
  });

  it("renders inherited access as read-only and hides ACL and owner controls", async () => {
    let mutationRequests = 0;
    server.use(
      http.get("/api/v2/test-resources/9/access", () =>
        HttpResponse.json(document(3, [owner, second], "user:11", true)),
      ),
      http.get("/api/v2/test-resources/9/access/grantees", () => {
        mutationRequests += 1;
        return HttpResponse.json({ docs: [] });
      }),
      http.put("/api/v2/test-resources/9/access", () => {
        mutationRequests += 1;
        return HttpResponse.json(document());
      }),
      http.delete("/api/v2/test-resources/9/access/me", () => {
        mutationRequests += 1;
        return new HttpResponse(null, { status: 204 });
      }),
    );

    const { baseElement } = render(
      <ResourceAccessEditor
        resource={accessResource}
        mutationOptions={accessMutationOptions}
        resourceId={9}
        adapter={adapter}
        inheritedResource={{ href: "/globalId/IN9", label: "Open Inventory permissions" }}
      />,
      { wrapper: wrapper() },
    );

    await screen.findByRole("table");
    expect(screen.getByText("common:resourceAccess.inherited")).toBeVisible();
    expect(screen.getByRole("link", { name: "Open Inventory permissions" })).toHaveAttribute("href", "/globalId/IN9");
    expect(screen.queryByLabelText("common:resourceAccess.addUserOrGroup")).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "common:resourceAccess.saveChanges" })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "common:resourceAccess.leaveSelf" })).not.toBeInTheDocument();
    expect(screen.queryByText("common:resourceAccess.ownerInvariant")).not.toBeInTheDocument();
    expect(mutationRequests).toBe(0);
    await expectAccessible(baseElement);
  });

  it("stages a picked grantee at the adapter's default role and saves one versioned replacement", async () => {
    let putRequest: Request | undefined;
    server.use(
      http.get("/api/v2/test-resources/9/access", () => HttpResponse.json(document())),
      http.get("/api/v2/test-resources/9/access/grantees", () =>
        HttpResponse.json({
          docs: [
            { kind: "USER" as const, id: 11, key: "user:11", name: "Ada Owner", detail: "ada" },
            { kind: "GROUP" as const, id: 41, key: "group:41", name: "Imaging group", detail: "imaging" },
          ],
        }),
      ),
      http.put("/api/v2/test-resources/9/access", async ({ request }) => {
        putRequest = request;
        return HttpResponse.json(document(4, [owner]));
      }),
    );
    const user = userEvent.setup();
    const { baseElement } = editor();

    const search = await screen.findByLabelText("common:resourceAccess.addUserOrGroup");

    await user.type(search, "im");
    const imagingGroup = await screen.findByRole("option", {
      name: "Imaging groupcommon:resourceAccess.kind.groupimaging",
    });
    expect(screen.queryByRole("option", { name: /Ada Owner/ })).not.toBeInTheDocument();
    await user.click(imagingGroup);

    expect(row("Imaging group").getByRole("button", { name: "common:resourceAccess.roleFor" })).toHaveTextContent(
      "Contributor",
    );
    await user.click(screen.getByRole("button", { name: "common:resourceAccess.saveChanges" }));

    await waitFor(() => expect(putRequest).toBeDefined());
    expect(putRequest?.headers.get("If-Match")).toBe('"3"');
    await expect(putRequest?.json()).resolves.toEqual({
      assignments: [
        { granteeKey: "user:11", role: "STEWARD" },
        { granteeKey: "group:41", role: "CONTRIBUTOR" },
      ],
    });
    await expectAccessible(baseElement);
  });

  it("keeps a row staged for removal visible until it is saved, and can restore it", async () => {
    server.use(
      http.get("/api/v2/test-resources/9/access", () => HttpResponse.json(document(3, [owner, second]))),
      http.get("/api/v2/test-resources/9/access/grantees", () => HttpResponse.json({ docs: [] })),
    );
    const user = userEvent.setup();
    editor();
    await screen.findByRole("table");

    await user.click(row("Bob Steward").getByRole("button", { name: "common:resourceAccess.removeNamed" }));

    expect(table().getByText("Bob Steward")).toBeInTheDocument();
    expect(row("Bob Steward").getByText("common:resourceAccess.staged.removed")).toBeInTheDocument();
    const restore = row("Bob Steward").getByRole("button", { name: "common:resourceAccess.restoreNamed" });

    await user.click(restore);
    expect(row("Bob Steward").queryByText("common:resourceAccess.staged.removed")).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "common:resourceAccess.saveChanges" })).toBeDisabled();
  });

  it("blocks removing the last owner but keeps the reason reachable", async () => {
    server.use(
      http.get("/api/v2/test-resources/9/access", () => HttpResponse.json(document())),
      http.get("/api/v2/test-resources/9/access/grantees", () => HttpResponse.json({ docs: [] })),
    );
    editor();
    await screen.findByRole("table");

    // Leave, not Remove: this is the caller's own row.
    const action = row("Ada Owner").getByRole("button", { name: "common:resourceAccess.leaveSelf" });
    expect(action).toHaveAttribute("aria-disabled", "true");
    // aria-disabled, not disabled, so it stays focusable and its reason is announced.
    expect(action).not.toBeDisabled();
    const describedBy = action.getAttribute("aria-describedby");
    expect(describedBy).not.toBeNull();
    expect(action.ownerDocument.getElementById(describedBy ?? "")).toHaveTextContent("common:resourceAccess.lastOwner");
  });

  it("labels Owner rows for a caller who may manage assignments but not Owners", async () => {
    server.use(
      http.get("/api/v2/test-resources/9/access", () => {
        const managerOnly = document(3, [owner, second], "user:12");
        managerOnly.caller.capabilities.canManageOwners = false;
        return HttpResponse.json(managerOnly);
      }),
    );
    editor();
    await screen.findByRole("table");

    // The menu offers only assignable roles, but the locked Owner row still names its role.
    expect(table().getByText("Ada Owner").closest("tr")).toMatchTextContent("Steward");
    expect(table().queryByText("common:resourceAccess.unknownRole")).not.toBeInTheDocument();
  });

  it("freezes the draft while a retried conflict refresh loads", async () => {
    let getCount = 0;
    let finishRetry: (() => void) | undefined;
    const retryGate = new Promise<void>((resolve) => {
      finishRetry = resolve;
    });
    server.use(
      http.get("/api/v2/test-resources/9/access", async () => {
        getCount += 1;
        if (getCount === 2) return new HttpResponse(null, { status: 500 });
        if (getCount > 2) await retryGate;
        return HttpResponse.json(document(getCount > 2 ? 4 : 3, [owner, second]));
      }),
      http.put("/api/v2/test-resources/9/access", () => new HttpResponse(null, { status: 412 })),
    );
    const user = userEvent.setup();
    editor();
    await screen.findByRole("table");
    await user.click(row("Bob Steward").getByRole("button", { name: "common:resourceAccess.removeNamed" }));
    await user.click(screen.getByRole("button", { name: "common:resourceAccess.saveChanges" }));

    await user.click(await screen.findByRole("button", { name: "common:resourceAccess.retryLatest" }));
    await screen.findByText("common:resourceAccess.refreshingLatest");
    // Edits or a Cancel here would be overwritten by the merge of the draft captured when the retry started.
    expect(row("Bob Steward").getByRole("button", { name: "common:resourceAccess.restoreNamed" })).toBeDisabled();
    expect(screen.getByRole("button", { name: "common:actions.cancel" })).toBeDisabled();

    finishRetry?.();
    await screen.findByText("common:resourceAccess.conflictMerged");
    expect(row("Bob Steward").getByRole("button", { name: "common:resourceAccess.restoreNamed" })).toBeEnabled();
    expect(screen.getByRole("button", { name: "common:actions.cancel" })).toBeEnabled();
  });

  it("lets a caller who may only leave do so, without needing manage rights", async () => {
    let leaveRequest: Request | undefined;
    let left = false;
    // A different person owns it; the caller only holds a contributor row of their own.
    const otherOwner = {
      grantee: {
        kind: "USER" as const,
        id: 99,
        key: "user:99",
        name: "Cleo Owner",
        detail: "cleo",
        available: true,
        effectiveRole: "STEWARD",
        roleSources: [],
      },
      role: "STEWARD",
    };
    const contributorSelf = {
      grantee: {
        kind: "USER" as const,
        id: 11,
        key: "user:11",
        name: "Ada Contributor",
        detail: "ada",
        available: true,
        effectiveRole: "CONTRIBUTOR",
        roleSources: [],
      },
      role: "CONTRIBUTOR",
    };
    server.use(
      http.get("/api/v2/test-resources/9/access", () =>
        HttpResponse.json({
          scheme: "test-collection",
          version: 3,
          assignments: [otherOwner, contributorSelf],
          inherited: false,
          caller: {
            effectiveRole: "CONTRIBUTOR",
            roleSources: [],
            granteeKey: "user:11",
            // May leave, may not administer: the two capabilities are independent.
            capabilities: { canManageAssignments: false, canManageOwners: false, canLeave: true },
          },
        }),
      ),
      http.delete("/api/v2/test-resources/9/access/me", ({ request }) => {
        leaveRequest = request;
        return new HttpResponse(null, { status: 204 });
      }),
    );
    const user = userEvent.setup();
    render(
      <ResourceAccessEditor
        resource={accessResource}
        mutationOptions={accessMutationOptions}
        resourceId={9}
        adapter={adapter}
        onLeave={() => {
          left = true;
        }}
      />,
      { wrapper: wrapper() },
    );
    await screen.findByRole("table");

    const leaveAction = row("Ada Contributor").getByRole("button", { name: "common:resourceAccess.leaveSelf" });
    expect(leaveAction).not.toHaveAttribute("aria-disabled");
    await user.click(leaveAction);

    // Leaving is immediate rather than staged, so it is confirmed first.
    const dialog = await screen.findByRole("alertdialog");
    await user.click(within(dialog).getByRole("button", { name: "Leave collection" }));

    await waitFor(() => expect(leaveRequest).toBeDefined());
    expect(leaveRequest?.method).toBe("DELETE");
    await waitFor(() => expect(left).toBe(true));
  });

  it("pins a dirty draft to its base across refetches, including after conflict recovery", async () => {
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    const remote = { grantee: { ...second.grantee, id: 13, key: "user:13", name: "Remote reader" }, role: "READER" };
    let current = document(3, [owner, second]);
    const requests: Request[] = [];
    server.use(
      http.get("/api/v2/test-resources/9/access", () => HttpResponse.json(current)),
      http.put("/api/v2/test-resources/9/access", ({ request }) => {
        requests.push(request.clone());
        return new HttpResponse(null, { status: 412 });
      }),
    );
    render(
      <QueryClientProvider client={client}>
        <ResourceAccessEditor
          resource={accessResource}
          mutationOptions={accessMutationOptions}
          resourceId={9}
          adapter={adapter}
        />
      </QueryClientProvider>,
    );
    const user = userEvent.setup();
    await screen.findByRole("table");
    await user.click(row("Bob Steward").getByRole("button", { name: "common:resourceAccess.removeNamed" }));
    current = document(4, [owner, second, remote]);
    await act(() => client.refetchQueries({ queryKey: accessResource.access.queryKey(9) }));
    expect(row("Bob Steward").getByText("common:resourceAccess.staged.removed")).toBeInTheDocument();
    const save = screen.getByRole("button", { name: "common:resourceAccess.saveChanges" });
    await user.click(save);
    await screen.findByText("common:resourceAccess.conflictMerged");
    expect(requests[0].headers.get("If-Match")).toBe('"3"');
    expect(table().getByText("Remote reader")).toBeInTheDocument();

    current = document(5, [owner, second, { ...remote, role: "CONTRIBUTOR" }]);
    await act(() => client.refetchQueries({ queryKey: accessResource.access.queryKey(9) }));
    await user.click(save);
    await waitFor(() => expect(requests).toHaveLength(2));
    expect(requests[1].headers.get("If-Match")).toBe('"4"');
    await expect(requests[1].json()).resolves.toEqual({
      assignments: [
        { granteeKey: "user:11", role: "STEWARD" },
        { granteeKey: "user:13", role: "READER" },
      ],
    });
    await waitFor(() =>
      expect(row("Remote reader").getByRole("button", { name: "common:resourceAccess.roleFor" })).toHaveTextContent(
        "Contributor",
      ),
    );
    await user.click(screen.getByRole("button", { name: "common:actions.cancel" }));
    expect(row("Bob Steward").queryByText("common:resourceAccess.staged.removed")).not.toBeInTheDocument();
    expect(save).toBeDisabled();
  });

  it("three-way merges a stale draft and requires resolution for a divergent assignment", async () => {
    let getCount = 0;
    let putCount = 0;
    let replacement: Request | undefined;
    let finishRefresh: (() => void) | undefined;
    const refreshGate = new Promise<void>((resolve) => {
      finishRefresh = resolve;
    });
    server.use(
      http.get("/api/v2/test-resources/9/access", async () => {
        getCount += 1;
        if (getCount > 1) await refreshGate;
        return HttpResponse.json(
          getCount === 1
            ? document(3)
            : document(4, [
                owner,
                {
                  grantee: {
                    kind: "GROUP" as const,
                    id: 41,
                    key: "group:41",
                    name: "Imaging group",
                    detail: "imaging",
                    available: true,
                    effectiveRole: "READER",
                    roleSources: [],
                  },
                  role: "READER",
                },
              ]),
        );
      }),
      http.get("/api/v2/test-resources/9/access/grantees", () =>
        HttpResponse.json({
          docs: [{ kind: "GROUP" as const, id: 41, key: "group:41", name: "Imaging group", detail: "imaging" }],
        }),
      ),
      http.put("/api/v2/test-resources/9/access", ({ request }) => {
        putCount += 1;
        if (putCount === 1) return new HttpResponse(null, { status: 412 });
        replacement = request;
        return HttpResponse.json(document(5));
      }),
    );
    const user = userEvent.setup();
    editor();

    await screen.findByRole("table");
    await user.type(screen.getByLabelText("common:resourceAccess.addUserOrGroup"), "im");
    await user.click(
      await screen.findByRole("option", { name: "Imaging groupcommon:resourceAccess.kind.groupimaging" }),
    );
    await user.click(screen.getByRole("button", { name: "common:resourceAccess.saveChanges" }));

    expect(await screen.findByText("common:resourceAccess.conflictTitle")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "common:resourceAccess.saveChanges" })).toBeDisabled();

    finishRefresh?.();
    await user.click(await screen.findByRole("button", { name: "common:resourceAccess.keepMine" }));
    const saveButton = screen.getByRole("button", { name: "common:resourceAccess.saveChanges" });
    expect(saveButton).toBeEnabled();
    await user.click(saveButton);

    await waitFor(() => expect(replacement).toBeDefined());
    expect(replacement?.headers.get("If-Match")).toBe('"4"');
    await expect(replacement?.json()).resolves.toEqual({
      assignments: [
        { granteeKey: "user:11", role: "STEWARD" },
        { granteeKey: "group:41", role: "CONTRIBUTOR" },
      ],
    });
  });

  it("is not dirty after a role is changed and changed back", async () => {
    server.use(
      http.get("/api/v2/test-resources/9/access", () => HttpResponse.json(document(3, [owner, second]))),
      http.get("/api/v2/test-resources/9/access/grantees", () => HttpResponse.json({ docs: [] })),
    );
    const user = userEvent.setup();
    editor();
    await screen.findByRole("table");
    const save = screen.getByRole("button", { name: "common:resourceAccess.saveChanges" });

    await user.click(row("Bob Steward").getByRole("button", { name: "common:resourceAccess.roleFor" }));
    await user.click(await screen.findByRole("menuitem", { name: "Contributor" }));
    expect(save).toBeEnabled();
    await user.click(row("Bob Steward").getByRole("button", { name: "common:resourceAccess.roleFor" }));
    await user.click(await screen.findByRole("menuitem", { name: "Steward" }));

    expect(save).toBeDisabled();
  });

  it("is not dirty after a saved row that is not last is removed and restored", async () => {
    server.use(
      http.get("/api/v2/test-resources/9/access", () => HttpResponse.json(document(3, [owner, second, reader]))),
      http.get("/api/v2/test-resources/9/access/grantees", () => HttpResponse.json({ docs: [] })),
    );
    const user = userEvent.setup();
    editor();
    await screen.findByRole("table");
    const save = screen.getByRole("button", { name: "common:resourceAccess.saveChanges" });

    await user.click(row("Bob Steward").getByRole("button", { name: "common:resourceAccess.removeNamed" }));
    expect(save).toBeEnabled();
    await user.click(row("Bob Steward").getByRole("button", { name: "common:resourceAccess.restoreNamed" }));

    expect(save).toBeDisabled();
  });

  it("follows a refetch after an undo, so the next save starts from the latest document", async () => {
    let current = document(3, [owner, second]);
    let replacement: Request | undefined;
    server.use(
      http.get("/api/v2/test-resources/9/access", () => HttpResponse.json(current)),
      http.get("/api/v2/test-resources/9/access/grantees", () => HttpResponse.json({ docs: [] })),
      http.put("/api/v2/test-resources/9/access", ({ request }) => {
        replacement = request;
        return HttpResponse.json(document(5, [owner, second]));
      }),
    );
    const user = userEvent.setup();
    const client = editorWithClient();
    await screen.findByRole("table");

    await user.click(row("Bob Steward").getByRole("button", { name: "common:resourceAccess.removeNamed" }));
    current = document(4, [owner, second, reader]);
    await act(() => client.refetchQueries({ queryKey: accessResource.access.queryKey(9) }));
    expect(table().queryByText("Cy Reader")).not.toBeInTheDocument();
    await user.click(row("Bob Steward").getByRole("button", { name: "common:resourceAccess.restoreNamed" }));
    expect(await table().findByText("Cy Reader")).toBeInTheDocument();

    await user.click(row("Cy Reader").getByRole("button", { name: "common:resourceAccess.removeNamed" }));
    await user.click(screen.getByRole("button", { name: "common:resourceAccess.saveChanges" }));

    await waitFor(() => expect(replacement).toBeDefined());
    expect(replacement?.headers.get("If-Match")).toBe('"4"');
    await expect(replacement?.json()).resolves.toEqual({
      assignments: [
        { granteeKey: "user:11", role: "STEWARD" },
        { granteeKey: "user:12", role: "STEWARD" },
      ],
    });
  });

  it("is clean after a conflict whose merge equals the latest document", async () => {
    let current = document(3, [owner, second]);
    server.use(
      http.get("/api/v2/test-resources/9/access", () => HttpResponse.json(current)),
      http.get("/api/v2/test-resources/9/access/grantees", () => HttpResponse.json({ docs: [] })),
      http.put("/api/v2/test-resources/9/access", () => new HttpResponse(null, { status: 412 })),
    );
    const user = userEvent.setup();
    editor();
    await screen.findByRole("table");

    await user.click(row("Bob Steward").getByRole("button", { name: "common:resourceAccess.removeNamed" }));
    current = document(4, [owner]);
    await user.click(screen.getByRole("button", { name: "common:resourceAccess.saveChanges" }));

    await screen.findByText("common:resourceAccess.conflictMerged");
    expect(table().queryByText("Bob Steward")).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "common:resourceAccess.saveChanges" })).toBeDisabled();
  });
});
