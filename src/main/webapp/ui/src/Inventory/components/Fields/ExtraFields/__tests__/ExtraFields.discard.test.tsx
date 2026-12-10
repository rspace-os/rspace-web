import { ThemeProvider } from "@mui/material/styles";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";

import materialTheme from "../../../../../theme";

vi.mock("@/common/InvApiService", () => ({ default: {} }));
// cut the RootStore -> SearchStore -> TemplateModel module cycle, which is not
// exercised by this list-level test
vi.mock("@/stores/stores/getRootStore", () => ({
  default: () => ({
    unitStore: { getUnit: () => ({ label: "ml" }) },
  }),
}));
vi.mock("../../Link/LinkTargetBrowser", () => ({ default: () => null }));
vi.mock("../../Link/ElnRecordPicker", () => ({ default: () => null }));
vi.mock("@/hooks/api/useDeploymentProperty", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/hooks/api/useDeploymentProperty")>()),
  useDeploymentProperty: () => ({ tag: "loading" }),
}));

// SampleModel must load before the model -> RootStore import chain, otherwise
// the TemplateModel/SampleModel module cycle hits an uninitialised
// SAMPLE_FIELDS during module evaluation
import { makeMockSample } from "../../../../../stores/models/__tests__/SampleModel/mocking";
import ExtraFields from "../ExtraFields";

const textField = (id: number | null, name: string) => ({
  id,
  globalId: id === null ? null : `EF${id}`,
  name,
  lastModified: null,
  type: "text" as const,
  content: "",
  parentGlobalId: "SA1",
});

describe("ExtraFields discarding a new field", () => {
  it("removes only the new field when an earlier field is marked for deletion", async () => {
    const sample = makeMockSample({ extraFields: [textField(11, "ProbeA"), textField(12, "ProbeB")] });
    sample.removeExtraField(11, 0);
    sample.addExtraField({ ...textField(null, ""), editing: true, initial: true });
    const user = userEvent.setup();
    render(
      <ThemeProvider theme={materialTheme}>
        <ExtraFields onErrorStateChange={vi.fn()} result={sample} />
      </ThemeProvider>,
    );

    await user.click(screen.getByRole("button", { name: "inventory:fields.extraFields.updateField.cancelLabel" }));

    expect(sample.extraFields.map((ef) => ef.name)).toEqual(["ProbeA", "ProbeB"]);
    expect(sample.visibleExtraFields.map((ef) => ef.name)).toEqual(["ProbeB"]);
  });
});
