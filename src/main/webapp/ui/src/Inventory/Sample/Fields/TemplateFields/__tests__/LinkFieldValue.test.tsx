import { ThemeProvider } from "@mui/material/styles";
import { act, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { I18nextProvider } from "react-i18next";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { createTestI18n } from "@/__tests__/helpers/createTestI18n";
import inventoryEn from "@/modules/common/i18n/locales/en-US/inventory.json";
import type { Field } from "@/stores/definitions/Field";
import materialTheme from "@/theme";
import LinkFieldValue from "../LinkFieldValue";

// The target-picker dialogs pull in the store/ApiService chain at module load, which is
// irrelevant to this component's relation-constraint behaviour; stub them out.
vi.mock("@/Inventory/components/Fields/Link/LinkTargetBrowser", () => ({
  default: () => null,
}));
vi.mock("@/Inventory/components/Fields/Link/ElnRecordPicker", () => ({
  default: () => null,
}));
// RecordTypeIcon needs app context to resolve its icon; irrelevant to this component's logic.
vi.mock("@/components/RecordTypeIcon", () => ({ default: () => null }));
// Typed targets are existence-checked against the server on Apply; default to "exists".
const { mockCheckLinkTargetExists } = vi.hoisted(() => ({
  mockCheckLinkTargetExists: vi.fn(() => Promise.resolve(true)),
}));
vi.mock("@/Inventory/components/Fields/Link/linkTargetExists", () => ({
  checkLinkTargetExists: mockCheckLinkTargetExists,
}));
// The editor greys the version-pin clock for a no-access committed target via
// this summary hook; default to "no summary" (null) so unrelated tests are
// unaffected, and override per-test for the no-access case.
const { mockUseLinkTargetSummary } = vi.hoisted(() => ({
  mockUseLinkTargetSummary: vi.fn(),
}));
vi.mock("@/Inventory/components/Fields/Link/useLinkTargetSummary", () => ({
  default: (globalId: string) => mockUseLinkTargetSummary(globalId) as unknown,
}));
// The real dialog fetches revision history; stub it with a confirm button.
vi.mock("@/Inventory/components/Fields/Link/VersionLockDialog", () => ({
  default: ({
    open,
    globalId,
    onConfirm,
  }: {
    open: boolean;
    globalId: string;
    onConfirm: (v: number | null) => void;
  }) =>
    open ? (
      <div data-testid="version-lock-dialog" data-globalid={globalId}>
        <button type="button" data-testid="version-lock-dialog-confirm-7" onClick={() => onConfirm(7)}>
          {"confirm 7"}
        </button>
      </div>
    ) : null,
}));
// LinkField has its own tests; stub it so we can assert it is used for the committed-link display
// without pulling in its info/version dialog chain. The edit affordance is no longer LinkField's
// inline button but the settings cog LinkFieldValue overlays on the card, so the stub omits it.
vi.mock("@/Inventory/components/Fields/Link/LinkField", () => ({
  // LinkField now renders its own static Open link from the target/versionPin, so
  // LinkFieldValue no longer passes an onOpen callback (open routing is covered by
  // LinkField's own tests).
  default: ({ link }: { link: { relationType: string; targetGlobalId: string } }) => (
    <div data-testid="link-field-display">
      <span>{link.relationType}</span>
      <span>{link.targetGlobalId}</span>
    </div>
  ),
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

function linkField(overrides: Partial<Field> = {}): Field {
  return {
    name: "Related items",
    type: "link",
    allowedRelationTypes: ["References", "IsDerivedFrom"],
    link: null,
    setAttributesDirty: vi.fn(),
    setError: vi.fn(),
    setLinkEditInProgress: vi.fn(),
    ...overrides,
  } as unknown as Field;
}

// The editor's Apply button uses the custom `callToAction` palette, so a theme is required.
function renderField(props: { field: Field; sourceGlobalId: string; disabled: boolean; onChange: () => void }) {
  return render(
    <ThemeProvider theme={materialTheme}>
      <LinkFieldValue {...props} />
    </ThemeProvider>,
  );
}

async function renderFieldWithRealI18n(props: {
  field: Field;
  sourceGlobalId: string;
  disabled: boolean;
  onChange: () => void;
  allowFilestoreTarget?: boolean;
}) {
  const i18n = await createTestI18n({ inventory: inventoryEn }, "inventory");
  render(
    <I18nextProvider i18n={i18n}>
      <ThemeProvider theme={materialTheme}>
        <LinkFieldValue {...props} />
      </ThemeProvider>
    </I18nextProvider>,
  );
  return i18n.getFixedT("en-US", "inventory");
}

beforeEach(() => {
  mockUseLinkTargetSummary.mockReturnValue(null);
  mockDeploymentProperty.mockReturnValue({ tag: "success", value: true });
});

describe("LinkFieldValue", () => {
  it("surfaces the field name on an item, whose FormField label is hidden", () => {
    // the template editor opts out with showFieldName={false} (its Name field is right above); an
    // item has no other label, so the default must keep showing it
    renderField({
      field: linkField(),
      sourceGlobalId: "SA1",
      disabled: false,
      onChange: () => {},
    });

    expect(screen.getByText("Related items")).toBeInTheDocument();
  });

  it("constrains the relationship type options to the field's allowed set", async () => {
    const user = userEvent.setup();
    renderField({
      field: linkField(),
      sourceGlobalId: "SA1",
      disabled: false,
      onChange: () => {},
    });

    await user.click(screen.getByRole("button", { name: "Open" }));

    const options = screen.getAllByRole("option").map((o) => o.textContent);
    expect(options).toEqual(["References", "IsDerivedFrom"]);
  });

  it("shows the full link card for a committed link and reveals the editor on Edit", async () => {
    const user = userEvent.setup();
    const field = linkField({
      link: {
        relationType: "References",
        targetGlobalId: "SA20",
        versionPin: null,
      },
    });
    renderField({
      field,
      sourceGlobalId: "SA1",
      disabled: false,
      onChange: () => {},
    });

    // a committed link renders via the shared LinkField card, not the inline editor
    expect(screen.getByTestId("link-field-display")).toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: "inventory:sample.fields.linkFieldValue.applyLabel" }),
    ).not.toBeInTheDocument();

    await user.click(screen.getByRole("button", { name: "inventory:fields.link.linkField.editLink" }));

    // the editor is now shown
    expect(
      screen.getByRole("button", { name: "inventory:sample.fields.linkFieldValue.applyLabel" }),
    ).toBeInTheDocument();
  });

  it("commits the staged link to the field model on Apply", async () => {
    const user = userEvent.setup();
    const setAttributesDirty = vi.fn();
    const field = linkField({
      link: {
        relationType: "References",
        targetGlobalId: "SA20",
        versionPin: null,
      },
      setAttributesDirty,
    });
    renderField({
      field,
      sourceGlobalId: "SA1",
      disabled: false,
      onChange: () => {},
    });

    await user.click(screen.getByRole("button", { name: "inventory:fields.link.linkField.editLink" }));
    await user.click(screen.getByRole("button", { name: "Open" }));
    await user.click(screen.getByRole("option", { name: "IsDerivedFrom" }));
    await user.click(screen.getByRole("button", { name: "inventory:sample.fields.linkFieldValue.applyLabel" }));

    expect(setAttributesDirty).toHaveBeenCalledWith({
      link: {
        relationType: "IsDerivedFrom",
        targetGlobalId: "SA20",
        versionPin: null,
      },
    });
  });

  it("does not commit an Apply whose target check is still pending when Discard is clicked", async () => {
    let resolveCheck: (exists: boolean) => void = () => {};
    mockCheckLinkTargetExists.mockReturnValueOnce(
      new Promise((resolve) => {
        resolveCheck = resolve;
      }),
    );
    const user = userEvent.setup();
    const setAttributesDirty = vi.fn();
    renderField({
      field: linkField({ setAttributesDirty }),
      sourceGlobalId: "SA1",
      disabled: false,
      onChange: () => {},
    });

    await user.type(screen.getByRole("textbox", { name: "inventory:fields.link.editor.targetGlobalId" }), "SA54");
    await user.click(screen.getByRole("button", { name: "Open" }));
    await user.click(screen.getByRole("option", { name: "References" }));
    await user.click(screen.getByRole("button", { name: "inventory:sample.fields.linkFieldValue.applyLabel" }));
    await user.click(screen.getByRole("button", { name: "inventory:sample.fields.linkFieldValue.discardLabel" }));
    await act(async () => {
      resolveCheck(true);
      await Promise.resolve();
    });

    expect(setAttributesDirty).not.toHaveBeenCalled();
    expect(screen.getByRole("textbox", { name: "inventory:fields.link.editor.targetGlobalId" })).toHaveValue("");
  });

  it("lets a target Global ID be typed directly", async () => {
    const user = userEvent.setup();
    const setAttributesDirty = vi.fn();
    const field = linkField({ setAttributesDirty });
    renderField({
      field,
      sourceGlobalId: "SA1",
      disabled: false,
      onChange: () => {},
    });

    await user.type(screen.getByRole("textbox", { name: "inventory:fields.link.editor.targetGlobalId" }), "SS33");
    await user.click(screen.getByRole("button", { name: "Open" }));
    await user.click(screen.getByRole("option", { name: "References" }));
    await user.click(screen.getByRole("button", { name: "inventory:sample.fields.linkFieldValue.applyLabel" }));

    expect(setAttributesDirty).toHaveBeenCalledWith({
      link: {
        relationType: "References",
        targetGlobalId: "SS33",
        versionPin: null,
      },
    });
  });

  it("rejects a typed target with an unsupported prefix", async () => {
    const user = userEvent.setup();
    const setAttributesDirty = vi.fn();
    const field = linkField({ setAttributesDirty });
    renderField({
      field,
      sourceGlobalId: "SA1",
      disabled: false,
      onChange: () => {},
    });

    await user.type(screen.getByRole("textbox", { name: "inventory:fields.link.editor.targetGlobalId" }), "XX5");
    await user.click(screen.getByRole("button", { name: "Open" }));
    await user.click(screen.getByRole("option", { name: "References" }));

    expect(screen.getByText("inventory:fields.link.targetValidation.supportedType")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "inventory:sample.fields.linkFieldValue.applyLabel" })).toBeDisabled();
    expect(setAttributesDirty).not.toHaveBeenCalled();
  });

  it("clears the edit-in-progress flag on unmount, so a deleted field cannot block save", async () => {
    // The template editor unmounts this component when the field is marked for deletion (CustomField
    // swaps in the delete notice), while record validation still walks deleted fields. Without the
    // cleanup, opening the editor and then removing the field left Save blocked by an "Apply or
    // discard" message with no editor left to act on.
    const user = userEvent.setup();
    const setLinkEditInProgress = vi.fn();
    const field = linkField({
      link: { relationType: "References", targetGlobalId: "SA20", versionPin: null },
      setLinkEditInProgress,
    });
    const { unmount } = renderField({
      field,
      sourceGlobalId: "SA1",
      disabled: false,
      onChange: () => {},
    });

    await user.click(screen.getByRole("button", { name: "inventory:fields.link.linkField.editLink" }));
    expect(setLinkEditInProgress).toHaveBeenLastCalledWith(true);

    unmount();

    expect(setLinkEditInProgress).toHaveBeenLastCalledWith(false);
  });

  it("commits an Apply when no onChange listener is supplied", async () => {
    // DefaultValueField is the only caller that omits onChange. Dropping the optional-call guard
    // would throw a TypeError on every template default-link Apply, and nothing else catches it.
    const user = userEvent.setup();
    const setAttributesDirty = vi.fn();
    const field = linkField({
      link: { relationType: "References", targetGlobalId: "SA20", versionPin: null },
      setAttributesDirty,
    });
    render(
      <ThemeProvider theme={materialTheme}>
        <LinkFieldValue field={field} sourceGlobalId="ST1" disabled={false} />
      </ThemeProvider>,
    );

    await user.click(screen.getByRole("button", { name: "inventory:fields.link.linkField.editLink" }));
    await user.click(screen.getByRole("button", { name: "Open" }));
    await user.click(screen.getByRole("option", { name: "IsDerivedFrom" }));
    await user.click(screen.getByRole("button", { name: "inventory:sample.fields.linkFieldValue.applyLabel" }));

    expect(setAttributesDirty).toHaveBeenCalledWith({
      link: { relationType: "IsDerivedFrom", targetGlobalId: "SA20", versionPin: null },
    });
  });

  it("flags the field model while link edits are unapplied so record save is blocked", async () => {
    const user = userEvent.setup();
    const setLinkEditInProgress = vi.fn();
    const field = linkField({
      link: {
        relationType: "References",
        targetGlobalId: "SA20",
        versionPin: null,
      },
      setLinkEditInProgress,
    });
    renderField({
      field,
      sourceGlobalId: "SA1",
      disabled: false,
      onChange: () => {},
    });

    await user.click(screen.getByRole("button", { name: "inventory:fields.link.linkField.editLink" }));
    // remove the target: the staged state now diverges from the committed link
    await user.click(screen.getByTestId("CancelIcon"));

    expect(setLinkEditInProgress).toHaveBeenLastCalledWith(true);

    // discarding restores the committed link and clears the flag
    await user.click(screen.getByRole("button", { name: "inventory:sample.fields.linkFieldValue.discardLabel" }));
    expect(setLinkEditInProgress).toHaveBeenLastCalledWith(false);
  });

  it("blocks record save when the editor is merely opened on a committed link, without flagging an error", async () => {
    // RSDEV-1201: opening the editor on a committed link (the cog path) puts the field into an
    // editing state. The record save must be blocked until the user applies or discards, even
    // before any value is changed - otherwise saving in this state silently dropped the committed
    // link and displayed it as "None". The block must NOT go through field.error, which would
    // immediately surface an inline "Invalid value" message and a section-header error just from
    // opening the editor; it uses the dedicated linkEditInProgress flag instead.
    const user = userEvent.setup();
    const setError = vi.fn();
    const setLinkEditInProgress = vi.fn();
    const field = linkField({
      link: {
        relationType: "References",
        targetGlobalId: "SA20",
        versionPin: null,
      },
      setError,
      setLinkEditInProgress,
    });
    renderField({
      field,
      sourceGlobalId: "SA1",
      disabled: false,
      onChange: () => {},
    });

    // open the editor without making any change
    await user.click(screen.getByRole("button", { name: "inventory:fields.link.linkField.editLink" }));

    expect(setLinkEditInProgress).toHaveBeenLastCalledWith(true);
    // opening the editor is an in-progress state, not an error
    expect(setError).not.toHaveBeenCalledWith(true);
  });

  it("does not block save for an empty optional field whose editor is open by default", () => {
    // RSDEV-1201: an empty link field drops straight into the editor, but with nothing committed
    // and nothing typed there is nothing to lose by saving, so it must stay saveable.
    const setLinkEditInProgress = vi.fn();
    const field = linkField({ link: null, setLinkEditInProgress });
    renderField({
      field,
      sourceGlobalId: "SA1",
      disabled: false,
      onChange: () => {},
    });

    // the editor is shown without any user interaction
    expect(
      screen.getByRole("button", { name: "inventory:sample.fields.linkFieldValue.applyLabel" }),
    ).toBeInTheDocument();
    expect(setLinkEditInProgress).not.toHaveBeenCalledWith(true);
  });

  it("keeps showing a committed link in view mode even if the editor was left open", async () => {
    // RSDEV-1201: after opening the editor (editing=true) the record can flip to view mode
    // (disabled=true), e.g. when the surrounding edit is cancelled. The committed link must still
    // render, not collapse to the "None" placeholder.
    const user = userEvent.setup();
    const field = linkField({
      link: {
        relationType: "References",
        targetGlobalId: "SA20",
        versionPin: null,
      },
    });
    const { rerender } = renderField({
      field,
      sourceGlobalId: "SA1",
      disabled: false,
      onChange: () => {},
    });

    await user.click(screen.getByRole("button", { name: "inventory:fields.link.linkField.editLink" }));
    expect(
      screen.getByRole("button", { name: "inventory:sample.fields.linkFieldValue.applyLabel" }),
    ).toBeInTheDocument();

    // record switches to view mode while the editor is still open
    rerender(
      <ThemeProvider theme={materialTheme}>
        <LinkFieldValue field={field} sourceGlobalId="SA1" disabled={true} onChange={() => {}} />
      </ThemeProvider>,
    );

    expect(screen.getByTestId("link-field-display")).toBeInTheDocument();
    expect(screen.queryByText("inventory:sample.fields.linkFieldValue.none")).not.toBeInTheDocument();
  });

  it("clears the save block when the editor was left open but the record is in view mode", async () => {
    // RSDEV-1201 (review follow-up): the editor (and its Apply/Discard buttons) is never shown in
    // view mode (disabled=true), so a committed-link field flipped to view mode while the editor was
    // left open must NOT keep reporting an in-progress edit. Otherwise FieldModel.validate() blocks
    // save with an "Apply or discard" message the user cannot act on, because the editor is hidden.
    const user = userEvent.setup();
    const setLinkEditInProgress = vi.fn();
    const field = linkField({
      link: {
        relationType: "References",
        targetGlobalId: "SA20",
        versionPin: null,
      },
      setLinkEditInProgress,
    });
    const { rerender } = renderField({
      field,
      sourceGlobalId: "SA1",
      disabled: false,
      onChange: () => {},
    });

    // opening the editor on the committed link blocks save while still editable
    await user.click(screen.getByRole("button", { name: "inventory:fields.link.linkField.editLink" }));
    expect(setLinkEditInProgress).toHaveBeenLastCalledWith(true);

    // record flips to view mode while the editor was left open
    rerender(
      <ThemeProvider theme={materialTheme}>
        <LinkFieldValue field={field} sourceGlobalId="SA1" disabled={true} onChange={() => {}} />
      </ThemeProvider>,
    );

    // no editor is visible to apply/discard from, so the field must stop blocking save
    expect(setLinkEditInProgress).toHaveBeenLastCalledWith(false);
  });

  it("shows the field name while editing", () => {
    // the editor opens immediately for an empty field; because the FormField
    // label above the editor is hidden (the name is meant to live inside the
    // card), the editor itself must surface the field name
    renderField({
      field: linkField({ name: "inventory:formSections.parentSample" }),
      sourceGlobalId: "SA1",
      disabled: false,
      onChange: () => {},
    });

    expect(
      screen.getByRole("button", { name: "inventory:sample.fields.linkFieldValue.applyLabel" }),
    ).toBeInTheDocument();
    expect(screen.getByText("inventory:formSections.parentSample")).toBeInTheDocument();
  });

  it("shows the field name after opening the editor on a committed link", async () => {
    // the cog->editor path is the second way into the editor; the committed
    // card (stubbed here) does not render the name, so finding it after Edit
    // proves the editor itself surfaces the field name
    const user = userEvent.setup();
    const field = linkField({
      name: "inventory:formSections.parentSample",
      link: {
        relationType: "References",
        targetGlobalId: "SA20",
        versionPin: null,
      },
    });
    renderField({
      field,
      sourceGlobalId: "SA1",
      disabled: false,
      onChange: () => {},
    });

    await user.click(screen.getByRole("button", { name: "inventory:fields.link.linkField.editLink" }));

    expect(
      screen.getByRole("button", { name: "inventory:sample.fields.linkFieldValue.applyLabel" }),
    ).toBeInTheDocument();
    expect(screen.getByText("inventory:formSections.parentSample")).toBeInTheDocument();
  });

  it("greys out the version-pin clock while editing a no-access committed link", async () => {
    // an unshared ELN target cannot be version-pinned; the clock stays greyed
    // until Apply commits a different, readable target (and is reimposed on the
    // next edit after Discard reverts to the unshared target)
    mockUseLinkTargetSummary.mockReturnValue({
      globalId: "SD5",
      name: null,
      type: null,
      deleted: false,
      readable: false,
    });
    const user = userEvent.setup();
    const field = linkField({
      link: {
        relationType: "References",
        targetGlobalId: "SD5",
        versionPin: null,
      },
    });
    renderField({
      field,
      sourceGlobalId: "SA1",
      disabled: false,
      onChange: () => {},
    });

    await user.click(screen.getByRole("button", { name: "inventory:fields.link.linkField.editLink" }));

    expect(screen.getByRole("button", { name: "inventory:fields.link.editor.pinVersionFor" })).toBeDisabled();
  });

  it("greys out the version-pin clock for a no-access inventory target too", async () => {
    // the server reports limited read as readable, so readable=false on an inventory target
    // means the viewer cannot open it at all, the same as for an ELN target
    mockUseLinkTargetSummary.mockReturnValue({
      globalId: "SA5",
      name: null,
      type: null,
      deleted: false,
      readable: false,
    });
    const user = userEvent.setup();
    const field = linkField({
      link: {
        relationType: "IsDerivedFrom",
        targetGlobalId: "SA5",
        versionPin: null,
      },
    });
    renderField({
      field,
      sourceGlobalId: "SA1",
      disabled: false,
      onChange: () => {},
    });

    await user.click(screen.getByRole("button", { name: "inventory:fields.link.linkField.editLink" }));

    expect(screen.getByRole("button", { name: "inventory:fields.link.editor.pinVersionFor" })).toBeDisabled();
  });

  it("shows None in view mode when the field has no link", () => {
    renderField({
      field: linkField(),
      sourceGlobalId: "SA1",
      disabled: true,
      onChange: () => {},
    });

    expect(screen.getByText("inventory:sample.fields.linkFieldValue.none")).toBeInTheDocument();
  });

  it("rejects applying a typed target that does not exist on the server", async () => {
    mockCheckLinkTargetExists.mockResolvedValueOnce(false);
    const user = userEvent.setup();
    const setAttributesDirty = vi.fn();
    const field = linkField({ setAttributesDirty });
    const t = await renderFieldWithRealI18n({
      field,
      sourceGlobalId: "SA1",
      disabled: false,
      onChange: () => {},
    });

    await user.type(screen.getByRole("textbox", { name: t("fields.link.editor.targetGlobalId") }), "SS9999");
    await user.click(screen.getByRole("button", { name: "Open" }));
    await user.click(screen.getByRole("option", { name: "References" }));
    await user.click(screen.getByRole("button", { name: t("sample.fields.linkFieldValue.applyLabel") }));

    const expected = t("fields.extraFields.link.targetNotFound", { globalId: "SS9999" });
    expect(expected).toContain("SS9999");
    expect(await screen.findByText(expected)).toBeInTheDocument();
    expect(setAttributesDirty).not.toHaveBeenCalled();
  });

  it("prevents applying a self-link", async () => {
    const user = userEvent.setup();
    const setAttributesDirty = vi.fn();
    const field = linkField({
      link: {
        relationType: "References",
        targetGlobalId: "SA10",
        versionPin: null,
      },
      setAttributesDirty,
    });
    renderField({
      field,
      sourceGlobalId: "SA10",
      disabled: false,
      onChange: () => {},
    });

    await user.click(screen.getByRole("button", { name: "inventory:fields.link.linkField.editLink" }));
    // re-pick a relation but keep the same (self) target -> must remain un-appliable
    await user.click(screen.getByRole("button", { name: "Open" }));
    await user.click(screen.getByRole("option", { name: "IsDerivedFrom" }));

    expect(screen.getByText("inventory:fields.link.targetValidation.selfLink")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "inventory:sample.fields.linkFieldValue.applyLabel" })).toBeDisabled();
    expect(setAttributesDirty).not.toHaveBeenCalled();
  });

  function renderItemField(field: Field) {
    return render(
      <ThemeProvider theme={materialTheme}>
        <LinkFieldValue field={field} sourceGlobalId="SA1" disabled={false} allowFilestoreTarget />
      </ThemeProvider>,
    );
  }

  it("commits a picked filestore item on Apply, without the Global ID existence check", async () => {
    const user = userEvent.setup();
    const setAttributesDirty = vi.fn();
    mockCheckLinkTargetExists.mockClear();
    renderItemField(linkField({ setAttributesDirty }));

    await user.click(screen.getByRole("button", { name: "Open" }));
    await user.click(screen.getByRole("option", { name: "IsDerivedFrom" }));
    await user.click(screen.getByRole("button", { name: "inventory:fields.link.editor.browseFilestores" }));
    await user.click(await screen.findByRole("button", { name: "pick run.dat" }));
    await user.click(screen.getByRole("button", { name: "inventory:sample.fields.linkFieldValue.applyLabel" }));

    expect(setAttributesDirty).toHaveBeenCalledWith({
      link: {
        relationType: "IsDerivedFrom",
        targetGlobalId: "",
        versionPin: null,
        filestoreTarget: { filestoreId: 12, remotePath: "/XRD/run.dat" },
      },
    });
    expect(mockCheckLinkTargetExists).not.toHaveBeenCalled();
  });

  it("drops a typed Global ID when a filestore item is picked", async () => {
    const user = userEvent.setup();
    renderItemField(linkField());
    const targetBox = screen.getByRole("textbox", { name: "inventory:fields.link.editor.targetGlobalId" });

    await user.type(targetBox, "SA20");
    await user.click(screen.getByRole("button", { name: "inventory:fields.link.editor.browseFilestores" }));
    await user.click(await screen.findByRole("button", { name: "pick run.dat" }));

    expect(targetBox).toHaveValue("");
    expect(screen.getByText("inventory:fields.link.field.filestoreItemLabel")).toBeInTheDocument();
  });

  it("shows the link card for a committed filestore link", () => {
    renderItemField(
      linkField({
        link: {
          relationType: "IsDerivedFrom",
          targetGlobalId: "",
          versionPin: null,
          filestoreTarget: { filestoreId: 12, remotePath: "/XRD/run.dat" },
        },
      }),
    );

    expect(screen.getByTestId("link-field-display")).toBeInTheDocument();
  });

  it("switches a committed Global ID link to a filestore item without the existence check", async () => {
    const user = userEvent.setup();
    const setAttributesDirty = vi.fn();
    mockCheckLinkTargetExists.mockClear();
    renderItemField(
      linkField({
        setAttributesDirty,
        link: { relationType: "IsDerivedFrom", targetGlobalId: "SA20", versionPin: null },
      }),
    );

    await user.click(screen.getByRole("button", { name: "inventory:fields.link.linkField.editLink" }));
    await user.click(screen.getByRole("button", { name: "inventory:fields.link.editor.browseFilestores" }));
    await user.click(await screen.findByRole("button", { name: "pick run.dat" }));
    await user.click(screen.getByRole("button", { name: "inventory:sample.fields.linkFieldValue.applyLabel" }));

    expect(mockCheckLinkTargetExists).not.toHaveBeenCalled();
    expect(setAttributesDirty).toHaveBeenCalled();
  });

  it("lets a committed filestore link be repointed to another item", async () => {
    const user = userEvent.setup();
    renderItemField(
      linkField({
        link: {
          relationType: "IsDerivedFrom",
          targetGlobalId: "",
          versionPin: null,
          filestoreTarget: { filestoreId: 12, remotePath: "/XRD/old.dat" },
        },
      }),
    );

    await user.click(screen.getByRole("button", { name: "inventory:fields.link.linkField.editLink" }));
    await user.click(screen.getByRole("button", { name: "inventory:fields.link.editor.browseFilestores" }));
    await user.click(await screen.findByRole("button", { name: "pick run.dat" }));

    expect(screen.getByRole("button", { name: "inventory:sample.fields.linkFieldValue.applyLabel" })).toBeEnabled();
  });

  it("asks for a relation type once a filestore item is picked without one", async () => {
    const user = userEvent.setup();
    renderItemField(linkField());

    await user.click(screen.getByRole("button", { name: "inventory:fields.link.editor.browseFilestores" }));
    await user.click(await screen.findByRole("button", { name: "pick run.dat" }));

    expect(screen.getByRole("button", { name: "inventory:sample.fields.linkFieldValue.applyLabel" })).toBeDisabled();
    expect(screen.getByText("inventory:sample.fields.linkFieldValue.selectBothBeforeApplying")).toBeInTheDocument();
  });

  it("drops a picked filestore item on Discard and keeps the committed Global ID link", async () => {
    const user = userEvent.setup();
    const setAttributesDirty = vi.fn();
    renderItemField(
      linkField({
        setAttributesDirty,
        link: { relationType: "IsDerivedFrom", targetGlobalId: "SA20", versionPin: null },
      }),
    );

    await user.click(screen.getByRole("button", { name: "inventory:fields.link.linkField.editLink" }));
    await user.click(screen.getByRole("button", { name: "inventory:fields.link.editor.browseFilestores" }));
    await user.click(await screen.findByRole("button", { name: "pick run.dat" }));
    await user.click(screen.getByRole("button", { name: "inventory:sample.fields.linkFieldValue.discardLabel" }));
    await user.click(screen.getByRole("button", { name: "inventory:fields.link.linkField.editLink" }));

    expect(
      screen.queryByRole("button", { name: "inventory:fields.link.field.filestoreTarget" }),
    ).not.toBeInTheDocument();
    expect(screen.getByRole("textbox", { name: "inventory:fields.link.editor.targetGlobalId" })).toHaveValue("SA20");
    expect(setAttributesDirty).not.toHaveBeenCalled();
  });

  it("names the filestore and the path of a picked item, on the chip and in its accessible name", async () => {
    const user = userEvent.setup();
    await renderFieldWithRealI18n({
      field: linkField(),
      sourceGlobalId: "SA1",
      disabled: false,
      onChange: () => {},
      allowFilestoreTarget: true,
    });

    await user.click(screen.getByRole("button", { name: "Browse filestores" }));
    await user.click(await screen.findByRole("button", { name: "pick run.dat" }));

    expect(screen.getByRole("button", { name: "Filestore item My S3: /XRD/run.dat" })).toHaveTextContent(
      "My S3: /XRD/run.dat",
    );
  });

  it("keeps a typed Global ID, not the earlier pick, when a Global ID follows a filestore item", async () => {
    const user = userEvent.setup();
    const setAttributesDirty = vi.fn();
    renderItemField(linkField({ setAttributesDirty }));

    await user.click(screen.getByRole("button", { name: "Open" }));
    await user.click(screen.getByRole("option", { name: "IsDerivedFrom" }));
    await user.click(screen.getByRole("button", { name: "inventory:fields.link.editor.browseFilestores" }));
    await user.click(await screen.findByRole("button", { name: "pick run.dat" }));
    await user.type(screen.getByRole("textbox", { name: "inventory:fields.link.editor.targetGlobalId" }), "SA20");

    expect(screen.queryByText("inventory:fields.link.field.filestoreItemLabel")).not.toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "inventory:sample.fields.linkFieldValue.applyLabel" }));
    expect(setAttributesDirty).toHaveBeenCalledWith({
      link: { relationType: "IsDerivedFrom", targetGlobalId: "SA20", versionPin: null },
    });
  });

  it("keeps a staged edit when the model rebuilds the same committed filestore link", async () => {
    const user = userEvent.setup();
    const committed = {
      relationType: "IsDerivedFrom",
      targetGlobalId: "",
      versionPin: null,
      filestoreTarget: { filestoreId: 12, remotePath: "/XRD/run.dat" },
    };
    const field = linkField({ link: committed });
    const { rerender } = renderItemField(field);
    await user.click(screen.getByRole("button", { name: "inventory:fields.link.linkField.editLink" }));
    await user.click(screen.getByRole("button", { name: "Open" }));
    await user.click(screen.getByRole("option", { name: "References" }));

    // a refetch rebuilds the field models: the same link in new objects
    const rebuilt = { ...field, link: { ...committed, filestoreTarget: { ...committed.filestoreTarget } } } as Field;
    rerender(
      <ThemeProvider theme={materialTheme}>
        <LinkFieldValue field={rebuilt} sourceGlobalId="SA1" disabled={false} allowFilestoreTarget />
      </ThemeProvider>,
    );

    expect(screen.getByRole("combobox", { name: "inventory:fields.extraFields.fields.relationType" })).toHaveValue(
      "References",
    );
  });

  function committedFilestoreLink(storedId: { nfsId?: number }) {
    return {
      relationType: "IsDerivedFrom",
      targetGlobalId: "",
      versionPin: null,
      filestoreTarget: { filestoreId: 12, remotePath: "/XRD/run.dat", ...storedId },
    };
  }

  it("keeps the item's own id when only the relation of a committed link is edited", async () => {
    const user = userEvent.setup();
    const setAttributesDirty = vi.fn();
    renderItemField(linkField({ setAttributesDirty, link: committedFilestoreLink({ nfsId: 4711 }) }));

    await user.click(screen.getByRole("button", { name: "inventory:fields.link.linkField.editLink" }));
    await user.click(screen.getByRole("button", { name: "Open" }));
    await user.click(screen.getByRole("option", { name: "References" }));
    await user.click(screen.getByRole("button", { name: "inventory:sample.fields.linkFieldValue.applyLabel" }));

    expect(setAttributesDirty).toHaveBeenCalledWith({
      link: {
        relationType: "References",
        targetGlobalId: "",
        versionPin: null,
        filestoreTarget: { filestoreId: 12, remotePath: "/XRD/run.dat", nfsId: 4711 },
      },
    });
  });

  it.each([
    ["holds another id", { nfsId: 9 }],
    ["was saved without an id", {}],
  ])("takes a re-pick of the same path as a change when the link %s", async (_case, storedId) => {
    const user = userEvent.setup();
    const setAttributesDirty = vi.fn();
    renderItemField(linkField({ setAttributesDirty, link: committedFilestoreLink(storedId) }));

    await user.click(screen.getByRole("button", { name: "inventory:fields.link.linkField.editLink" }));
    await user.click(screen.getByRole("button", { name: "inventory:fields.link.editor.browseFilestores" }));
    await user.click(await screen.findByRole("button", { name: "pick run.dat on iRODS" }));
    const apply = screen.getByRole("button", { name: "inventory:sample.fields.linkFieldValue.applyLabel" });
    expect(apply).toBeEnabled();
    await user.click(apply);

    expect(setAttributesDirty).toHaveBeenCalledWith({
      link: {
        relationType: "IsDerivedFrom",
        targetGlobalId: "",
        versionPin: null,
        filestoreTarget: { filestoreId: 12, remotePath: "/XRD/run.dat", nfsId: 4711 },
      },
    });
  });

  it("does not read a committed link that holds an id as changed", async () => {
    // an untouched link must not block the record's Save
    const user = userEvent.setup();
    const setLinkEditInProgress = vi.fn();
    renderItemField(linkField({ setLinkEditInProgress, link: committedFilestoreLink({ nfsId: 4711 }) }));

    expect(setLinkEditInProgress).toHaveBeenLastCalledWith(false);

    await user.click(screen.getByRole("button", { name: "inventory:fields.link.linkField.editLink" }));
    expect(screen.getByRole("button", { name: "inventory:sample.fields.linkFieldValue.applyLabel" })).toBeDisabled();
  });

  it("does not read a refetched link whose id alone changed as changed", () => {
    const setLinkEditInProgress = vi.fn();
    const field = linkField({ setLinkEditInProgress, link: committedFilestoreLink({ nfsId: 9 }) });
    const { rerender } = renderItemField(field);

    // the same path saved again with another id, e.g. from another tab
    const refetched = { ...field, link: committedFilestoreLink({ nfsId: 4711 }) } as Field;
    rerender(
      <ThemeProvider theme={materialTheme}>
        <LinkFieldValue field={refetched} sourceGlobalId="SA1" disabled={false} allowFilestoreTarget />
      </ThemeProvider>,
    );

    expect(setLinkEditInProgress).toHaveBeenLastCalledWith(false);
  });

  it("offers no Browse filestores unless the caller allows a filestore target", () => {
    // the template editor renders this component without the prop
    mockDeploymentProperty.mockClear();
    renderField({ field: linkField(), sourceGlobalId: "SA1", disabled: false, onChange: () => {} });

    expect(
      screen.queryByRole("button", { name: "inventory:fields.link.editor.browseFilestores" }),
    ).not.toBeInTheDocument();
    expect(mockDeploymentProperty).not.toHaveBeenCalled();
  });
});

describe("LinkFieldValue version pin is edited in the editor and committed on Apply", () => {
  function renderCommitted(targetGlobalId = "SA20") {
    const field = linkField({
      link: {
        relationType: "References",
        targetGlobalId,
        versionPin: null,
      },
    });
    renderField({
      field,
      sourceGlobalId: "SA1",
      disabled: false,
      onChange: () => {},
    });
    return { field };
  }

  it("stages a pin chosen via the clock and only commits it on Apply", async () => {
    const user = userEvent.setup();
    const { field } = renderCommitted();

    await user.click(screen.getByRole("button", { name: "inventory:fields.link.linkField.editLink" }));
    await user.click(screen.getByRole("button", { name: "inventory:fields.link.editor.pinVersionFor" }));
    expect(screen.getByTestId("version-lock-dialog")).toHaveAttribute("data-globalid", "SA20");
    await user.click(screen.getByTestId("version-lock-dialog-confirm-7"));

    // staged in the editor, not yet committed
    expect(screen.getByText("inventory:fields.link.editor.pinnedVersion")).toBeInTheDocument();
    // eslint-disable-next-line @typescript-eslint/unbound-method -- mock inspection
    const setAttributesDirty = field.setAttributesDirty;
    expect(vi.mocked(setAttributesDirty)).not.toHaveBeenCalled();

    await user.click(screen.getByRole("button", { name: "inventory:sample.fields.linkFieldValue.applyLabel" }));

    expect(vi.mocked(setAttributesDirty)).toHaveBeenCalledWith({
      link: {
        relationType: "References",
        targetGlobalId: "SA20",
        versionPin: 7,
      },
    });
  });

  it("resets the staged pin when the target is changed", async () => {
    const user = userEvent.setup();
    renderCommitted();

    await user.click(screen.getByRole("button", { name: "inventory:fields.link.linkField.editLink" }));
    await user.click(screen.getByRole("button", { name: "inventory:fields.link.editor.pinVersionFor" }));
    await user.click(screen.getByTestId("version-lock-dialog-confirm-7"));
    expect(screen.getByText("inventory:fields.link.editor.pinnedVersion")).toBeInTheDocument();

    // a pin belongs to a specific target, so retargeting reverts to Latest
    await user.type(screen.getByRole("textbox", { name: "inventory:fields.link.editor.targetGlobalId" }), "9");

    expect(screen.queryByText("inventory:fields.link.editor.pinnedVersion")).not.toBeInTheDocument();
    expect(screen.getByText("inventory:fields.link.editor.latest")).toBeInTheDocument();
  });
});
