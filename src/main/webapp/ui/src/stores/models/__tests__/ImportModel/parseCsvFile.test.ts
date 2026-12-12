import { runInAction } from "mobx";
import { HttpResponse, http } from "msw";
import { describe, expect, test, vi } from "vitest";
import { server } from "@/__tests__/mswServer";
import ImportModel from "../../ImportModel";

vi.mock("@/stores/stores/getRootStore", () => ({
  default: () => ({ authStore: { isSynchronizing: false } }),
}));

const parseResponse = (columnNames: Array<string>) => ({
  columnNames,
  columnsWithoutBlankValue: columnNames,
  blankColumns: [],
});

describe("parseCsvFile", () => {
  test("ignores a slower response for a file that has since been replaced", async () => {
    let releaseAlpha: () => void = () => {};
    const alphaReleased = new Promise<void>((resolve) => {
      releaseAlpha = resolve;
    });
    // the first request (alpha.csv) answers only after the second (beta.csv)
    let requests = 0;
    server.use(
      http.post("/api/inventory/v1/import/parseFile", async () => {
        requests += 1;
        if (requests === 1) {
          await alphaReleased;
          return HttpResponse.json(parseResponse(["Name", "Alpha"]));
        }
        return HttpResponse.json(parseResponse(["Name", "Beta"]));
      }),
    );
    const model = new ImportModel("CONTAINERS");

    runInAction(() => {
      model.containersFile = new File(["Name,Alpha"], "alpha.csv");
    });
    const alphaParse = model.parseCsvFile();
    runInAction(() => {
      model.containersFile = new File(["Name,Beta"], "beta.csv");
    });
    await model.parseCsvFile();
    releaseAlpha();
    await alphaParse;

    expect(model.containersMappings.map((m) => m.columnName)).toEqual(["Name", "Beta"]);
  });
});
