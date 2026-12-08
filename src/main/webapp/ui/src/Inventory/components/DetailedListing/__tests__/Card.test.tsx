import { ThemeProvider } from "@mui/material/styles";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { runInAction } from "mobx";
import { describe, expect, test, vi } from "vitest";
import { makeMockContainer } from "../../../../stores/models/__tests__/ContainerModel/mocking";
import { personAttrs } from "../../../../stores/models/__tests__/PersonModel/mocking";
import materialTheme from "../../../../theme";
import Card from "../Card";

vi.mock("../../../../stores/stores/getRootStore", () => ({
  default: () => ({
    imageStore: { trim: () => {} },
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
});
