import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, test, vi } from "vitest";
import type { IntegrationStates } from "@/eln/apps/useIntegrationsEndpoint";
import { Optional } from "@/util/optional";
import { renderWithIntegrations } from "../../__tests__/integrationsQueryClient";
import Egnyte from "../Egnyte";
import "@/__tests__/__mocks__/matchMedia";

const mockUpdate = vi.fn();
vi.mock("@/eln/apps/useIntegrationsEndpoint", () => ({
  useIntegrationsEndpoint: () => ({ update: mockUpdate }),
  fetchAllIntegrations: vi.fn(),
}));

const egnyte = (domain: string): IntegrationStates["EGNYTE"] => ({
  mode: "DISABLED",
  credentials: { EGNYTE_DOMAIN: Optional.present(domain) },
});

describe("Egnyte", () => {
  test("locks the domain while a save is pending, so its response cannot replace later edits", async () => {
    const user = userEvent.setup();
    let finishSave!: () => void;
    mockUpdate.mockReset().mockReturnValue(
      new Promise((resolve) => {
        finishSave = () => resolve(egnyte("https://first.egnyte.com"));
      }),
    );
    renderWithIntegrations(<Egnyte />, { EGNYTE: egnyte("") });
    await user.click(screen.getByRole("button", { name: "apps:integrations.egnyte.name" }));
    const domain = screen.getByRole("textbox", { name: "apps:integrations.egnyte.fields.domainUrl" });

    await user.type(domain, "https://first.egnyte.com");
    await user.click(screen.getByRole("button", { name: "common:actions.save" }));

    await waitFor(() => expect(domain).toBeDisabled());
    expect(screen.getByRole("button", { name: "common:actions.save" })).toBeDisabled();
    finishSave();
    await waitFor(() => expect(domain).not.toBeDisabled());
    expect(domain).toHaveValue("https://first.egnyte.com");
  });
});
