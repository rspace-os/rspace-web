import { afterEach, describe, expect, it, vi } from "vitest";
import "@/__tests__/__mocks__/matchMedia";
import MenuList from "@mui/material/MenuList";
import { ThemeProvider } from "@mui/material/styles";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MUI_DARK_SCHEME_STORAGE_KEY, MUI_MODE_STORAGE_KEY, setColorMode } from "@/colorScheme";
import theme from "@/theme";
import ColorModeMenuItem from "../ColorModeMenuItem";

const page = vi.hoisted(() => ({ darkModeAvailable: true, darkModeUnsupported: false }));

vi.mock("@/colorScheme", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/colorScheme")>()),
  get darkModeAvailable() {
    return page.darkModeAvailable;
  },
  get darkModeUnsupported() {
    return page.darkModeUnsupported;
  },
  setColorMode: vi.fn(),
}));

function renderMenu(onClose = () => {}) {
  render(
    <ThemeProvider theme={theme}>
      <MenuList>
        <ColorModeMenuItem onClose={onClose} />
      </MenuList>
    </ThemeProvider>,
  );
}

/** Makes the system setting dark. */
function systemIsDark() {
  vi.spyOn(window, "matchMedia").mockImplementation(
    (query: string) =>
      ({
        matches: query === "(prefers-color-scheme: dark)",
        media: query,
        addListener: vi.fn(),
        removeListener: vi.fn(),
        addEventListener: vi.fn(),
        removeEventListener: vi.fn(),
      }) as unknown as MediaQueryList,
  );
}

describe("ColorModeMenuItem", () => {
  afterEach(() => {
    vi.restoreAllMocks();
    window.localStorage.clear();
    page.darkModeAvailable = true;
    page.darkModeUnsupported = false;
  });

  it("offers the four modes as radio items with System checked on a dark system", () => {
    systemIsDark();
    window.localStorage.setItem(MUI_MODE_STORAGE_KEY, "system");
    renderMenu();

    const radios = screen.getAllByRole("menuitemradio");
    expect(radios).toHaveLength(4);
    expect(screen.getByRole("separator", { name: "common:appBar.colorMode.heading" })).toBeInTheDocument();
    expect(screen.getByRole("menuitemradio", { name: "common:appBar.colorMode.system" })).toHaveAttribute(
      "aria-checked",
      "true",
    );
    expect(screen.getByRole("menuitemradio", { name: "common:appBar.colorMode.dark" })).toHaveAttribute(
      "aria-checked",
      "false",
    );
  });

  it("checks AMOLED, not Dark, when dark mode uses the amoled scheme", () => {
    window.localStorage.setItem(MUI_DARK_SCHEME_STORAGE_KEY, "amoled");
    window.localStorage.setItem(MUI_MODE_STORAGE_KEY, "dark");
    renderMenu();

    expect(screen.getByRole("menuitemradio", { name: "common:appBar.colorMode.amoled" })).toHaveAttribute(
      "aria-checked",
      "true",
    );
    expect(screen.getByRole("menuitemradio", { name: "common:appBar.colorMode.dark" })).toHaveAttribute(
      "aria-checked",
      "false",
    );
  });

  it("switches to the chosen mode and closes the menu", async () => {
    const user = userEvent.setup();
    const onClose = vi.fn();
    renderMenu(onClose);

    await user.click(screen.getByRole("menuitemradio", { name: "common:appBar.colorMode.amoled" }));

    expect(setColorMode).toHaveBeenCalledWith("amoled");
    expect(onClose).toHaveBeenCalled();
  });

  it("says the page needs a newer browser where it cannot show dark", () => {
    page.darkModeAvailable = false;
    page.darkModeUnsupported = true;
    renderMenu();

    expect(screen.queryAllByRole("menuitemradio")).toHaveLength(0);
    expect(screen.getByRole("menuitem", { name: /common:appBar.switchToDarkMode/ })).toHaveAttribute(
      "aria-disabled",
      "true",
    );
  });
});
