import { ThemeProvider } from "@mui/material/styles";
import { act, render, screen } from "@testing-library/react";
import { observable, runInAction } from "mobx";
import { describe, expect, test, vi } from "vitest";
import type { Location } from "@/stores/definitions/Container";
import materialTheme from "@/theme";
import LocationsTable from "../LocationsTable";

vi.mock("@/common/InvApiService", () => ({ default: {} }));
vi.mock("@/stores/stores/getRootStore", () => ({ default: () => ({}) }));

describe("LocationsTable", () => {
  test("a row re-renders when its location changes after rendering", () => {
    const location = observable({ name: null as string | null, content: null, hasContent: false });
    render(
      <ThemeProvider theme={materialTheme}>
        <LocationsTable
          locations={[location as unknown as Location]}
          onRemove={() => {}}
          isCompactView={false}
          parentRef={{ current: null }}
          onClick={() => {}}
        />
      </ThemeProvider>,
    );
    expect(screen.getByRole("button", { name: "common:actions.remove" })).toBeInTheDocument();

    act(() => {
      runInAction(() => {
        location.name = "Box A";
        location.hasContent = true;
      });
    });

    expect(screen.getByRole("cell", { name: "Box A" })).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "common:actions.remove" })).not.toBeInTheDocument();
  });
});
