import { describe, expect, it, vi } from "vitest";
import "@/__tests__/__mocks__/matchMedia";
import { ThemeProvider } from "@mui/material/styles";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createDisplayRule } from "@/modules/common/field-rules/displayRule";
import { makeMockSample } from "@/stores/models/__tests__/SampleModel/mocking";
import type { FieldModelAttrs } from "@/stores/models/FieldModel";
import materialTheme from "@/theme";
import Fields from "../Fields";

vi.mock("@/common/InvApiService", () => ({ default: {} }));
vi.mock("@/stores/stores/getRootStore", () => ({
  default: () => ({
    uiStore: { setPageNavigationConfirmation: () => {}, setDirty: () => {} },
    unitStore: { getUnit: () => ({ label: "ml" }) },
  }),
}));
// The link editor's pickers, icons, server checks and version dialog are irrelevant to keeping its draft.
vi.mock("@/Inventory/components/Fields/Link/LinkTargetBrowser", () => ({ default: () => null }));
vi.mock("@/Inventory/components/Fields/Link/ElnRecordPicker", () => ({ default: () => null }));
vi.mock("@/components/RecordTypeIcon", () => ({ default: () => null }));
vi.mock("@/Inventory/components/Fields/Link/linkTargetExists", () => ({
  checkLinkTargetExists: vi.fn(() => Promise.resolve(true)),
}));
vi.mock("@/Inventory/components/Fields/Link/useLinkTargetSummary", () => ({ default: () => null }));
vi.mock("@/Inventory/components/Fields/Link/VersionLockDialog", () => ({ default: () => null }));
vi.mock("@/hooks/api/useDeploymentProperty", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/hooks/api/useDeploymentProperty")>()),
  // no Filestores, so the editor offers only Inventory and ELN targets
  useDeploymentProperty: () => ({ tag: "success", value: false }),
}));
vi.mock("@/eln/gallery/picker", () => ({ default: () => null }));

const GMO_KEY = "6f1c2e0a-0000-4000-8000-000000000031";

/** A GMO question, and a link to related items shown only when the answer is Yes. */
const fields = (): Array<FieldModelAttrs> => [
  {
    id: 1,
    globalId: "SF1",
    name: "Is this a GMO?",
    type: "radio",
    definition: { options: ["Yes", "No"] },
    selectedOptions: ["Yes"],
    columnIndex: 1,
    attachment: null,
    mandatory: false,
    fieldKey: GMO_KEY,
  },
  {
    id: 2,
    globalId: "SF2",
    name: "Related items",
    type: "link",
    selectedOptions: null,
    columnIndex: 2,
    attachment: null,
    mandatory: false,
    allowedRelationTypes: ["References"],
    link: null,
    fieldKey: "6f1c2e0a-0000-4000-8000-000000000032",
    displayRule: createDisplayRule(GMO_KEY, "IS_ANY_OF", ["Yes"]),
  },
];

const targetBox = () => screen.queryByRole("textbox", { name: "inventory:fields.link.editor.targetGlobalId" });

describe("A link field hidden while it has an edit not yet applied", () => {
  it("keeps the edit while hidden, and refuses Save, naming the answer that shows it", async () => {
    const user = userEvent.setup();
    const sample = makeMockSample({ fields: fields() });
    sample.currentlyEditableFields.add("fields");
    render(
      <ThemeProvider theme={materialTheme}>
        <Fields onErrorStateChange={() => {}} sample={sample} />
      </ThemeProvider>,
    );

    await user.type(targetBox() as HTMLElement, "SA9");
    await user.click(screen.getByRole("radio", { name: "No" }));

    expect(targetBox()).not.toBeInTheDocument();
    expect(sample.submittable.orElseGet((errors) => errors.map(({ message }) => message))).toEqual([
      "inventory:fields.hiddenLinkEditInProgressWithSource",
    ]);

    await user.click(screen.getByRole("radio", { name: "Yes" }));
    expect(targetBox()).toHaveValue("SA9");
  });
});
