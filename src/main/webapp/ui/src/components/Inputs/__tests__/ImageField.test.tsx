import CameraAltIcon from "@mui/icons-material/CameraAlt";
import ImageIcon from "@mui/icons-material/Image";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type React from "react";
import { __setIsMobile } from "react-device-detect";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import DynamicallyLoadedImageEditor from "../DynamicallyLoadedImageEditor";
import ImageField from "../ImageField";

declare module "react-device-detect" {
  export const __setIsMobile: (value: boolean) => void;
}

vi.mock("@mui/icons-material/CameraAlt", () => ({
  default: vi.fn(() => <div></div>),
}));
vi.mock("@mui/icons-material/Image", () => ({
  default: vi.fn(() => <div></div>),
}));
vi.mock("../FileField", () => ({
  default: vi.fn(
    ({ icon, slotProps }: { icon: React.ReactNode; slotProps?: { input?: { endAdornment?: React.ReactNode } } }) => {
      return (
        <>
          <div id="icon">{icon}</div>
          <div id="endAdornment">{slotProps?.input?.endAdornment}</div>
        </>
      );
    },
  ),
}));
vi.mock("@mui/material/Button", () => ({
  default: vi.fn(({ children, onClick }: { children: React.ReactNode; onClick?: () => void }) => {
    // biome-ignore lint/a11y/noStaticElementInteractions: initial biome migration
    // biome-ignore lint/a11y/useKeyWithClickEvents: initial biome migration
    return <div onClick={onClick}>{children}</div>;
  }),
}));
let isMobileValue = false;
vi.mock("react-device-detect", () => ({
  get isMobile() {
    return isMobileValue;
  },
  __setIsMobile: vi.fn((value: boolean) => {
    isMobileValue = value;
  }),
}));
vi.mock("../../ImagePreview", () => ({
  default: ({ link }: { link: string }) => <img alt="Zoomed" src={link} />,
}));
vi.mock("../DynamicallyLoadedImageEditor", () => ({
  default: vi.fn(() => {
    return <div></div>;
  }),
}));
describe("ImageField", () => {
  /*
   * In the button for selecting a file, icons are shown based on what is most
   * intuitive for the particular device.
   */
  describe("When viewed on different devices, there should be different icons shown.", () => {
    describe("On mobile, there should", () => {
      beforeEach(() => {
        __setIsMobile(true);
      });
      test("be a camera icon shown.", () => {
        render(<ImageField storeImage={() => {}} imageAsObjectURL={null} id="foo" alt="dummy alt text" />);
        expect(CameraAltIcon).toHaveBeenCalled();
      });
    });
    describe("On desktop, there should", () => {
      beforeEach(() => {
        __setIsMobile(false);
      });
      test("be an image icon shown.", () => {
        render(<ImageField storeImage={() => {}} imageAsObjectURL={null} id="foo" alt="dummy alt text" />);
        expect(ImageIcon).toHaveBeenCalled();
      });
    });
  });
  /*
   * Tapping 'Edit Image' should open the image editor
   */
  describe("When the 'Edit Image' button is tapped there should", () => {
    test("be a DynamicallyLoadedImageEditor that opens.", async () => {
      const user = userEvent.setup();
      render(<ImageField storeImage={() => {}} imageAsObjectURL={null} id="foo" alt="dummy alt text" />);
      const editImageButton = screen.getByText("common:imageEditingDialog.title");
      await user.click(editImageButton);
      expect(DynamicallyLoadedImageEditor).toHaveBeenCalledWith(
        expect.objectContaining({
          editorOpen: true,
          // eslint-disable-next-line @typescript-eslint/no-unsafe-assignment
          close: expect.any(Function),
          // eslint-disable-next-line @typescript-eslint/no-unsafe-assignment
          submitHandler: expect.any(Function),
        }),
        undefined,
      );
    });
  });

  describe("A crop submitted while editing", () => {
    let session = 0;
    const uploadGuard = () => {
      const captured = session;
      return () => captured === session;
    };
    const reads: Array<{ result: string | null; onload: (() => void) | null }> = [];

    beforeEach(() => {
      reads.length = 0;
      vi.stubGlobal(
        "FileReader",
        class {
          result: string | null = null;
          onload: (() => void) | null = null;
          onerror: (() => void) | null = null;
          readAsDataURL() {
            reads.push(this);
          }
        },
      );
    });
    afterEach(() => {
      vi.unstubAllGlobals();
    });

    async function openEditor() {
      const user = userEvent.setup();
      const storeImage = vi.fn();
      render(<ImageField storeImage={storeImage} imageAsObjectURL={null} alt="alt" uploadGuard={uploadGuard} />);
      await user.click(screen.getByText("common:imageEditingDialog.title"));
      const editor = vi.mocked(DynamicallyLoadedImageEditor);
      const { submitHandler } = editor.mock.calls.at(-1)?.[0] ?? { submitHandler: () => {} };
      return { storeImage, submitHandler };
    }

    async function submitCrop() {
      const { storeImage, submitHandler } = await openEditor();
      submitHandler(new Blob());
      return storeImage;
    }

    async function finishRead() {
      reads[0].result = "data:cropped";
      reads[0].onload?.();
      await new Promise((resolve) => setTimeout(resolve, 0));
    }

    test("is stored with its guard when the session is unchanged", async () => {
      const storeImage = await submitCrop();
      await finishRead();
      expect(storeImage).toHaveBeenCalledWith(
        expect.objectContaining({ dataURL: "data:cropped", stillCurrent: expect.any(Function) }),
      );
    });

    test("is dropped when the editing session ends before encoding finishes", async () => {
      const { storeImage, submitHandler } = await openEditor();
      session += 1;
      submitHandler(new Blob());
      await new Promise((resolve) => setTimeout(resolve, 0));
      expect(reads).toHaveLength(0);
      expect(storeImage).not.toHaveBeenCalled();
    });

    test("is dropped when the editing session ends during the read", async () => {
      const storeImage = await submitCrop();
      session += 1;
      await finishRead();
      expect(storeImage).not.toHaveBeenCalled();
    });
  });

  test("the zoom preview closes when the field shows another image", async () => {
    // ImageField reads the blob of the URL it shows for the editor.
    vi.stubGlobal(
      "fetch",
      vi.fn(() => Promise.resolve({ blob: () => Promise.resolve(new Blob()) })),
    );
    const user = userEvent.setup();
    const field = (url: string) => (
      <ImageField storeImage={() => {}} imageAsObjectURL={url} id="image" alt="Preview" disabled />
    );
    const { rerender } = render(field("blob:a"));
    await user.click(screen.getByRole("img", { name: "Preview" }));
    expect(screen.getByRole("img", { name: "Zoomed" })).toHaveAttribute("src", "blob:a");

    rerender(field("blob:b"));

    expect(screen.queryByRole("img", { name: "Zoomed" })).not.toBeInTheDocument();
    expect(screen.getAllByRole("img").filter((img) => img.getAttribute("src") === "blob:a")).toHaveLength(0);
    vi.unstubAllGlobals();
  });
});
