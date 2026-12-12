import { ThemeProvider } from "@mui/material/styles";
import { act, cleanup, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import materialTheme from "../../../../../theme";

vi.mock("../../Link/LinkTargetBrowser", () => ({
  default: ({ open }: { open: boolean }) => (open ? <div data-testid="link-target-browser" /> : null),
}));

vi.mock("../../Link/ElnRecordPicker", () => ({
  default: ({ open }: { open: boolean }) => (open ? <div data-testid="eln-record-picker" /> : null),
}));

// Typed targets are existence-checked against the server on Apply; default to "exists".
const { mockCheckLinkTargetExists } = vi.hoisted(() => ({
  mockCheckLinkTargetExists: vi.fn(() => Promise.resolve(true)),
}));
vi.mock("../../Link/linkTargetExists", () => ({
  checkLinkTargetExists: mockCheckLinkTargetExists,
}));

// The real dialog fetches revision history; stub it with confirm buttons.
vi.mock("../../Link/VersionLockDialog", () => ({
  default: ({
    open,
    globalId,
    currentVersionPin,
    onConfirm,
  }: {
    open: boolean;
    globalId: string;
    currentVersionPin: number | null;
    onConfirm: (v: number | null) => void;
  }) =>
    open ? (
      <div
        data-testid="version-lock-dialog"
        data-globalid={globalId}
        data-current-pin={currentVersionPin == null ? "" : String(currentVersionPin)}
      >
        <button type="button" data-testid="version-lock-dialog-confirm-7" onClick={() => onConfirm(7)}>
          {"confirm 7"}
        </button>
      </div>
    ) : null,
}));

// The editor greys the version-pin clock for a no-access committed target via
// this summary hook (which also pulls the ApiService chain at import); default
// to "no summary" (null) so unrelated tests are unaffected.
const { mockUseLinkTargetSummary } = vi.hoisted(() => ({
  mockUseLinkTargetSummary: vi.fn(),
}));
vi.mock("../../Link/useLinkTargetSummary", () => ({
  default: (globalId: string) => mockUseLinkTargetSummary(globalId) as unknown,
}));

const { mockDeploymentProperty, pickedFile, irodsFile } = vi.hoisted(() => {
  const filestoreNode = { id: 12, name: "My S3", path: [] };
  return {
    mockDeploymentProperty: vi.fn(),
    pickedFile: { id: null, name: "run.dat", path: [filestoreNode], remotePath: "/XRD/run.dat" },
    // the same path as pickedFile, listed with an id of its own as iRODS does
    irodsFile: { id: 4711, nfsId: 4711, name: "run.dat", path: [filestoreNode], remotePath: "/XRD/run.dat" },
  };
});
vi.mock("@/hooks/api/useDeploymentProperty", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/hooks/api/useDeploymentProperty")>()),
  useDeploymentProperty: (name: string) => mockDeploymentProperty(name) as unknown,
}));
vi.mock("@/eln/gallery/picker", async () => {
  const { default: RsSet } = await import("@/util/set");
  return {
    default: ({ open, onSubmit }: { open: boolean; onSubmit: (files: unknown) => void }) =>
      open ? (
        <>
          <button type="button" onClick={() => onSubmit(new RsSet([pickedFile]))}>
            {"pick run.dat"}
          </button>
          <button type="button" onClick={() => onSubmit(new RsSet([irodsFile]))}>
            {"pick run.dat on iRODS"}
          </button>
        </>
      ) : null,
  };
});

import type { ExtraField } from "../../../../../stores/definitions/ExtraField";
import type { InventoryRecord } from "../../../../../stores/definitions/InventoryRecord";
import UpdateField from "../UpdateField";

const FIELD_NAME_LABEL = "inventory:fields.extraFields.fields.fieldName";
const RELATION_TYPE_LABEL = "inventory:fields.extraFields.fields.relationType";
const UPDATE_FIELD_LABEL = "inventory:fields.extraFields.updateField.updateLabel";
const CANCEL_UPDATE_LABEL = "inventory:fields.extraFields.updateField.cancelLabel";
const RELATION_HELPER = "inventory:fields.extraFields.link.relationHelper";
const TARGET_HELPER = "inventory:fields.extraFields.link.targetHelper";
const TARGET_NOT_FOUND = "inventory:fields.extraFields.link.targetNotFound";
const FIELD_TYPE_LABELS = {
  Text: "inventory:fields.extraFields.fieldTypes.text",
  Number: "inventory:fields.extraFields.fieldTypes.number",
  Link: "inventory:fields.extraFields.fieldTypes.link",
} as const;

function makeExtraField(overrides: Partial<ExtraField> & { link?: ExtraField["link"] } = {}): ExtraField {
  return {
    id: null,
    name: "",
    type: "Text",
    content: "",
    owner: { fieldNamesInUse: [] } as unknown as InventoryRecord,
    initial: true,
    deleteFieldRequest: false,
    newFieldRequest: true,
    editing: true,
    editable: true,
    invalidInput: false,
    hasContent: false,
    isValid: { isValid: true },
    setAttributes: vi.fn(),
    setAttributesDirty: vi.fn(),
    setEditing: vi.fn(),
    setInvalidInput: vi.fn(),
    link: null,
    ...overrides,
  } as unknown as ExtraField;
}

function makeRecord(): InventoryRecord {
  return {
    globalId: "SA1",
    removeExtraField: vi.fn(),
    updateExtraField: vi.fn(),
  } as unknown as InventoryRecord;
}

async function selectFieldType(label: "Text" | "Number" | "Link") {
  const user = userEvent.setup();
  await user.click(screen.getByTestId("FieldTypeSelect"));
  const listbox = await screen.findByRole("listbox");
  await user.click(within(listbox).getByText(FIELD_TYPE_LABELS[label]));
}

beforeEach(() => {
  mockUseLinkTargetSummary.mockReturnValue(null);
  mockDeploymentProperty.mockReturnValue({ tag: "loading" });
});

describe("UpdateField — Field Type select includes Link", () => {
  afterEach(cleanup);

  it("offers Text, Number and Link in the Field Type dropdown", async () => {
    const extraField = makeExtraField();
    const record = makeRecord();
    const user = userEvent.setup();
    render(
      <ThemeProvider theme={materialTheme}>
        <UpdateField extraField={extraField} index={0} record={record} />
      </ThemeProvider>,
    );

    await user.click(screen.getByTestId("FieldTypeSelect"));
    const listbox = await screen.findByRole("listbox");
    expect(within(listbox).getByText(FIELD_TYPE_LABELS.Text)).toBeInTheDocument();
    expect(within(listbox).getByText(FIELD_TYPE_LABELS.Number)).toBeInTheDocument();
    expect(within(listbox).getByText(FIELD_TYPE_LABELS.Link)).toBeInTheDocument();
  });

  it("reveals Relation type and Target inputs only when Link is selected", async () => {
    const extraField = makeExtraField();
    const record = makeRecord();
    render(
      <ThemeProvider theme={materialTheme}>
        <UpdateField extraField={extraField} index={0} record={record} />
      </ThemeProvider>,
    );

    expect(screen.queryByRole("combobox", { name: RELATION_TYPE_LABEL })).not.toBeInTheDocument();
    expect(
      screen.queryByRole("textbox", { name: "inventory:fields.link.editor.targetGlobalId" }),
    ).not.toBeInTheDocument();

    await selectFieldType("Link");

    expect(screen.getByRole("combobox", { name: RELATION_TYPE_LABEL })).toBeInTheDocument();
    expect(screen.getByRole("textbox", { name: "inventory:fields.link.editor.targetGlobalId" })).toBeInTheDocument();
  });

  it("opens the inventory browser dialog from the Browse Inventory button", async () => {
    const extraField = makeExtraField();
    const record = makeRecord();
    const user = userEvent.setup();
    render(
      <ThemeProvider theme={materialTheme}>
        <UpdateField extraField={extraField} index={0} record={record} />
      </ThemeProvider>,
    );

    await selectFieldType("Link");
    await user.click(screen.getByRole("button", { name: "inventory:fields.link.editor.browseInventory" }));
    expect(screen.getByTestId("link-target-browser")).toBeInTheDocument();
  });

  it("calls record.updateExtraField with the link payload on Apply", async () => {
    const extraField = makeExtraField();
    const record = makeRecord();
    const user = userEvent.setup();
    render(
      <ThemeProvider theme={materialTheme}>
        <UpdateField extraField={extraField} index={0} record={record} />
      </ThemeProvider>,
    );

    await user.type(screen.getByRole("textbox", { name: FIELD_NAME_LABEL }), "Linked sample");
    await selectFieldType("Link");
    await user.type(screen.getByRole("combobox", { name: RELATION_TYPE_LABEL }), "References");
    await user.type(screen.getByRole("textbox", { name: "inventory:fields.link.editor.targetGlobalId" }), "SA99");

    await user.click(screen.getByRole("button", { name: UPDATE_FIELD_LABEL }));

    // eslint-disable-next-line @typescript-eslint/unbound-method -- mock inspection
    const updateExtraField = record.updateExtraField;
    expect(vi.mocked(updateExtraField).mock.calls.at(-1)).toEqual([
      "",
      {
        name: "Linked sample",
        type: "Link",
        link: {
          relationType: "References",
          targetGlobalId: "SA99",
          versionPin: null,
        },
      },
    ]);
  });

  it("leaves the model untouched until Apply, with Apply enabled once filled", async () => {
    // mid-edit values live only in the editor; the record-level Save is greyed
    // out while the editor is open (ExtraFieldModel.isValid), so nothing needs
    // to be synced early. Pushing staged values into the model as they were
    // typed made canSubmit's "something changed" check compare equal values,
    // greying out Apply on a fully-filled new link.
    const extraField = makeExtraField();
    const record = makeRecord();
    const user = userEvent.setup();
    render(
      <ThemeProvider theme={materialTheme}>
        <UpdateField extraField={extraField} index={0} record={record} />
      </ThemeProvider>,
    );

    await user.type(screen.getByRole("textbox", { name: FIELD_NAME_LABEL }), "Linked sample");
    await selectFieldType("Link");
    await user.type(screen.getByRole("combobox", { name: RELATION_TYPE_LABEL }), "References");
    await user.type(screen.getByRole("textbox", { name: "inventory:fields.link.editor.targetGlobalId" }), "SA99");

    // eslint-disable-next-line @typescript-eslint/unbound-method -- mock inspection
    const setAttributesDirty = extraField.setAttributesDirty;
    expect(vi.mocked(setAttributesDirty)).not.toHaveBeenCalled();
    expect(screen.getByRole("button", { name: UPDATE_FIELD_LABEL })).toBeEnabled();
  });

  it("does not sync edits to the model for an existing field (commit-on-Apply preserved)", async () => {
    const extraField = makeExtraField({
      id: 1,
      name: "Existing",
      type: "Link",
      initial: false,
      newFieldRequest: false,
      link: {
        relationType: "References",
        targetGlobalId: "SA42",
        versionPin: null,
      },
    });
    const record = makeRecord();
    const user = userEvent.setup();
    render(
      <ThemeProvider theme={materialTheme}>
        <UpdateField extraField={extraField} index={0} record={record} />
      </ThemeProvider>,
    );

    await user.type(screen.getByRole("textbox", { name: "inventory:fields.link.editor.targetGlobalId" }), "0");

    // An existing field must not be mutated until the user presses Update, so
    // that Cancel can revert. The live-sync is scoped to brand-new fields only.
    // eslint-disable-next-line @typescript-eslint/unbound-method -- mock inspection
    const setAttributesDirty = extraField.setAttributesDirty;
    expect(vi.mocked(setAttributesDirty)).not.toHaveBeenCalled();
  });

  it("shows the relation-type error on the relation field, not the target field", async () => {
    const extraField = makeExtraField();
    const record = makeRecord();
    const user = userEvent.setup();
    render(
      <ThemeProvider theme={materialTheme}>
        <UpdateField extraField={extraField} index={0} record={record} />
      </ThemeProvider>,
    );

    await selectFieldType("Link");
    // provide a valid target but leave the relation type empty
    await user.type(screen.getByRole("textbox", { name: "inventory:fields.link.editor.targetGlobalId" }), "SA99");

    // the relation prompt appears and is attached to the relation field, while the target
    // field keeps its own default helper text (the prompt must not leak onto the target field)
    expect(screen.getByText(RELATION_HELPER)).toBeInTheDocument();
    expect(screen.getByText(TARGET_HELPER)).toBeInTheDocument();
    expect(screen.getByRole("combobox", { name: RELATION_TYPE_LABEL })).toHaveAttribute("aria-invalid", "true");
  });

  it("opens the ELN picker from the Browse ELN button", async () => {
    const extraField = makeExtraField();
    const record = makeRecord();
    const user = userEvent.setup();
    render(
      <ThemeProvider theme={materialTheme}>
        <UpdateField extraField={extraField} index={0} record={record} />
      </ThemeProvider>,
    );

    await selectFieldType("Link");
    await user.click(screen.getByRole("button", { name: "inventory:fields.link.editor.browseEln" }));
    expect(screen.getByTestId("eln-record-picker")).toBeInTheDocument();
  });

  it("accepts an ELN document target (SD) in the link payload on Apply", async () => {
    const extraField = makeExtraField();
    const record = makeRecord();
    const user = userEvent.setup();
    render(
      <ThemeProvider theme={materialTheme}>
        <UpdateField extraField={extraField} index={0} record={record} />
      </ThemeProvider>,
    );

    await user.type(screen.getByRole("textbox", { name: FIELD_NAME_LABEL }), "Linked doc");
    await selectFieldType("Link");
    await user.type(screen.getByRole("combobox", { name: RELATION_TYPE_LABEL }), "References");
    await user.type(screen.getByRole("textbox", { name: "inventory:fields.link.editor.targetGlobalId" }), "SD42");

    await user.click(screen.getByRole("button", { name: UPDATE_FIELD_LABEL }));

    // eslint-disable-next-line @typescript-eslint/unbound-method -- mock inspection
    const updateExtraField = record.updateExtraField;
    expect(vi.mocked(updateExtraField).mock.calls.at(-1)).toEqual([
      "",
      {
        name: "Linked doc",
        type: "Link",
        link: {
          relationType: "References",
          targetGlobalId: "SD42",
          versionPin: null,
        },
      },
    ]);
  });

  it("rejects applying a typed target that does not exist on the server", async () => {
    mockCheckLinkTargetExists.mockResolvedValueOnce(false);
    const extraField = makeExtraField();
    const record = makeRecord();
    const user = userEvent.setup();
    render(
      <ThemeProvider theme={materialTheme}>
        <UpdateField extraField={extraField} index={0} record={record} />
      </ThemeProvider>,
    );

    await user.type(screen.getByRole("textbox", { name: FIELD_NAME_LABEL }), "Linked sample");
    await selectFieldType("Link");
    await user.type(screen.getByRole("combobox", { name: RELATION_TYPE_LABEL }), "References");
    await user.type(screen.getByRole("textbox", { name: "inventory:fields.link.editor.targetGlobalId" }), "SA99999");

    await user.click(screen.getByRole("button", { name: UPDATE_FIELD_LABEL }));

    expect(await screen.findByText(TARGET_NOT_FOUND)).toBeInTheDocument();
    // eslint-disable-next-line @typescript-eslint/unbound-method -- mock inspection
    const updateExtraField = record.updateExtraField;
    expect(vi.mocked(updateExtraField)).not.toHaveBeenCalled();
  });

  it("clears the existence error once the target is edited", async () => {
    mockCheckLinkTargetExists.mockResolvedValueOnce(false);
    const extraField = makeExtraField();
    const record = makeRecord();
    const user = userEvent.setup();
    render(
      <ThemeProvider theme={materialTheme}>
        <UpdateField extraField={extraField} index={0} record={record} />
      </ThemeProvider>,
    );

    await user.type(screen.getByRole("textbox", { name: FIELD_NAME_LABEL }), "Linked sample");
    await selectFieldType("Link");
    await user.type(screen.getByRole("combobox", { name: RELATION_TYPE_LABEL }), "References");
    const targetInput = screen.getByRole("textbox", {
      name: "inventory:fields.link.editor.targetGlobalId",
    });
    await user.type(targetInput, "SA99999");
    await user.click(screen.getByRole("button", { name: UPDATE_FIELD_LABEL }));
    await screen.findByText(TARGET_NOT_FOUND);

    await user.type(targetInput, "9");

    expect(screen.queryByText(TARGET_NOT_FOUND)).not.toBeInTheDocument();
  });

  it("flags the model when an existing link's target is removed, so Save is blocked instead of silently reverting", async () => {
    const extraField = makeExtraField({
      id: 1,
      name: "Existing",
      type: "Link",
      initial: false,
      newFieldRequest: false,
      link: {
        relationType: "References",
        targetGlobalId: "SA42",
        versionPin: null,
      },
    });
    const record = makeRecord();
    const user = userEvent.setup();
    render(
      <ThemeProvider theme={materialTheme}>
        <UpdateField extraField={extraField} index={0} record={record} />
      </ThemeProvider>,
    );

    await user.clear(screen.getByRole("textbox", { name: "inventory:fields.link.editor.targetGlobalId" }));

    // the model is flagged so the record-level Save reports the missing target
    // eslint-disable-next-line @typescript-eslint/unbound-method -- mock inspection
    const setInvalidInput = extraField.setInvalidInput;
    expect(vi.mocked(setInvalidInput)).toHaveBeenLastCalledWith(true);
    // and the target field itself explains what is wrong
    expect(screen.getByText("inventory:fields.link.targetValidation.required")).toBeInTheDocument();
  });

  it("clears the invalid flag when the edit is cancelled", async () => {
    const extraField = makeExtraField({
      id: 1,
      name: "Existing",
      type: "Link",
      initial: false,
      newFieldRequest: false,
      link: {
        relationType: "References",
        targetGlobalId: "SA42",
        versionPin: null,
      },
    });
    const record = makeRecord();
    const user = userEvent.setup();
    render(
      <ThemeProvider theme={materialTheme}>
        <UpdateField extraField={extraField} index={0} record={record} />
      </ThemeProvider>,
    );

    await user.clear(screen.getByRole("textbox", { name: "inventory:fields.link.editor.targetGlobalId" }));
    await user.click(screen.getByRole("button", { name: CANCEL_UPDATE_LABEL }));

    // eslint-disable-next-line @typescript-eslint/unbound-method -- mock inspection
    const setInvalidInput = extraField.setInvalidInput;
    expect(vi.mocked(setInvalidInput)).toHaveBeenLastCalledWith(false);
  });

  it("does not commit an Update whose target check is still pending when Cancel is clicked", async () => {
    let resolveCheck: (exists: boolean) => void = () => {};
    mockCheckLinkTargetExists.mockReturnValueOnce(
      new Promise((resolve) => {
        resolveCheck = resolve;
      }),
    );
    const extraField = makeExtraField({
      id: 1,
      name: "ProbeLink",
      type: "Link",
      initial: false,
      newFieldRequest: false,
      link: { relationType: "References", targetGlobalId: "SA53", versionPin: null },
    });
    const record = makeRecord();
    const user = userEvent.setup();
    render(
      <ThemeProvider theme={materialTheme}>
        <UpdateField extraField={extraField} index={0} record={record} />
      </ThemeProvider>,
    );

    const target = screen.getByRole("textbox", { name: "inventory:fields.link.editor.targetGlobalId" });
    await user.clear(target);
    await user.type(target, "SA54");
    await user.click(screen.getByRole("button", { name: UPDATE_FIELD_LABEL }));
    await user.click(screen.getByRole("button", { name: CANCEL_UPDATE_LABEL }));
    await act(async () => {
      resolveCheck(true);
      await Promise.resolve();
    });

    // eslint-disable-next-line @typescript-eslint/unbound-method -- mock inspection
    const updateExtraField = record.updateExtraField;
    expect(vi.mocked(updateExtraField)).toHaveBeenCalledTimes(1);
    expect(vi.mocked(updateExtraField)).toHaveBeenCalledWith("ProbeLink", { name: "ProbeLink", type: "Link" });
  });

  it("rejects a typed version suffix and points the user at the clock", async () => {
    const extraField = makeExtraField();
    const record = makeRecord();
    const user = userEvent.setup();
    render(
      <ThemeProvider theme={materialTheme}>
        <UpdateField extraField={extraField} index={0} record={record} />
      </ThemeProvider>,
    );

    await user.type(screen.getByRole("textbox", { name: FIELD_NAME_LABEL }), "Pinned link");
    await selectFieldType("Link");
    await user.type(screen.getByRole("combobox", { name: RELATION_TYPE_LABEL }), "References");
    await user.type(screen.getByRole("textbox", { name: "inventory:fields.link.editor.targetGlobalId" }), "SA6v1");

    expect(screen.getByText("inventory:fields.link.targetValidation.noVersionSuffix")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: UPDATE_FIELD_LABEL })).toBeDisabled();
  });

  it("disables Apply when self-link is selected", async () => {
    const extraField = makeExtraField();
    const record = makeRecord();
    const user = userEvent.setup();
    render(
      <ThemeProvider theme={materialTheme}>
        <UpdateField extraField={extraField} index={0} record={record} />
      </ThemeProvider>,
    );

    await user.type(screen.getByRole("textbox", { name: FIELD_NAME_LABEL }), "Loop");
    await selectFieldType("Link");
    await user.type(screen.getByRole("combobox", { name: RELATION_TYPE_LABEL }), "References");
    await user.type(screen.getByRole("textbox", { name: "inventory:fields.link.editor.targetGlobalId" }), "SA1");

    expect(screen.getByRole("button", { name: UPDATE_FIELD_LABEL })).toBeDisabled();
  });
});

describe("UpdateField — version pin is edited in the editor and committed on Update", () => {
  afterEach(cleanup);

  function renderExistingLinkField(targetGlobalId = "SA42") {
    const extraField = makeExtraField({
      id: 1,
      name: "Linked sample",
      type: "Link",
      initial: false,
      newFieldRequest: false,
      link: {
        relationType: "References",
        targetGlobalId,
        versionPin: null,
      },
    });
    const record = makeRecord();
    render(
      <ThemeProvider theme={materialTheme}>
        <UpdateField extraField={extraField} index={0} record={record} />
      </ThemeProvider>,
    );
    return { extraField, record };
  }

  it("stages a pin chosen via the clock and only commits it on Update", async () => {
    const { record } = renderExistingLinkField();
    const user = userEvent.setup();

    await user.click(screen.getByRole("button", { name: "inventory:fields.link.editor.pinVersionFor" }));
    expect(screen.getByTestId("version-lock-dialog")).toHaveAttribute("data-globalid", "SA42");
    await user.click(screen.getByTestId("version-lock-dialog-confirm-7"));

    // staged in the editor, not yet committed
    expect(screen.getByText("inventory:fields.link.editor.pinnedVersion")).toBeInTheDocument();
    // eslint-disable-next-line @typescript-eslint/unbound-method -- mock inspection
    const updateExtraField = record.updateExtraField;
    expect(vi.mocked(updateExtraField)).not.toHaveBeenCalled();

    await user.click(screen.getByRole("button", { name: UPDATE_FIELD_LABEL }));

    expect(vi.mocked(updateExtraField).mock.calls.at(-1)).toEqual([
      "Linked sample",
      {
        name: "Linked sample",
        type: "Link",
        link: {
          relationType: "References",
          targetGlobalId: "SA42",
          versionPin: 7,
        },
      },
    ]);
  });

  it("resets the staged pin when the target is changed", async () => {
    renderExistingLinkField();
    const user = userEvent.setup();

    await user.click(screen.getByRole("button", { name: "inventory:fields.link.editor.pinVersionFor" }));
    await user.click(screen.getByTestId("version-lock-dialog-confirm-7"));
    expect(screen.getByText("inventory:fields.link.editor.pinnedVersion")).toBeInTheDocument();

    // a pin belongs to a specific target, so retargeting reverts to Latest
    await user.type(screen.getByRole("textbox", { name: "inventory:fields.link.editor.targetGlobalId" }), "9");

    expect(screen.queryByText("inventory:fields.link.editor.pinnedVersion")).not.toBeInTheDocument();
    expect(screen.getByText("inventory:fields.link.editor.latest")).toBeInTheDocument();
  });

  it("greys the clock for targets that cannot be version-pinned", () => {
    // NB is the remaining unversionable target kind: GL became pinnable in RSDEV-1188
    renderExistingLinkField("NB5");

    expect(screen.getByRole("button", { name: "inventory:fields.link.editor.pinVersionFor" })).toBeDisabled();
  });

  it("enables the clock for a gallery (GL) target", () => {
    renderExistingLinkField("GL5");

    expect(screen.getByRole("button", { name: "inventory:fields.link.editor.pinVersionFor" })).toBeEnabled();
  });

  it("greys the clock while editing a no-access committed target", () => {
    // SD supports version-pinning, so this isolates the no-access rule from the
    // supports-pinning rule: an unshared target cannot be pinned. A successful
    // retarget+Update (which commits a readable target) re-enables it on the
    // next edit; Discard leaves the unshared target and keeps it greyed.
    mockUseLinkTargetSummary.mockReturnValue({
      globalId: "SD5",
      name: null,
      type: null,
      deleted: false,
      readable: false,
    });
    renderExistingLinkField("SD5");

    expect(screen.getByRole("button", { name: "inventory:fields.link.editor.pinVersionFor" })).toBeDisabled();
  });
});

describe("UpdateField — filestore target", () => {
  afterEach(cleanup);

  beforeEach(() => {
    mockDeploymentProperty.mockReturnValue({ tag: "success", value: true });
    mockCheckLinkTargetExists.mockClear();
  });

  function renderUpdateField(extraField: ExtraField, record: InventoryRecord) {
    render(
      <ThemeProvider theme={materialTheme}>
        <UpdateField extraField={extraField} index={0} record={record} />
      </ThemeProvider>,
    );
  }

  async function pickFilestoreItem(user: ReturnType<typeof userEvent.setup>) {
    await user.click(screen.getByRole("button", { name: "inventory:fields.link.editor.browseFilestores" }));
    await user.click(await screen.findByRole("button", { name: "pick run.dat" }));
  }

  it("commits a picked filestore item without the Global ID existence check", async () => {
    const record = makeRecord();
    const user = userEvent.setup();
    renderUpdateField(makeExtraField(), record);

    await user.type(screen.getByRole("textbox", { name: FIELD_NAME_LABEL }), "Raw data");
    await selectFieldType("Link");
    await user.type(screen.getByRole("combobox", { name: RELATION_TYPE_LABEL }), "IsSourceOf");
    await pickFilestoreItem(user);
    expect(screen.getByText("inventory:fields.link.field.filestoreItemLabel")).toBeInTheDocument();

    await user.click(screen.getByRole("button", { name: UPDATE_FIELD_LABEL }));

    // eslint-disable-next-line @typescript-eslint/unbound-method -- mock inspection
    const updateExtraField = record.updateExtraField;
    expect(vi.mocked(updateExtraField).mock.calls.at(-1)).toEqual([
      "",
      {
        name: "Raw data",
        type: "Link",
        link: {
          relationType: "IsSourceOf",
          targetGlobalId: "",
          versionPin: null,
          filestoreTarget: { filestoreId: 12, remotePath: "/XRD/run.dat" },
        },
      },
    ]);
    expect(mockCheckLinkTargetExists).not.toHaveBeenCalled();
  });

  it("keeps only the last choice when a Global ID is typed and a filestore item picked", async () => {
    const user = userEvent.setup();
    renderUpdateField(makeExtraField(), makeRecord());
    await selectFieldType("Link");
    const targetBox = screen.getByRole("textbox", { name: "inventory:fields.link.editor.targetGlobalId" });

    await user.type(targetBox, "SA99");
    await pickFilestoreItem(user);
    expect(targetBox).toHaveValue("");
    expect(screen.getByText("inventory:fields.link.field.filestoreItemLabel")).toBeInTheDocument();

    await user.type(targetBox, "SA7");
    expect(screen.queryByText("inventory:fields.link.field.filestoreItemLabel")).not.toBeInTheDocument();
  });

  it("asks for a relation type once a filestore item is picked without one", async () => {
    const user = userEvent.setup();
    renderUpdateField(makeExtraField(), makeRecord());
    await selectFieldType("Link");

    await pickFilestoreItem(user);

    expect(screen.getByText(RELATION_HELPER)).toBeInTheDocument();
  });

  it("keeps a picked filestore item when the field type is switched away and back to Link", async () => {
    const user = userEvent.setup();
    renderUpdateField(makeExtraField(), makeRecord());
    await selectFieldType("Link");
    await pickFilestoreItem(user);

    await selectFieldType("Text");
    await selectFieldType("Link");

    expect(screen.getByText("inventory:fields.link.field.filestoreItemLabel")).toBeInTheDocument();
  });

  it("reopens an existing filestore link with its path, valid and unchanged", () => {
    const extraField = makeExtraField({
      id: 4,
      name: "Raw data",
      type: "Link",
      initial: false,
      link: {
        relationType: "IsSourceOf",
        targetGlobalId: "",
        versionPin: null,
        filestoreTarget: { filestoreId: 12, remotePath: "/XRD/run.dat" },
      },
    });
    renderUpdateField(extraField, makeRecord());

    expect(screen.getByText("/XRD/run.dat")).toBeInTheDocument();
    expect(screen.queryByText("inventory:fields.link.targetValidation.required")).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: UPDATE_FIELD_LABEL })).toBeDisabled();
  });

  it("switches an existing Global ID link to a filestore item without the existence check", async () => {
    const record = makeRecord();
    const user = userEvent.setup();
    const extraField = makeExtraField({
      id: 4,
      name: "Raw data",
      type: "Link",
      initial: false,
      link: { relationType: "IsSourceOf", targetGlobalId: "SA42", versionPin: null },
    });
    renderUpdateField(extraField, record);

    await pickFilestoreItem(user);
    await user.click(screen.getByRole("button", { name: UPDATE_FIELD_LABEL }));

    expect(mockCheckLinkTargetExists).not.toHaveBeenCalled();
    // eslint-disable-next-line @typescript-eslint/unbound-method -- mock inspection
    const updateExtraField = record.updateExtraField;
    expect(vi.mocked(updateExtraField)).toHaveBeenCalled();
  });

  it("lets an existing filestore link be repointed to another item", async () => {
    const user = userEvent.setup();
    const extraField = makeExtraField({
      id: 4,
      name: "Raw data",
      type: "Link",
      initial: false,
      link: {
        relationType: "IsSourceOf",
        targetGlobalId: "",
        versionPin: null,
        filestoreTarget: { filestoreId: 12, remotePath: "/XRD/old.dat" },
      },
    });
    renderUpdateField(extraField, makeRecord());

    await pickFilestoreItem(user);

    expect(screen.getByRole("button", { name: UPDATE_FIELD_LABEL })).toBeEnabled();
  });

  async function pickIrodsItem(user: ReturnType<typeof userEvent.setup>) {
    await user.click(screen.getByRole("button", { name: "inventory:fields.link.editor.browseFilestores" }));
    await user.click(await screen.findByRole("button", { name: "pick run.dat on iRODS" }));
  }

  it("commits the id of a picked item that has one", async () => {
    const record = makeRecord();
    const user = userEvent.setup();
    renderUpdateField(makeExtraField(), record);

    await user.type(screen.getByRole("textbox", { name: FIELD_NAME_LABEL }), "Raw data");
    await selectFieldType("Link");
    await user.type(screen.getByRole("combobox", { name: RELATION_TYPE_LABEL }), "IsSourceOf");
    await pickIrodsItem(user);
    await user.click(screen.getByRole("button", { name: UPDATE_FIELD_LABEL }));

    // eslint-disable-next-line @typescript-eslint/unbound-method -- mock inspection
    const updateExtraField = record.updateExtraField;
    expect(vi.mocked(updateExtraField).mock.calls.at(-1)?.[1].link?.filestoreTarget).toEqual({
      filestoreId: 12,
      remotePath: "/XRD/run.dat",
      nfsId: 4711,
    });
  });

  it.each([
    ["holds another id", { nfsId: 9 }],
    ["was saved without an id", {}],
  ])("takes a re-pick of the same path as a change when the link %s", async (_case, storedId) => {
    const record = makeRecord();
    const user = userEvent.setup();
    const extraField = makeExtraField({
      id: 4,
      name: "Raw data",
      type: "Link",
      initial: false,
      link: {
        relationType: "IsSourceOf",
        targetGlobalId: "",
        versionPin: null,
        filestoreTarget: { filestoreId: 12, remotePath: "/XRD/run.dat", ...storedId },
      },
    });
    renderUpdateField(extraField, record);

    await pickIrodsItem(user);
    expect(screen.getByRole("button", { name: UPDATE_FIELD_LABEL })).toBeEnabled();
    await user.click(screen.getByRole("button", { name: UPDATE_FIELD_LABEL }));

    // eslint-disable-next-line @typescript-eslint/unbound-method -- mock inspection
    const updateExtraField = record.updateExtraField;
    expect(vi.mocked(updateExtraField).mock.calls.at(-1)?.[1].link?.filestoreTarget?.nfsId).toBe(4711);
  });

  it("takes a re-pick of the same item with the same id as no change", async () => {
    const user = userEvent.setup();
    const extraField = makeExtraField({
      id: 4,
      name: "Raw data",
      type: "Link",
      initial: false,
      link: {
        relationType: "IsSourceOf",
        targetGlobalId: "",
        versionPin: null,
        filestoreTarget: { filestoreId: 12, remotePath: "/XRD/run.dat", nfsId: 4711 },
      },
    });
    renderUpdateField(extraField, makeRecord());

    await pickIrodsItem(user);

    expect(screen.getByRole("button", { name: UPDATE_FIELD_LABEL })).toBeDisabled();
  });
});
