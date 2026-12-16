import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, waitFor } from "@testing-library/react";
import { HttpResponse, http } from "msw";
import { describe, expect, it } from "vitest";
import "@/__tests__/__mocks__/matchMedia";
import { server } from "@/__tests__/mswServer";
import { deploymentPropertyQueryClient, deploymentPropertyQueryKeys } from "@/hooks/api/deploymentPropertyQueryClient";
import ChemCard from "../ChemCard";

const bondStrengthsButton = { name: "workspace:tinymce.bondStrengths.action" };
const BOND_STRENGTHS_PROPERTY = "chemistry.bondStrengths.enabled";

function renderCard({ bondStrengthsEnabled }: { bondStrengthsEnabled: boolean }) {
  server.use(
    http.get("/chemical/ajax/getInfo", () =>
      HttpResponse.json({ data: { reactants: [], products: [], molecules: [{ name: "toluene", formula: "C7H8" }] } }),
    ),
    http.get("/deploymentproperties/ajax/property", ({ request }) =>
      new URL(request.url).searchParams.get("name") === BOND_STRENGTHS_PROPERTY
        ? HttpResponse.json(bondStrengthsEnabled)
        : HttpResponse.json(null, { status: 404 }),
    ),
  );
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  render(
    <QueryClientProvider client={queryClient}>
      <ChemCard item={{ id: "42" }} />
    </QueryClientProvider>,
  );
}

describe("ChemCard bond strengths action", () => {
  it("offers to calculate bond strengths when the deployment property is on", async () => {
    renderCard({ bondStrengthsEnabled: true });

    expect(await screen.findByRole("button", bondStrengthsButton)).toBeVisible();
  });

  it("does not offer bond strengths when the deployment property is off", async () => {
    renderCard({ bondStrengthsEnabled: false });

    expect(await screen.findByText("toluene")).toBeVisible();
    await waitFor(() => {
      expect(
        deploymentPropertyQueryClient.getQueryState(deploymentPropertyQueryKeys.property(BOND_STRENGTHS_PROPERTY))
          ?.status,
      ).toBe("success");
    });
    expect(screen.queryByRole("button", bondStrengthsButton)).not.toBeInTheDocument();
  });
});
