import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import { capImageAt1MB } from "@/util/images";
import { mockAttachment } from "../../../../../stores/definitions/__tests__/Attachment/mocking";
import type { HasEditableFields } from "../../../../../stores/definitions/Editable";
import { makeMockRootStore } from "../../../../../stores/stores/__tests__/RootStore/mocking";
import { storesContext } from "../../../../../stores/stores-context";
import type { BlobUrl } from "../../../../../util/types";
import AttachmentTableRow from "../AttachmentTableRow";

vi.mock("@/util/images", () => ({ capImageAt1MB: vi.fn() }));
vi.mock("../../../../../common/InvApiService", () => ({ default: {} }));
vi.mock("../../../../../stores/stores/getRootStore", () => ({
  default: () => ({}),
}));

type Fields = { image: BlobUrl | null; newBase64Image: string | null };

const fieldOwner = (): HasEditableFields<Fields> => ({
  isFieldEditable: () => true,
  fieldValues: { image: null, newBase64Image: null },
  setFieldsDirty: vi.fn(),
  canChooseWhichToEdit: false,
  setFieldEditable: () => {},
  noValueLabel: { image: null, newBase64Image: null },
});

const renderRow = () => {
  const rootStore = makeMockRootStore({ uiStore: { addAlert: () => {} } });
  const attachment = {
    ...mockAttachment({ createImageUrl: () => Promise.resolve("blob:own") }),
    imageLink: "blob:earlier-preview",
    getFile: () => Promise.resolve(new File(["abc"], "image.png", { type: "image/png" })),
  };
  render(
    <storesContext.Provider value={rootStore}>
      <table>
        <tbody>
          <AttachmentTableRow attachment={attachment} fieldOwner={fieldOwner()} editable chemistryProvider="" />
        </tbody>
      </table>
    </storesContext.Provider>,
  );
};

const originalRevokeObjectURL = Object.getOwnPropertyDescriptor(URL, "revokeObjectURL");

let revokeObjectURL: ReturnType<typeof vi.fn<(url: string) => void>>;

beforeEach(() => {
  revokeObjectURL = vi.fn<(url: string) => void>();
  Object.defineProperty(URL, "revokeObjectURL", { configurable: true, writable: true, value: revokeObjectURL });
});

afterEach(() => {
  vi.clearAllMocks();
  if (originalRevokeObjectURL) Object.defineProperty(URL, "revokeObjectURL", originalRevokeObjectURL);
  else Reflect.deleteProperty(URL, "revokeObjectURL");
});

describe("AttachmentTableRow", () => {
  describe("Set as preview image", () => {
    test("revokes the URL it created, not the attachment's preview link", async () => {
      vi.mocked(capImageAt1MB).mockResolvedValue("data:image/png;base64,");
      const user = userEvent.setup();
      renderRow();

      await user.click(screen.getByRole("button", { name: "inventory:fields.attachments.tooltips.setAsPreviewImage" }));

      await waitFor(() => expect(revokeObjectURL).toHaveBeenCalledWith("blob:own"));
      expect(capImageAt1MB).toHaveBeenCalledWith(expect.any(File), "blob:own");
      expect(revokeObjectURL).not.toHaveBeenCalledWith("blob:earlier-preview");
    });

    test("revokes the URL it created when storing the image fails", async () => {
      vi.mocked(capImageAt1MB).mockRejectedValue(new Error("Could not decode image"));
      const user = userEvent.setup();
      renderRow();

      await user.click(screen.getByRole("button", { name: "inventory:fields.attachments.tooltips.setAsPreviewImage" }));

      await waitFor(() => expect(revokeObjectURL).toHaveBeenCalledWith("blob:own"));
    });
  });
});
