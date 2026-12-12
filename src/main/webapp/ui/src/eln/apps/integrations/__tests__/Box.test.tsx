import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, test, vi } from "vitest";
import type { IntegrationStates } from "@/eln/apps/useIntegrationsEndpoint";
import { Optional } from "@/util/optional";
import { renderWithIntegrations } from "../../__tests__/integrationsQueryClient";
import Box from "../Box";
import "@/__tests__/__mocks__/matchMedia";

const mockUpdate = vi.fn();
vi.mock("@/eln/apps/useIntegrationsEndpoint", () => ({
  useIntegrationsEndpoint: () => ({ update: mockUpdate }),
  fetchAllIntegrations: vi.fn(),
}));

const box = (linkType: "LIVE" | "VERSIONED" | "ASK"): IntegrationStates["BOX"] => ({
  mode: "DISABLED",
  credentials: { BOX_LINK_TYPE: Optional.present(linkType), "box.api.enabled": Optional.present(true) },
});

describe("Box", () => {
  test("locks the link type while a save is pending, so its response cannot replace a later choice", async () => {
    const user = userEvent.setup();
    let finishSave!: () => void;
    mockUpdate.mockReset().mockReturnValue(
      new Promise((resolve) => {
        finishSave = () => resolve(box("ASK"));
      }),
    );
    renderWithIntegrations(<Box />, { BOX: box("LIVE") });
    await user.click(screen.getByRole("button", { name: "apps:integrations.box.name" }));

    await user.click(screen.getByRole("radio", { name: /linkType\.ask(?!Description)/ }));
    await user.click(screen.getByRole("button", { name: "common:actions.save" }));

    await waitFor(() => expect(screen.getByRole("radio", { name: /linkType\.live(?!Description)/ })).toBeDisabled());
    for (const radio of screen.getAllByRole("radio")) expect(radio).toBeDisabled();
    expect(screen.getByRole("button", { name: "common:actions.save" })).toBeDisabled();
    finishSave();
    await waitFor(() => expect(screen.getByRole("radio", { name: /linkType\.ask(?!Description)/ })).not.toBeDisabled());
    expect(screen.getByRole("radio", { name: /linkType\.ask(?!Description)/ })).toBeChecked();
  });
});
