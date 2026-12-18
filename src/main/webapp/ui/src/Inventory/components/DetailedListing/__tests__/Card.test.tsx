import { ThemeProvider } from "@mui/material/styles";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { runInAction } from "mobx";
import { describe, expect, test, vi } from "vitest";
import { makeMockContainer } from "../../../../stores/models/__tests__/ContainerModel/mocking";
import { personAttrs } from "../../../../stores/models/__tests__/PersonModel/mocking";
import materialTheme from "../../../../theme";
import Card from "../Card";

vi.mock("../../../../stores/stores/getRootStore", () => ({
  default: () => ({
    imageStore: { trim: () => {}, touch: () => {} },
    searchStore: {
      search: {
        alwaysFilterOut: () => false,
        fetcher: { basketSearch: false },
      },
    },
  }),
}));
vi.mock("react-router", () => ({
  useNavigate: () => ({}),
}));
/*
 * jsdom has no PhotoSwipe. Like it, this lightbox keeps the slide it opened
 * with, and unmounting the gallery closes it and calls the destroy handlers.
 */
vi.mock("react-photoswipe-gallery", async () => {
  const React = await import("react");
  const OpenContext = React.createContext<(src: string) => void>(() => {});
  function Gallery({
    children,
    onOpen,
  }: {
    children: React.ReactNode;
    onOpen?: (pswp: { on: (event: string, handler: () => void) => void }) => void;
  }) {
    const [opened, setOpened] = React.useState<string | null>(null);
    const onDestroy = React.useRef<Array<() => void>>([]);
    React.useEffect(
      () => () => {
        for (const handler of onDestroy.current) handler();
      },
      [],
    );
    const open = (src: string) => {
      setOpened(src);
      onOpen?.({ on: (event, handler) => event === "destroy" && onDestroy.current.push(handler) });
    };
    return (
      <OpenContext.Provider value={open}>
        {children}
        {opened && (
          <div className="pswp">
            <img alt="Lightbox" src={opened} />
          </div>
        )}
      </OpenContext.Provider>
    );
  }
  function Item({
    original,
    children,
  }: {
    original: string;
    children: (args: { ref: () => void; open: () => void }) => React.ReactNode;
  }) {
    const open = React.useContext(OpenContext);
    return children({ ref: () => {}, open: () => open(original) });
  }
  return { Gallery, Item };
});

describe("Card", () => {
  describe("When the passed record has been deleted,", () => {
    test("the card's name should be crossed through.", () => {
      const mockContainer = makeMockContainer({
        owner: personAttrs(),
      });

      mockContainer.deleted = true;
      render(
        <ThemeProvider theme={materialTheme}>
          <Card record={mockContainer} />
        </ThemeProvider>,
      );
      const titleText = screen.getByText("A list container");
      const decorationLineStyle = window.getComputedStyle(titleText).getPropertyValue("text-decoration-line");
      expect(decorationLineStyle).toEqual("line-through");
    });
  });
  describe("When the full image cannot be loaded,", () => {
    test("opening the preview stops showing progress and logs a warning.", async () => {
      const user = userEvent.setup();
      const warn = vi.spyOn(console, "warn").mockImplementation(() => undefined);
      const mockContainer = makeMockContainer({
        owner: personAttrs(),
        _links: [{ link: "/images/full", rel: "image" }],
      });
      runInAction(() => {
        mockContainer.thumbnail = "blob:thumbnail";
      });
      vi.spyOn(mockContainer, "ensureImage").mockRejectedValue(new Error("404"));
      render(
        <ThemeProvider theme={materialTheme}>
          <Card record={mockContainer} />
        </ThemeProvider>,
      );

      const preview = screen.getByTitle("A list container");
      await user.click(preview);

      await waitFor(() => expect(warn).toHaveBeenCalledTimes(1));
      expect(preview).toHaveStyle({ cursor: "zoom-in" });
      warn.mockRestore();
    });
  });
  describe("When the record moves to another image while the preview is open,", () => {
    const user = userEvent.setup();
    const imagesShowing = (src: string) =>
      Array.from(document.querySelectorAll("img")).filter((img) => img.getAttribute("src") === src);
    const lightbox = () => document.querySelector(".pswp");

    async function openPreviewOn(src: string) {
      const mockContainer = makeMockContainer({
        owner: personAttrs(),
        _links: [{ link: "/images/full", rel: "image" }],
      });
      runInAction(() => {
        mockContainer.thumbnail = "blob:thumbnail";
        mockContainer.image = src;
      });
      render(
        <ThemeProvider theme={materialTheme}>
          <Card record={mockContainer} />
        </ThemeProvider>,
      );
      await user.click(screen.getByTitle("A list container"));
      fireEvent.load(imagesShowing(src)[0]);
      return mockContainer;
    }

    test("before the lightbox has opened, it does not open on the old image.", async () => {
      const record = await openPreviewOn("blob:a");

      runInAction(() => {
        record.image = "blob:b";
      });
      await new Promise((resolve) => setTimeout(resolve, 50));

      expect(lightbox()).not.toBeInTheDocument();
      expect(imagesShowing("blob:a")).toHaveLength(0);
    });

    test("after the lightbox has opened, it closes.", async () => {
      const record = await openPreviewOn("blob:a");
      await waitFor(() => expect(lightbox()).toBeInTheDocument());

      runInAction(() => {
        record.image = "blob:b";
      });

      await waitFor(() => expect(lightbox()).not.toBeInTheDocument());
      expect(imagesShowing("blob:a")).toHaveLength(0);
    });
  });
});
