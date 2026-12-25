import "@/stores/stores/RootStore";
import { ThemeProvider } from "@mui/material/styles";
import { cleanup, render } from "@testing-library/react";
import { HttpResponse, http } from "msw";
import { afterEach, expect, onTestFinished, test } from "vitest";
import { page } from "vitest/browser";
import { worker } from "@/__tests__/browserMocks";
import { makeMockSubSample } from "@/stores/models/__tests__/SubSampleModel/mocking";
import materialTheme from "@/theme";
import { menuIDs } from "@/util/menuIDs";
import ContextMenu from "./ContextMenu";

afterEach(cleanup);

/*
 * Browser mode is required: which actions move into the "more" menu depends on the measured width of the buttons.
 */
test("Process moves into the more menu when it becomes available after the buttons were measured", async () => {
  const { innerWidth, innerHeight } = window;
  onTestFinished(() => page.viewport(innerWidth, innerHeight));
  await page.viewport(390, 844);
  const property = Promise.withResolvers<void>();
  worker.use(
    http.get("/deploymentproperties/ajax/property", async () => {
      await property.promise;
      return HttpResponse.json("ALLOWED");
    }),
  );
  const selectedResults = [makeMockSubSample({})];
  render(
    <ThemeProvider theme={materialTheme}>
      <ContextMenu
        selectedResults={selectedResults}
        onSelectOptions={[]}
        menuID={menuIDs.RESULTS}
        paddingTop={false}
        basketSearch={false}
      />
    </ThemeProvider>,
  );
  const more = page.getByRole("button", { name: "More actions" });
  await expect.element(more).toBeEnabled();

  property.resolve();
  await expect.element(page.getByText("Process", { exact: true })).toBeInTheDocument();
  await more.click();

  await expect.element(page.getByRole("menuitem", { name: "Process" })).toBeVisible();
});
