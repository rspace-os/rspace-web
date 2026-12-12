import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import MockAdapter from "axios-mock-adapter";
import { describe, expect, test } from "vitest";
import axios from "@/common/axios";
import ConfirmProvider from "@/components/ConfirmProvider";
import ExportFileStore, { useFileStoreExportConfirmation } from "../ExportFileStore";
import type { ExportForm } from "../exportForm";
import CREATE_QUICK_EXPORT_PLAN from "./createQuickExportPlan.json";
import WithExportForm from "./WithExportForm";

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
          <WithExportForm
            values={{
              nfsConfig: {
                maxFileSizeInMB: 1,
                excludedFileExtensions: "",
                includeNfsFiles: false,
              },
              exportSelection: {
                type: "selection",
                exportTypes: [],
                exportNames: [],
                exportIds: [],
              },
              exportDetails: { maxLinkLevel: 1, archiveType: "html", description: "", allVersions: false },
            }}
          >
            {(form) => <ExportFileStore form={form} />}
          </WithExportForm>,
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
          <WithExportForm
            values={{
              nfsConfig: {
                maxFileSizeInMB: 1,
                excludedFileExtensions: "",
                includeNfsFiles: false,
              },
              exportSelection: {
                type: "selection",
                exportTypes: [],
                exportNames: [],
                exportIds: [],
              },
              exportDetails: { maxLinkLevel: 1, archiveType: "html", description: "", allVersions: false },
            }}
          >
            {(form) => <ExportFileStore form={form} />}
          </WithExportForm>,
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
          <WithExportForm
            values={{
              nfsConfig: {
                maxFileSizeInMB: 1,
                excludedFileExtensions: "",
                includeNfsFiles: false,
              },
              exportSelection: {
                type: "selection",
                exportTypes: [],
                exportNames: [],
                exportIds: [],
              },
              exportDetails: { maxLinkLevel: 1, archiveType: "html", description: "", allVersions: false },
            }}
          >
            {(form) => <ExportFileStore form={form} />}
          </WithExportForm>,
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
  test("A scan answered after the pane has closed does not write into the form.", async () => {
    let answer!: () => void;
    mockAxios.onPost("/nfsExport/ajax/createQuickExportPlan").reply(
      () =>
        new Promise((resolve) => {
          answer = () => resolve([200, CREATE_QUICK_EXPORT_PLAN]);
        }),
    );
    const formRef: { current: ExportForm | null } = { current: null };
    const pane = (showPane: boolean) => (
      <WithExportForm formRef={formRef}>{(form) => showPane && <ExportFileStore form={form} />}</WithExportForm>
    );
    const { rerender } = render(pane(true));
    await waitFor(() => expect(answer).toBeDefined());

    rerender(pane(false));
    await act(async () => {
      answer();
      await new Promise((resolve) => setTimeout(resolve, 0));
    });

    expect(formRef.current?.state.values.fileStoreScan.totalFilesFound).toBe(0);
  });

  test("A scan that finishes while the user confirms exporting without one is still checked against the size limit.", async () => {
    const user = userEvent.setup();
    const formRef: { current: ExportForm | null } = { current: null };
    const ConfirmExportButton = ({ form }: { form: ExportForm }) => {
      const confirmFileStoreExport = useFileStoreExportConfirmation(form);
      return <button type="button" aria-label="Export" onClick={() => void confirmFileStoreExport()} />;
    };
    render(
      <ConfirmProvider>
        <WithExportForm formRef={formRef}>{(form) => <ConfirmExportButton form={form} />}</WithExportForm>
      </ConfirmProvider>,
    );
    await user.click(screen.getByRole("button", { name: "Export" }));
    const confirmation = await screen.findByRole("dialog");
    expect(within(confirmation).getByText("workspace:export.fileStore.validation.scanNotPerformed")).toBeVisible();

    act(() => {
      formRef.current?.setFieldValue("fileStoreScan", (scan) => ({
        ...scan,
        scanResultsPresent: true,
        scanResultsTotalFileSize: 2048,
        maxArchiveSizeBytes: 1024,
        currentlyAllowedArchiveSizeBytes: 1024,
      }));
    });
    await user.click(
      within(confirmation).getByRole("button", { name: "workspace:export.fileStore.validation.proceedButton" }),
    );

    expect(await screen.findByText(/export\.fileStore\.validation\.exceedsGlobalLimit/)).toBeVisible();
  });
});
