import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import MockAdapter from "axios-mock-adapter";
import { describe, expect, test } from "vitest";
import axios from "@/common/axios";
import ConfirmProvider from "../../components/ConfirmProvider";
import { mkValidator } from "../../util/Validator";
import ExportFileStore from "../ExportFileStore";
import CREATE_FULL_EXPORT_PLAN from "./createFullExportPlan.json";
import CREATE_QUICK_EXPORT_PLAN from "./createQuickExportPlan.json";

const mockAxios = new MockAdapter(axios);
describe("ExportFileStore", () => {
  test("Exporting document without any filestore links should show a warning.", async () => {
    mockAxios.onPost("/nfsExport/ajax/createQuickExportPlan").reply(200, {
      ...CREATE_QUICK_EXPORT_PLAN,
      foundFileSystems: [],
    });
    await act(
      () =>
        void render(
          <ExportFileStore
            nfsConfig={{
              maxFileSizeInMB: 1,
              excludedFileExtensions: "",
              includeNfsFiles: false,
            }}
            exportSelection={{
              type: "selection",
              exportTypes: [],
              exportNames: [],
              exportIds: [],
            }}
            exportConfig={{
              archiveType: "pdf",
              repository: false,
              fileStores: true,
              allVersions: false,
              repoData: [],
            }}
            updateFilters={() => {}}
            validator={mkValidator()}
          />,
        ),
    );
    expect(screen.getByText("workspace:export.fileStore.noLinks.message")).toBeVisible();
  });
  test("Found filestore links dialog should show linked file.", async () => {
    const user = userEvent.setup();
    mockAxios
      .onPost("/nfsExport/ajax/createQuickExportPlan")

      .reply(200, CREATE_QUICK_EXPORT_PLAN);
    await act(
      () =>
        void render(
          <ExportFileStore
            nfsConfig={{
              maxFileSizeInMB: 1,
              excludedFileExtensions: "",
              includeNfsFiles: false,
            }}
            exportSelection={{
              type: "selection",
              exportTypes: [],
              exportNames: [],
              exportIds: [],
            }}
            exportConfig={{
              archiveType: "pdf",
              repository: false,
              fileStores: true,
              allVersions: false,
              repoData: [],
            }}
            updateFilters={() => {}}
            validator={mkValidator()}
          />,
        ),
    );
    void (await waitFor(async () => {
      expect(
        await screen.findByRole("button", {
          name: "workspace:export.fileStore.foundLinks.showButton",
        }),
      ).toBeVisible();
    }));
    await user.click(screen.getByRole("button", { name: "workspace:export.fileStore.foundLinks.showButton" }));
    expect(
      within(within(screen.getByRole("dialog")).getByRole("table")).getByRole("rowheader", { name: "/test.txt" }),
    ).toBeVisible();
    await user.click(within(screen.getByRole("dialog")).getByRole("button", { name: "common:actions.ok" }));
  });
  test("Filesystem login details dialog should show such info.", async () => {
    const user = userEvent.setup();
    mockAxios.onPost("/nfsExport/ajax/createQuickExportPlan").reply(200, {
      ...CREATE_QUICK_EXPORT_PLAN,
      foundFileSystems: [
        {
          ...CREATE_QUICK_EXPORT_PLAN.foundFileSystems[0],
          loggedAs: "sambatest",
        },
      ],
    });
    await act(
      () =>
        void render(
          <ExportFileStore
            nfsConfig={{
              maxFileSizeInMB: 1,
              excludedFileExtensions: "",
              includeNfsFiles: false,
            }}
            exportSelection={{
              type: "selection",
              exportTypes: [],
              exportNames: [],
              exportIds: [],
            }}
            exportConfig={{
              archiveType: "pdf",
              repository: false,
              fileStores: true,
              allVersions: false,
              repoData: [],
            }}
            updateFilters={() => {}}
            validator={mkValidator()}
          />,
        ),
    );
    void (await waitFor(async () => {
      expect(
        await screen.findByRole("button", {
          name: "workspace:export.fileStore.login.checkButton",
        }),
      ).toBeVisible();
    }));
    await user.click(screen.getByRole("button", { name: "workspace:export.fileStore.login.checkButton" }));
    expect(
      within(within(screen.getByRole("dialog")).getByRole("table")).getByRole("rowheader", { name: "samba-folder" }),
    ).toBeVisible();
    expect(
      within(within(screen.getByRole("dialog")).getByRole("table")).getByRole("cell", { name: "sambatest" }),
    ).toBeVisible();
    await user.click(within(screen.getByRole("dialog")).getByRole("button", { name: "common:actions.ok" }));
  });
  test("A scan of an expired plan clears the last results and gets a new plan to scan.", async () => {
    const user = userEvent.setup();
    mockAxios.reset();
    const loggedInQuickPlan = (planId: string) => ({
      ...CREATE_QUICK_EXPORT_PLAN,
      planId,
      foundFileSystems: [{ ...CREATE_QUICK_EXPORT_PLAN.foundFileSystems[0], loggedAs: "sambatest" }],
    });
    mockAxios
      .onPost("/nfsExport/ajax/createQuickExportPlan")
      .replyOnce(200, loggedInQuickPlan("1"))
      .onPost("/nfsExport/ajax/createQuickExportPlan")
      .replyOnce(200, loggedInQuickPlan("2"))
      .onPost("/nfsExport/ajax/createFullExportPlan?planId=1")
      .replyOnce(200, CREATE_FULL_EXPORT_PLAN)
      .onPost("/nfsExport/ajax/createFullExportPlan?planId=1")
      .replyOnce(410)
      .onPost("/nfsExport/ajax/createFullExportPlan?planId=2")
      .replyOnce(200, CREATE_FULL_EXPORT_PLAN);
    const validator = mkValidator();
    render(
      <ConfirmProvider>
        <ExportFileStore
          nfsConfig={{
            maxFileSizeInMB: 1,
            excludedFileExtensions: "",
            includeNfsFiles: false,
          }}
          exportSelection={{
            type: "selection",
            exportTypes: [],
            exportNames: [],
            exportIds: [],
          }}
          exportConfig={{
            archiveType: "pdf",
            repository: false,
            fileStores: true,
            allVersions: false,
            repoData: [],
          }}
          updateFilters={() => {}}
          validator={validator}
        />
      </ConfirmProvider>,
    );

    const scanAndCloseResults = async () => {
      await user.click(await screen.findByRole("button", { name: "workspace:export.fileStore.scan.scanButton" }));
      await user.click(
        await within(await screen.findByRole("dialog")).findByRole("button", { name: "common:actions.ok" }),
      );
    };

    await scanAndCloseResults();
    expect(await screen.findByRole("button", { name: "workspace:export.fileStore.scan.showLastButton" })).toBeVisible();
    expect(await validator.isValid()).toBe(true);

    await user.click(screen.getByRole("button", { name: "workspace:export.fileStore.scan.scanButton" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("workspace:export.fileStore.scan.planExpired");
    expect(await screen.findByText("workspace:export.fileStore.scan.runHint")).toBeVisible();
    expect(
      screen.queryByRole("button", { name: "workspace:export.fileStore.scan.showLastButton" }),
    ).not.toBeInTheDocument();
    expect(mockAxios.history.post.filter((r) => r.url === "/nfsExport/ajax/createQuickExportPlan")).toHaveLength(2);

    void validator.isValid();
    const confirmDialog = await screen.findByRole("dialog");
    expect(within(confirmDialog).getByText("workspace:export.fileStore.validation.scanNotPerformed")).toBeVisible();
    await user.click(within(confirmDialog).getByRole("button", { name: "common:actions.cancel" }));

    await scanAndCloseResults();
    expect(mockAxios.history.post.at(-1)?.url).toBe("/nfsExport/ajax/createFullExportPlan?planId=2");
    expect(await screen.findByRole("button", { name: "workspace:export.fileStore.scan.showLastButton" })).toBeVisible();
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });
  test("If the new plan for an expired one cannot be fetched, the user can check again.", async () => {
    const user = userEvent.setup();
    mockAxios.reset();
    mockAxios
      .onPost("/nfsExport/ajax/createQuickExportPlan")
      .replyOnce(200, { ...CREATE_QUICK_EXPORT_PLAN, planId: "1" })
      .onPost("/nfsExport/ajax/createQuickExportPlan")
      .replyOnce(500)
      .onPost("/nfsExport/ajax/createQuickExportPlan")
      .replyOnce(200, { ...CREATE_QUICK_EXPORT_PLAN, planId: "2" })
      .onPost("/nfsExport/ajax/createFullExportPlan?planId=1")
      .replyOnce(410)
      .onPost("/nfsExport/ajax/createFullExportPlan?planId=2")
      .replyOnce(200, CREATE_FULL_EXPORT_PLAN);
    render(
      <ExportFileStore
        nfsConfig={{
          maxFileSizeInMB: 1,
          excludedFileExtensions: "",
          includeNfsFiles: false,
        }}
        exportSelection={{
          type: "selection",
          exportTypes: [],
          exportNames: [],
          exportIds: [],
        }}
        exportConfig={{
          archiveType: "pdf",
          repository: false,
          fileStores: true,
          allVersions: false,
          repoData: [],
        }}
        updateFilters={() => {}}
        validator={mkValidator()}
      />,
    );

    await user.click(await screen.findByRole("button", { name: "workspace:export.fileStore.scan.scanButton" }));
    const failedAlert = await screen.findByRole("alert");
    expect(within(failedAlert).getByText("workspace:export.fileStore.scan.planExpiredCheckFailed")).toBeVisible();

    await user.click(
      within(failedAlert).getByRole("button", { name: "workspace:export.fileStore.scan.retryCheckButton" }),
    );
    expect(
      within(await screen.findByRole("alert")).getByText("workspace:export.fileStore.scan.planExpired"),
    ).toBeVisible();

    await user.click(await screen.findByRole("button", { name: "workspace:export.fileStore.scan.scanButton" }));
    expect(mockAxios.history.post.at(-1)?.url).toBe("/nfsExport/ajax/createFullExportPlan?planId=2");
    expect(
      within(await screen.findByRole("dialog")).getByText("workspace:export.fileStore.scan.dialogTitle"),
    ).toBeVisible();
  });
});
