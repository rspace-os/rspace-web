import { describe, expect, onTestFinished, test, vi } from "vitest";
import "@/__tests__/__mocks__/matchMedia";
import "@/__tests__/__mocks__/muiTransitions";
import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import MockAdapter from "axios-mock-adapter";
import fc from "fast-check";
import type React from "react";
import { useState } from "react";
import { createRealI18nWrapper } from "@/__tests__/helpers/realI18n";
import { silenceConsole } from "@/__tests__/helpers/silenceConsole";
import axios from "@/common/axios";
import commonEn from "@/modules/common/i18n/locales/en-US/common.json";
import workspaceEn from "@/modules/common/i18n/locales/en-US/workspace.json";
import Alerts from "../../components/Alerts/Alerts";
import type { ExportSelection } from "../common";
import ExportDialog from "../ExportDialog";
import CREATE_QUICK_EXPORT_PLAN from "./createQuickExportPlan.json";

vi.mock("@/modules/common/hooks/auth", () => ({
  useOauthTokenQuery: () => ({ data: "test-token" }),
}));

vi.mock("@/modules/raid/queries", () => ({
  useRaidIntegrationInfoAjaxQuery: () => ({
    data: { success: true, data: { enabled: false } },
  }),
}));

vi.mock("@/modules/share/queries", () => ({
  useCommonGroupsShareListingQuery: () => ({ data: new Map() }),
}));

window.fetch = vi.fn(() =>
  Promise.resolve({
    status: 200,
    ok: true,
    json: () => Promise.resolve({}),
  } as Response),
);

const mockAxios = new MockAdapter(axios);
const arbUserSelection = fc.record<{
  type: "user";
  username: string;
  exportIds: Array<string>;
}>({
  type: fc.constant("user"),
  username: fc.string({ minLength: 1 }),
  exportIds: fc.constant([]),
});
const arbGroupSelection = fc.record<{
  type: "group";
  groupId: string;
  groupName: string;
  exportIds: Array<string>;
}>({
  type: fc.constant("group"),
  groupId: fc.string({ minLength: 1 }),
  groupName: fc.string({ minLength: 1 }),
  exportIds: fc.constant([]),
});
const arbDocumentSelection = (args: { max?: number } = {}) =>
  fc.integer({ min: 1, max: args.max ?? 20 }).chain((n) =>
    fc.record<{
      type: "selection";
      exportTypes: Array<"MEDIA_FILE" | "NOTEBOOK" | "NORMAL" | "FOLDER">;
      exportNames: Array<string>;
      exportIds: Array<string>;
    }>({
      type: fc.constant("selection"),
      exportTypes: fc.array(fc.constantFrom("MEDIA_FILE", "NOTEBOOK", "NORMAL", "FOLDER"), {
        minLength: n,
        maxLength: n,
      }),
      exportNames: fc.array(fc.string({ minLength: 1 }), {
        minLength: n,
        maxLength: n,
      }),
      exportIds: fc.array(fc.string({ minLength: 1 }), {
        minLength: n,
        maxLength: n,
      }),
    }),
  );
type RenderExportDialogArgs = {
  allowFileStores?: boolean;
  RealI18nWrapper?: React.ComponentType<{ children: React.ReactNode }>;
};

function renderExportDialog({ allowFileStores, RealI18nWrapper }: RenderExportDialogArgs = {}): {
  setProps: (props: { selection: ExportSelection; open: boolean }) => void;
} {
  // biome-ignore lint/suspicious/noImplicitAnyLet: initial biome migration
  let setProps;
  const Wrapper = () => {
    const [open, setOpen] = useState(false);
    const [selection, setSelection] = useState<ExportSelection>({
      type: "selection",
      exportTypes: [],
      exportNames: [],
      exportIds: [],
    });
    setProps = ({ selection: s, open: o }: { selection: ExportSelection; open: boolean }) => {
      setSelection(s);
      setOpen(o);
    };
    const dialog = (
      <Alerts>
        <ExportDialog exportSelection={selection} open={open} allowFileStores={allowFileStores ?? false} />
      </Alerts>
    );
    return RealI18nWrapper ? <RealI18nWrapper>{dialog}</RealI18nWrapper> : dialog;
  };
  render(<Wrapper />);
  if (!setProps) throw new Error("setProps is not initialised");
  return { setProps };
}

async function renderExportDialogWithRealI18n({ allowFileStores }: { allowFileStores?: boolean } = {}) {
  const RealI18nWrapper = await createRealI18nWrapper({
    resources: { common: commonEn, workspace: workspaceEn },
    defaultNS: "workspace",
  });
  return renderExportDialog({ allowFileStores, RealI18nWrapper });
}

/*
 * In cimode, i18n renders the untranslated key (e.g.
 * "workspace:export.format.pdf.pageSize.a4") rather than the real page size
 * text, so tests must match against the key's lowercase suffix rather than
 * the API's uppercase pageSize value ("A4"/"LETTER").
 */
const PAGE_SIZE_KEY_SUFFIX: Record<string, string> = { A4: "a4", LETTER: "letter" };

/*
 * From the format step of an XML export, through its options, to the Repository
 * step. Next stays on screen between steps, so wait for each step to show
 * before pressing it again.
 */
async function nextToRepositoryStep(user: ReturnType<typeof userEvent.setup>) {
  await user.click(screen.getByRole("button", { name: "common:actions.next" }));
  await screen.findByText("workspace:export.format.htmlXml.includeLinksLabel");
  await user.click(screen.getByRole("button", { name: "common:actions.next" }));
  await screen.findByRole("radiogroup", { name: "workspace:export.repositories.labels.choice" });
}

describe("ExportDialog", () => {
  mockAxios.onGet("deploymentproperties/ajax/property").reply(200, true);
  test("Should be renderable", () => {
    render(
      <ExportDialog
        exportSelection={{
          type: "selection",
          exportTypes: [],
          exportNames: [],
          exportIds: [],
        }}
        open={false}
        allowFileStores={true}
      />,
    );
    expect(true).toBe(true);
  });
  describe("Validations should be enforced.", () => {
    describe("Exporting with filestores links", () => {
      test("but without being logged in should show a warning.", async () => {
        const user = userEvent.setup();
        mockAxios
          .onPost("/nfsExport/ajax/createQuickExportPlan")

          .reply(200, { ...CREATE_QUICK_EXPORT_PLAN });
        const { setProps } = await renderExportDialogWithRealI18n({ allowFileStores: true });
        act(() => {
          setProps({
            open: true,
            selection: {
              type: "selection",
              exportTypes: ["NORMAL"],
              exportNames: ["foo"],
              exportIds: ["1"],
            },
          });
        });
        await user.click(
          screen.getByRole("radio", {
            name: (name) => name.startsWith(".ZIP bundle containing .HTML files"),
          }),
        );
        await user.click(screen.getByRole("checkbox", { name: "Include filestore links" }));

        await user.click(screen.getByRole("button", { name: "Next" }));
        await waitFor(() => {
          expect(screen.getByText("Should linked RSpace documents be included in export?")).toBeVisible();
        });

        await user.click(screen.getByRole("button", { name: "Next" }));
        await waitFor(() => {
          expect(screen.getByText("Exported content contains 1 filestore link from 1 File System.")).toBeVisible();
        });

        await user.click(screen.getByRole("button", { name: "Export" }));
        await waitFor(() => {
          expect(
            within(screen.getByRole("dialog")).getByText(
              "You are not logged into all required File Systems and some filestore links won't be exported. Do you want to proceed without logging in?",
            ),
          ).toBeVisible();
        });
      });
      test("but without scanning should show a warning.", async () => {
        const user = userEvent.setup();
        /*
         * Here, we're setting loggedAs on the mocked samba file system because
         * the scanning warning is only shown if the user is logged in,
         * otherwise the logged in warning above takes precedence.
         */
        mockAxios.onPost("/nfsExport/ajax/createQuickExportPlan").reply(200, {
          ...CREATE_QUICK_EXPORT_PLAN,
          foundFileSystems: [
            {
              ...CREATE_QUICK_EXPORT_PLAN.foundFileSystems[0],
              loggedAs: "sambatest",
            },
          ],
        });
        const { setProps } = await renderExportDialogWithRealI18n({ allowFileStores: true });
        act(() => {
          setProps({
            open: true,
            selection: {
              type: "selection",
              exportTypes: ["NORMAL"],
              exportNames: ["foo"],
              exportIds: ["1"],
            },
          });
        });
        await user.click(
          screen.getByRole("radio", {
            name: (name) => name.startsWith(".ZIP bundle containing .HTML files"),
          }),
        );
        await user.click(screen.getByRole("checkbox", { name: "Include filestore links" }));

        await user.click(screen.getByRole("button", { name: "Next" }));
        await waitFor(() => {
          expect(screen.getByText("Should linked RSpace documents be included in export?")).toBeVisible();
        });

        await user.click(screen.getByRole("button", { name: "Next" }));
        await waitFor(() => {
          expect(screen.getByText("Exported content contains 1 filestore link from 1 File System.")).toBeVisible();
        });
        await waitFor(() => {
          expect(screen.getByText("You are logged into all File Systems referenced by filestore links.")).toBeVisible();
        });

        await user.click(screen.getByRole("button", { name: "Export" }));
        await waitFor(() => {
          expect(
            within(screen.getByRole("dialog")).getByText(
              "You have not performed links availability scan. We strongly recommend running it, as it will report any potential problems with accessing filestore link. Do you want to proceed without running the scan?",
            ),
          ).toBeVisible();
        });
      });
    });
  });
  describe("Controlled vocabulary terms", () => {
    // passes on its own, fails when run together
    test("Tags should be pre-populated from the tags on the documents", async () => {
      const user = userEvent.setup();
      mockAxios.onGet("/repository/ajax/repo/uiConfig").reply(200, [
        {
          repoName: "app.zenodo",
          subjects: [],
          license: {
            licenseRequired: true,
            otherLicensePermitted: false,
            licenses: [
              {
                licenseDefinition: {
                  url: "https://creativecommons.org/publicdomain/zero/1.0/",
                  name: "CC-0",
                },
                defaultLicense: null,
              },
            ],
          },
          otherProperties: [],
          linkedDMPs: null,
          options: {
            ZENODO_USER_TOKEN: "************************************************************",
          },
          displayName: "Zenodo",
        },
      ]);
      mockAxios.onPost("/export/ajax/exportRecordTagsPdfsAndDocs").reply(200, {
        data: [
          "BT-20 cell__RSP_EXTONT_URL_DELIM__http:__rspactags_forsl____rspactags_forsl__purl.obolibrary.org__rspactags_forsl__obo__rspactags_forsl__BTO_0001466__RSP_EXTONT_NAME_DELIM__test__RSP_EXTONT_VERSION_DELIM__1",
        ],
        error: null,
        success: true,
        errorMsg: null,
      });
      const { setProps } = renderExportDialog();
      act(() => {
        setProps({
          open: true,
          selection: {
            type: "selection",
            exportTypes: ["NORMAL"],
            exportNames: ["foo"],
            exportIds: ["1"],
          },
        });
      });

      await user.click(
        await screen.findByRole("radio", {
          name: (name) => name.startsWith("workspace:export.format.chooser.formats.pdfHeading"),
        }),
      );
      const repositorySwitch = screen.getByRole("checkbox", {
        name: "workspace:export.format.chooser.exportToRepository",
      });
      // the switch stays disabled until the list of repositories has loaded
      await waitFor(() => expect(repositorySwitch).toBeEnabled());
      await user.click(repositorySwitch);

      await user.click(screen.getByRole("button", { name: "common:actions.next" }));
      await screen.findByRole("textbox", { name: "workspace:export.format.pdf.name" });
      await user.click(screen.getByRole("button", { name: "common:actions.next" }));
      await screen.findByRole("radio", { name: "Zenodo" });
      expect(await screen.findByRole("button", { name: "BT-20 cell" })).toBeVisible();
    });
  });
  describe("Completing the export, makes the right call to /export/ajax/exportArchive", () => {
    mockAxios.onGet("/repository/ajax/repo/uiConfig").reply(200, []);
    mockAxios.onGet("/export/ajax/defaultPDFConfig").reply(200, { data: { pageSize: "A4" } });
    mockAxios
      .onPost("/export/ajax/exportArchive")
      .reply(
        200,
        "Your export generation request has been submitted to the server. RSpace will notify you when the export is ready.",
      );
    test("allVersions is set by the version switch.", async () => {
      const user = userEvent.setup();
      await fc.assert(
        fc.asyncProperty(fc.boolean(), async (setAllVersionsSwitch) => {
          mockAxios.resetHistory();
          const { setProps } = renderExportDialog({ allowFileStores: true });
          act(() => {
            setProps({
              open: true,
              selection: {
                type: "selection",
                exportTypes: ["NORMAL"],
                exportNames: ["foo"],
                exportIds: ["1"],
              },
            });
          });
          await user.click(
            screen.getByRole("radio", {
              name: (name) => name.startsWith("workspace:export.format.chooser.formats.xmlHeading"),
            }),
          );
          if (setAllVersionsSwitch) {
            await user.click(
              await screen.findByRole("checkbox", {
                name: "workspace:export.format.chooser.includeAllVersions",
              }),
            );
          }
          const nextButton = screen.getByRole("button", { name: "common:actions.next" });
          await waitFor(() => expect(nextButton).toBeEnabled());
          await user.click(nextButton);
          const exportButton = await screen.findByRole("button", {
            name: "common:actions.export",
          });
          await user.click(exportButton);
          await waitFor(() => {
            expect(
              screen.getByText(
                "Your export generation request has been submitted to the server. RSpace will notify you when the export is ready.",
              ),
            ).toBeVisible();
          });
          expect(mockAxios.history.post.length).toBe(1);
          expect(JSON.parse(mockAxios.history.post[0].data).exportConfig.allVersions).toBe(setAllVersionsSwitch);
          expect(JSON.parse(mockAxios.history.post[0].data).exportConfig.archiveType).toBe("xml");
        }),
        { numRuns: 1 },
      );
    });
    test("Default page size checkbox should be sent.", async () => {
      mockAxios.onGet("/export/ajax/defaultPDFConfig").reply(200, { data: { pageSize: "A4" } });
      mockAxios
        .onPost("/export/ajax/export")
        .reply(
          200,
          "Your export generation request has been submitted to the server. RSpace will notify you when the export is ready.",
        );
      const user = userEvent.setup();
      const { setProps } = await renderExportDialogWithRealI18n();
      act(() => {
        setProps({
          open: true,
          selection: {
            type: "selection",
            exportTypes: ["NORMAL"],
            exportNames: ["foo"],
            exportIds: ["1"],
          },
        });
      });
      await user.click(await screen.findByRole("radio", { name: (name) => name.startsWith(".DOC file") }));
      await user.click(screen.getByRole("button", { name: "Next" }));
      await waitFor(() => expect(screen.getByRole("combobox")).toBeVisible());
      await user.click(screen.getByRole("combobox"));
      await user.click(screen.getByRole("option", { name: "Letter" }));
      await user.click(screen.getByRole("checkbox", { name: "Set LETTER as default." }));

      mockAxios.resetHistory();
      await user.click(screen.getByRole("button", { name: "Export" }));
      await waitFor(() => {
        expect(
          screen.getByText(
            "Your export generation request has been submitted to the server. RSpace will notify you when the export is ready.",
          ),
        ).toBeVisible();
      });
      expect(mockAxios.history.post.length).toBe(1);
      expect(JSON.parse(mockAxios.history.post[0].data).exportConfig.setPageSizeAsDefault).toBe(true);
      expect(JSON.parse(mockAxios.history.post[0].data).exportConfig.pageSize).toBe("LETTER");
    });
    test("The PDF export name is validated as it is edited.", async () => {
      mockAxios.onPost("/export/ajax/export").reply(200, "PDF export submitted");
      mockAxios.resetHistory();
      const user = userEvent.setup();
      const { setProps } = renderExportDialog();
      act(() => {
        setProps({
          open: true,
          selection: { type: "selection", exportTypes: ["NORMAL"], exportNames: ["foo"], exportIds: ["1"] },
        });
      });
      await user.click(
        screen.getByRole("radio", {
          name: (name) => name.startsWith("workspace:export.format.chooser.formats.pdfHeading"),
        }),
      );
      await user.click(screen.getByRole("button", { name: "common:actions.next" }));
      const name = await screen.findByRole("textbox", { name: "workspace:export.format.pdf.name" });
      await user.clear(name);
      await user.type(name, "ab");

      await user.click(screen.getByRole("button", { name: "common:actions.export" }));
      expect(name).toBeInTheDocument();
      expect(mockAxios.history.post).toHaveLength(0);

      await user.type(name, "c");
      await user.click(screen.getByRole("button", { name: "common:actions.export" }));
      await waitFor(() => {
        expect(mockAxios.history.post).toHaveLength(1);
      });
      expect(JSON.parse(mockAxios.history.post[0].data as string).exportConfig.exportName).toBe("abc");
    });
    test.each([
      ["app.zenodo", "Zenodo"],
      ["app.digitalCommonsData", "Digital Commons Data"],
    ])(
      "%s deposits still send the placeholder people and subject the backend requires.",
      async (repoName, displayName) => {
        mockAxios.onGet("/repository/ajax/repo/uiConfig").reply(200, [
          {
            repoName,
            displayName,
            subjects: [],
            license: {
              licenseRequired: true,
              otherLicensePermitted: false,
              licenses: [
                {
                  licenseDefinition: { url: "https://creativecommons.org/publicdomain/zero/1.0/", name: "CC-0" },
                  defaultLicense: null,
                },
              ],
            },
            otherProperties: [],
            linkedDMPs: null,
          },
        ]);
        mockAxios.onPost("/export/ajax/exportRecordTagsArchive").reply(200, { data: [] });
        // A failed export skips the success handler's state reset, which would otherwise race the closing transition
        // of a dialog this test wrapper keeps open. Only the request body matters here.
        mockAxios.onPost("/export/ajax/exportArchive").reply(500, "Export failed");
        onTestFinished(silenceConsole(["log"], ["Request failed with status code 500"]));
        mockAxios.resetHistory();
        const user = userEvent.setup();
        const { setProps } = renderExportDialog();
        act(() => {
          setProps({
            open: true,
            selection: { type: "selection", exportTypes: ["NORMAL"], exportNames: ["foo"], exportIds: ["1"] },
          });
        });
        await user.click(
          screen.getByRole("radio", {
            name: (name) => name.startsWith("workspace:export.format.chooser.formats.xmlHeading"),
          }),
        );
        await user.click(screen.getByRole("checkbox", { name: "workspace:export.format.chooser.exportToRepository" }));
        await nextToRepositoryStep(user);
        await screen.findByRole("radio", { name: displayName });
        await user.type(screen.getByRole("textbox", { name: "workspace:export.repositories.common.title" }), "Title");
        await user.type(
          screen.getByRole("textbox", { name: "workspace:export.repositories.common.description" }),
          "Description",
        );
        await user.click(screen.getByRole("button", { name: "common:actions.export" }));

        await waitFor(() => {
          expect(mockAxios.history.post.some(({ url }) => url === "/export/ajax/exportArchive")).toBe(true);
        });
        const exportRequest = mockAxios.history.post.find(({ url }) => url === "/export/ajax/exportArchive");
        const { repositoryConfig } = JSON.parse(exportRequest?.data as string);
        expect(repositoryConfig.appName).toBe(repoName);
        expect(repositoryConfig.meta).toMatchObject({
          title: "Title",
          description: "Description",
          subject: "DUMMY_VALUE",
          authors: [{ uniqueName: "DUMMY_VALUE", email: "DUMMY_VALUE@example.com", type: "Author" }],
          contacts: [{ uniqueName: "DUMMY_VALUE", email: "DUMMY_VALUE@example.com", type: "Contact" }],
        });
      },
    );
    test("A DMP selected after the other metadata is sent with the export.", async () => {
      mockAxios.onGet("/repository/ajax/repo/uiConfig").reply(200, [
        {
          repoName: "app.zenodo",
          displayName: "Zenodo",
          subjects: [],
          license: {
            licenseRequired: true,
            otherLicensePermitted: false,
            licenses: [
              {
                licenseDefinition: { url: "https://creativecommons.org/publicdomain/zero/1.0/", name: "CC-0" },
                defaultLicense: null,
              },
            ],
          },
          otherProperties: [],
          linkedDMPs: [{ dmpUserInternalId: 7, dmpTitle: "Data management plan", dmpId: "dmp-7" }],
        },
      ]);
      mockAxios.onPost("/export/ajax/exportRecordTagsArchive").reply(200, { data: [] });
      // A failed export skips the success handler's state reset, which would otherwise race the closing transition
      // of a dialog this test wrapper keeps open. Only the request body matters here.
      mockAxios.onPost("/export/ajax/exportArchive").reply(500, "Export failed");
      onTestFinished(silenceConsole(["log"], ["Request failed with status code 500"]));
      mockAxios.resetHistory();
      const user = userEvent.setup();
      const { setProps } = renderExportDialog();
      act(() => {
        setProps({
          open: true,
          selection: { type: "selection", exportTypes: ["NORMAL"], exportNames: ["foo"], exportIds: ["1"] },
        });
      });
      await user.click(
        screen.getByRole("radio", {
          name: (name) => name.startsWith("workspace:export.format.chooser.formats.xmlHeading"),
        }),
      );
      const repositorySwitch = screen.getByRole("checkbox", {
        name: "workspace:export.format.chooser.exportToRepository",
      });
      // the switch stays disabled until the list of repositories has loaded
      await waitFor(() => expect(repositorySwitch).toBeEnabled());
      await user.click(repositorySwitch);
      await user.click(screen.getByRole("button", { name: "common:actions.next" }));
      await user.click(await screen.findByRole("button", { name: "common:actions.next" }));
      await screen.findByRole("radio", { name: "Zenodo" });
      await user.type(screen.getByRole("textbox", { name: "workspace:export.repositories.common.title" }), "Title");
      await user.type(
        screen.getByRole("textbox", { name: "workspace:export.repositories.common.description" }),
        "Description",
      );
      await user.click(screen.getByRole("checkbox", { name: "workspace:export.repositories.dmp.associateLabel" }));
      await user.click(
        within(screen.getByRole("table")).getByRole("checkbox", {
          name: "apps:dmpIntegrations.dialog.selectPlanLabel",
        }),
      );
      await user.click(screen.getByRole("button", { name: "common:actions.export" }));

      await waitFor(() => {
        expect(mockAxios.history.post.some(({ url }) => url === "/export/ajax/exportArchive")).toBe(true);
      });
      const exportRequest = mockAxios.history.post.find(({ url }) => url === "/export/ajax/exportArchive");
      expect(JSON.parse(exportRequest?.data as string).repositoryConfig.selectedDMPs).toEqual([7]);
    });

    test("A DMP selected and then unassociated is not sent with the export.", async () => {
      mockAxios.onGet("/repository/ajax/repo/uiConfig").reply(200, [
        {
          repoName: "app.zenodo",
          displayName: "Zenodo",
          subjects: [],
          license: {
            licenseRequired: true,
            otherLicensePermitted: false,
            licenses: [
              {
                licenseDefinition: { url: "https://creativecommons.org/publicdomain/zero/1.0/", name: "CC-0" },
                defaultLicense: null,
              },
            ],
          },
          otherProperties: [],
          linkedDMPs: [{ dmpUserInternalId: 7, dmpTitle: "Data management plan", dmpId: "dmp-7" }],
        },
      ]);
      mockAxios.onPost("/export/ajax/exportRecordTagsArchive").reply(200, { data: [] });
      // A failed export skips the success handler's state reset, which would otherwise race the closing transition
      // of a dialog this test wrapper keeps open. Only the request body matters here.
      mockAxios.onPost("/export/ajax/exportArchive").reply(500, "Export failed");
      onTestFinished(silenceConsole(["log"], ["Request failed with status code 500"]));
      mockAxios.resetHistory();
      const user = userEvent.setup();
      const { setProps } = renderExportDialog();
      act(() => {
        setProps({
          open: true,
          selection: { type: "selection", exportTypes: ["NORMAL"], exportNames: ["foo"], exportIds: ["1"] },
        });
      });
      await user.click(
        screen.getByRole("radio", {
          name: (name) => name.startsWith("workspace:export.format.chooser.formats.xmlHeading"),
        }),
      );
      const repositorySwitch = screen.getByRole("checkbox", {
        name: "workspace:export.format.chooser.exportToRepository",
      });
      // the switch stays disabled until the list of repositories has loaded
      await waitFor(() => expect(repositorySwitch).toBeEnabled());
      await user.click(repositorySwitch);
      await user.click(screen.getByRole("button", { name: "common:actions.next" }));
      await user.click(await screen.findByRole("button", { name: "common:actions.next" }));
      await screen.findByRole("radio", { name: "Zenodo" });
      await user.type(screen.getByRole("textbox", { name: "workspace:export.repositories.common.title" }), "Title");
      await user.type(
        screen.getByRole("textbox", { name: "workspace:export.repositories.common.description" }),
        "Description",
      );
      await user.click(screen.getByRole("checkbox", { name: "workspace:export.repositories.dmp.associateLabel" }));
      await user.click(
        within(screen.getByRole("table")).getByRole("checkbox", {
          name: "apps:dmpIntegrations.dialog.selectPlanLabel",
        }),
      );
      await user.click(screen.getByRole("checkbox", { name: "workspace:export.repositories.dmp.associateLabel" }));
      await user.click(screen.getByRole("button", { name: "common:actions.export" }));

      await waitFor(() => {
        expect(mockAxios.history.post.some(({ url }) => url === "/export/ajax/exportArchive")).toBe(true);
      });
      const exportRequest = mockAxios.history.post.find(({ url }) => url === "/export/ajax/exportArchive");
      expect(JSON.parse(exportRequest?.data as string).repositoryConfig.selectedDMPs).toEqual([]);
    });
  });
  describe("The Repository step keeps its answers after leaving and returning", () => {
    const CC0 = {
      licenseDefinition: { url: "https://creativecommons.org/publicdomain/zero/1.0/", name: "CC-0" },
      defaultLicense: null,
    };
    const CC_BY = {
      licenseDefinition: { url: "https://creativecommons.org/licenses/by/4.0/", name: "CC-BY" },
      defaultLicense: null,
    };
    const plan = {
      dmpUserInternalId: 7,
      dmpTitle: "Soil survey plan",
      dmpId: "plan-7",
      platformName: "DMPTool",
      writeBackStatus: "OK",
    };
    const mkRepo = (repoName: string, displayName: string, licenses = [CC0, CC_BY]) => ({
      repoName,
      displayName,
      subjects: [{ id: null, name: "Mathematics", parentSubject: null }],
      license: { licenseRequired: true, otherLicensePermitted: false, licenses },
      otherProperties: [],
      linkedDMPs: [plan],
      repoCfg: -1,
    });
    const DATAVERSE = {
      ...mkRepo("app.dataverse", "Dataverse"),
      options: {
        "1": {
          _label: "Main",
          metadataLanguages: [
            { title: "English", locale: "en" },
            { title: "French", locale: "fr" },
          ],
        },
      },
    };

    const SELECTION: ExportSelection = {
      type: "selection",
      exportTypes: ["NORMAL"],
      exportNames: ["foo"],
      exportIds: ["1"],
    };
    let reopenDialog: () => void = () => {};

    const chooseXmlWithRepositoryExport = async (user: ReturnType<typeof userEvent.setup>) => {
      await user.click(
        await screen.findByRole("radio", {
          name: (name) => name.startsWith("workspace:export.format.chooser.formats.xmlHeading"),
        }),
      );
      await user.click(screen.getByRole("checkbox", { name: "workspace:export.format.chooser.exportToRepository" }));
      await nextToRepositoryStep(user);
    };

    const openRepositoryStep = async (repos: Array<unknown>) => {
      mockAxios.onGet("/repository/ajax/repo/uiConfig").reply(200, repos);
      mockAxios.onGet("/directory/ajax/subject").reply(200, { fullName: "Test User", email: "test@example.com" });
      // A failed export skips the success handler's state reset, which would otherwise race the closing transition
      // of a dialog this test wrapper keeps open. Only the request body matters here.
      mockAxios.onPost("/export/ajax/exportArchive").reply(500, "Export failed");
      onTestFinished(silenceConsole(["log"], ["Request failed with status code 500"]));
      mockAxios.resetHistory();
      const user = userEvent.setup();
      const { setProps } = renderExportDialog();
      act(() => {
        setProps({ open: true, selection: SELECTION });
      });
      reopenDialog = () => {
        act(() => {
          setProps({ open: false, selection: SELECTION });
        });
        act(() => {
          setProps({ open: true, selection: SELECTION });
        });
      };
      await chooseXmlWithRepositoryExport(user);
      return user;
    };

    const leaveAndReturn = async (user: ReturnType<typeof userEvent.setup>) => {
      await user.click(screen.getByRole("button", { name: "common:actions.back" }));
      await waitFor(() => {
        expect(
          screen.queryByRole("radiogroup", { name: "workspace:export.repositories.labels.choice" }),
        ).not.toBeInTheDocument();
      });
      await user.click(screen.getByRole("button", { name: "common:actions.next" }));
      await screen.findByRole("radiogroup", { name: "workspace:export.repositories.labels.choice" });
    };

    const choose = async (user: ReturnType<typeof userEvent.setup>, field: string, option: string) => {
      await user.click(screen.getByRole("combobox", { name: field }));
      await user.click(await screen.findByRole("option", { name: option }));
    };

    const submittedRepositoryConfig = async (user: ReturnType<typeof userEvent.setup>) => {
      await user.click(screen.getByRole("button", { name: "common:actions.export" }));
      await waitFor(() => {
        expect(mockAxios.history.post.some(({ url }) => url === "/export/ajax/exportArchive")).toBe(true);
      });
      const exportRequest = mockAxios.history.post.find(({ url }) => url === "/export/ajax/exportArchive");
      return JSON.parse(exportRequest?.data as string).repositoryConfig;
    };

    const fillDataverseRequiredFields = async (user: ReturnType<typeof userEvent.setup>) => {
      await user.type(screen.getByRole("textbox", { name: "workspace:export.repositories.common.title" }), "Title");
      await user.type(
        screen.getByRole("textbox", { name: "workspace:export.repositories.common.description" }),
        "Description",
      );
      await choose(user, "workspace:export.repositories.dataverse.subject", "Mathematics");
      await screen.findAllByText(/^Test User/);
    };

    test("a non-default Dataverse licence is still shown and is submitted after editing the title", async () => {
      mockAxios.onPost("/export/ajax/exportRecordTagsArchive").reply(200, { data: [] });
      const user = await openRepositoryStep([DATAVERSE]);
      await fillDataverseRequiredFields(user);
      await choose(user, "workspace:export.repositories.dataverse.license", "CC-BY");

      await leaveAndReturn(user);

      expect(
        screen.getByRole("combobox", { name: "workspace:export.repositories.dataverse.license" }),
      ).toHaveTextContent("CC-BY");
      await user.type(screen.getByRole("textbox", { name: "workspace:export.repositories.common.title" }), " v2");
      const repositoryConfig = await submittedRepositoryConfig(user);
      expect(repositoryConfig.appName).toBe("app.dataverse");
      expect(repositoryConfig.meta).toMatchObject({
        title: "Title v2",
        licenseName: "CC-BY",
        licenseUrl: "https://creativecommons.org/licenses/by/4.0/",
      });
    });

    test("the Dataverse metadata language and ticked plans are still shown and are submitted", async () => {
      mockAxios.onPost("/export/ajax/exportRecordTagsArchive").reply(200, { data: [] });
      const user = await openRepositoryStep([DATAVERSE]);
      await fillDataverseRequiredFields(user);
      await choose(user, "workspace:export.repositories.dataverse.metadataLanguageLabel", "French");
      await user.click(screen.getByRole("checkbox", { name: "workspace:export.repositories.dmp.associateLabel" }));
      await user.click(screen.getByRole("checkbox", { name: "apps:dmpIntegrations.dialog.selectPlanLabel" }));

      await leaveAndReturn(user);

      expect(
        screen.getByRole("combobox", { name: "workspace:export.repositories.dataverse.metadataLanguageLabel" }),
      ).toHaveTextContent("French");
      expect(screen.getByRole("checkbox", { name: "apps:dmpIntegrations.dialog.selectPlanLabel" })).toBeChecked();
      const repositoryConfig = await submittedRepositoryConfig(user);
      expect(repositoryConfig.selectedDMPs).toEqual([7]);
      expect(repositoryConfig.meta.otherProperties).toEqual({ metadataLanguage: "fr" });
    });

    describe("Dryad", () => {
      const DRYAD = mkRepo("app.dryad", "Dryad");
      const NSF = { name: "National Science Foundation" };

      const fillDryad = async (user: ReturnType<typeof userEvent.setup>) => {
        mockAxios.onGet("https://api.crossref.org/funders").reply(200, { message: { items: [NSF] } });
        await user.type(screen.getByRole("textbox", { name: "workspace:export.repositories.common.title" }), "Title");
        await user.type(
          screen.getByRole("textbox", { name: "workspace:export.repositories.dryad.abstract" }),
          "Abstract",
        );
        await choose(user, "workspace:export.repositories.dryad.researchDomain", "Mathematics");
        await choose(user, "workspace:export.repositories.dryad.license", "CC-BY");
        await user.type(
          screen.getByRole("combobox", { name: "workspace:export.repositories.dryad.grantingOrg" }),
          "Nat",
        );
        await user.click(await screen.findByRole("option", { name: NSF.name }));
        await screen.findAllByText(/^Test User/);
      };

      test("title, abstract, research domain, licence and funder are still shown and are submitted", async () => {
        mockAxios.onPost("/export/ajax/exportRecordTagsArchive").reply(200, { data: [] });
        const user = await openRepositoryStep([DRYAD]);
        await fillDryad(user);

        await leaveAndReturn(user);

        expect(screen.getByRole("textbox", { name: "workspace:export.repositories.common.title" })).toHaveValue(
          "Title",
        );
        await user.type(screen.getByRole("textbox", { name: "workspace:export.repositories.common.title" }), " v2");
        expect(screen.getByRole("textbox", { name: "workspace:export.repositories.dryad.abstract" })).toHaveValue(
          "Abstract",
        );
        expect(
          screen.getByRole("combobox", { name: "workspace:export.repositories.dryad.researchDomain" }),
        ).toHaveTextContent("Mathematics");
        expect(screen.getByRole("combobox", { name: "workspace:export.repositories.dryad.license" })).toHaveTextContent(
          "CC-BY",
        );
        expect(screen.getByRole("combobox", { name: "workspace:export.repositories.dryad.grantingOrg" })).toHaveValue(
          NSF.name,
        );
        const repositoryConfig = await submittedRepositoryConfig(user);
        expect(repositoryConfig.meta).toMatchObject({
          title: "Title v2",
          description: "Abstract",
          subject: "Mathematics",
          licenseName: "CC-BY",
          otherProperties: { funder: JSON.stringify(NSF) },
        });
      });

      test("a Dataverse metadata language and a Dryad funder are both kept when switching between them", async () => {
        mockAxios.onPost("/export/ajax/exportRecordTagsArchive").reply(200, { data: [] });
        const user = await openRepositoryStep([DATAVERSE, DRYAD]);
        await fillDataverseRequiredFields(user);
        await choose(user, "workspace:export.repositories.dataverse.metadataLanguageLabel", "French");
        await user.click(screen.getByRole("radio", { name: "Dryad" }));
        await fillDryad(user);

        await user.click(screen.getByRole("radio", { name: "Dataverse - Main" }));

        expect(
          screen.getByRole("combobox", { name: "workspace:export.repositories.dataverse.metadataLanguageLabel" }),
        ).toHaveTextContent("French");
        const repositoryConfig = await submittedRepositoryConfig(user);
        expect(repositoryConfig.meta.otherProperties).toEqual({ metadataLanguage: "fr" });
      });

      test("a new funder search over a chosen funder keeps the typed text and shows the results", async () => {
        mockAxios.onPost("/export/ajax/exportRecordTagsArchive").reply(200, { data: [] });
        const user = await openRepositoryStep([DRYAD]);
        await fillDryad(user);
        mockAxios
          .onGet("https://api.crossref.org/funders")
          .reply(200, { message: { items: [{ name: "Wellcome Trust" }] } });

        const funderInput = screen.getByRole("combobox", { name: "workspace:export.repositories.dryad.grantingOrg" });
        await user.tripleClick(funderInput);
        await user.keyboard("Wel");

        expect(await screen.findByRole("option", { name: "Wellcome Trust" })).toBeVisible();
        expect(funderInput).toHaveValue("Wel");
      });

      test("clearing the funder removes it, so Export is blocked until a funder is chosen again", async () => {
        mockAxios.onPost("/export/ajax/exportRecordTagsArchive").reply(200, { data: [] });
        const user = await openRepositoryStep([DRYAD]);
        await fillDryad(user);

        await user.clear(screen.getByRole("combobox", { name: "workspace:export.repositories.dryad.grantingOrg" }));
        await user.click(screen.getByRole("button", { name: "common:actions.export" }));
        await waitFor(() => {
          expect(
            screen.getByRole("combobox", { name: "workspace:export.repositories.dryad.grantingOrg" }),
          ).toBeInvalid();
        });
        expect(mockAxios.history.post.some(({ url }) => url === "/export/ajax/exportArchive")).toBe(false);
      });
    });

    describe("Tags", () => {
      const ZENODO = mkRepo("app.zenodo", "Zenodo", [CC0]);
      // each tag value gets its own ontology term, as distinct record tags do
      const tagResponse = (value: string) => ({
        data: [
          `${value}__RSP_EXTONT_URL_DELIM__http:__rspactags_forsl____rspactags_forsl__purl.obolibrary.org__rspactags_forsl__obo__rspactags_forsl__${value.replace(/\W/g, "_")}__RSP_EXTONT_NAME_DELIM__test__RSP_EXTONT_VERSION_DELIM__1`,
        ],
      });
      const fillZenodo = async (user: ReturnType<typeof userEvent.setup>) => {
        await user.type(screen.getByRole("textbox", { name: "workspace:export.repositories.common.title" }), "Title");
        await user.type(
          screen.getByRole("textbox", { name: "workspace:export.repositories.common.description" }),
          "Description",
        );
      };
      const delayedReply = () => {
        let release: () => void = () => {};
        const reply = new Promise<[number, unknown]>((resolve) => {
          release = () => resolve([200, tagResponse("BT-20 cell")]);
        });
        return { reply: () => reply, release: () => release() };
      };

      test("an edited tag list is still the list submitted after leaving, returning and ticking a plan", async () => {
        mockAxios
          .onPost("/export/ajax/exportRecordTagsArchive")
          .reply(200, { data: [...tagResponse("BT-20 cell").data, ...tagResponse("HeLa").data] });
        const user = await openRepositoryStep([ZENODO]);
        await fillZenodo(user);
        await screen.findByRole("button", { name: "HeLa" });
        screen.getByRole("button", { name: "BT-20 cell" }).focus();
        await user.keyboard("{Backspace}");

        await leaveAndReturn(user);
        await user.click(screen.getByRole("checkbox", { name: "workspace:export.repositories.dmp.associateLabel" }));
        await user.click(screen.getByRole("checkbox", { name: "apps:dmpIntegrations.dialog.selectPlanLabel" }));

        expect(screen.getByRole("button", { name: "HeLa" })).toBeVisible();
        expect(screen.queryByRole("button", { name: "BT-20 cell" })).not.toBeInTheDocument();
        const repositoryConfig = await submittedRepositoryConfig(user);
        expect(repositoryConfig.selectedDMPs).toEqual([7]);
        expect(repositoryConfig.meta.tags).toEqual([expect.objectContaining({ value: "HeLa" })]);
      });

      test("cleared tags stay cleared after leaving and returning, and are not reloaded", async () => {
        mockAxios.onPost("/export/ajax/exportRecordTagsArchive").reply(200, tagResponse("BT-20 cell"));
        const user = await openRepositoryStep([ZENODO]);
        await fillZenodo(user);
        await screen.findByRole("button", { name: "BT-20 cell" });
        await user.click(screen.getByRole("button", { name: "workspace:export.repositories.tags.clearButton" }));

        await leaveAndReturn(user);

        expect(screen.queryByRole("button", { name: "BT-20 cell" })).not.toBeInTheDocument();
        const repositoryConfig = await submittedRepositoryConfig(user);
        expect(repositoryConfig.meta.tags).toEqual([]);
        expect(mockAxios.history.post.filter(({ url }) => url === "/export/ajax/exportRecordTagsArchive")).toHaveLength(
          1,
        );
      });

      describe("are loaded again after a change that alters them", () => {
        const ARCHIVE_TAGS = "/export/ajax/exportRecordTagsArchive";
        const PDF_TAGS = "/export/ajax/exportRecordTagsPdfsAndDocs";
        const tagRequests = (url: string) => mockAxios.history.post.filter((request) => request.url === url);

        const backToFormatOptions = async (user: ReturnType<typeof userEvent.setup>) => {
          await user.click(screen.getByRole("button", { name: "common:actions.back" }));
          await screen.findByText("workspace:export.format.htmlXml.includeLinksLabel");
        };

        const backToPdfRepositoryStep = async (user: ReturnType<typeof userEvent.setup>) => {
          await backToFormatOptions(user);
          await user.click(screen.getByRole("button", { name: "common:actions.back" }));
          await user.click(
            await screen.findByRole("radio", {
              name: (name) => name.startsWith("workspace:export.format.chooser.formats.pdfHeading"),
            }),
          );
          await user.click(screen.getByRole("button", { name: "common:actions.next" }));
          await screen.findByRole("textbox", { name: "workspace:export.format.pdf.name" });
          await user.click(screen.getByRole("button", { name: "common:actions.next" }));
          await screen.findByRole("radiogroup", { name: "workspace:export.repositories.labels.choice" });
        };

        test("switching all versions on reloads the tags", async () => {
          let requests = 0;
          mockAxios.onPost(ARCHIVE_TAGS).reply(() => [200, tagResponse(requests++ === 0 ? "BT-20 cell" : "HeLa")]);
          const user = await openRepositoryStep([ZENODO]);
          await screen.findByRole("button", { name: "BT-20 cell" });

          await backToFormatOptions(user);
          await user.click(screen.getByRole("button", { name: "common:actions.back" }));
          await user.click(
            await screen.findByRole("checkbox", { name: "workspace:export.format.chooser.includeAllVersions" }),
          );
          await nextToRepositoryStep(user);

          expect(await screen.findByRole("button", { name: "HeLa" })).toBeVisible();
          expect(screen.queryByRole("button", { name: "BT-20 cell" })).not.toBeInTheDocument();
          expect(tagRequests(ARCHIVE_TAGS)).toHaveLength(2);
        });

        test("raising the linked-documents depth reloads the tags, replacing tag edits", async () => {
          let requests = 0;
          mockAxios.onPost(ARCHIVE_TAGS).reply(() => [200, tagResponse(requests++ === 0 ? "BT-20 cell" : "HeLa")]);
          const user = await openRepositoryStep([ZENODO]);
          await screen.findByRole("button", { name: "BT-20 cell" });
          await user.click(screen.getByRole("button", { name: "workspace:export.repositories.tags.clearButton" }));

          await backToFormatOptions(user);
          await user.click(screen.getByRole("combobox"));
          await user.click(
            await screen.findByRole("option", { name: "workspace:export.format.htmlXml.depthInfinity" }),
          );
          await user.click(screen.getByRole("button", { name: "common:actions.next" }));

          expect(await screen.findByRole("button", { name: "HeLa" })).toBeVisible();
          await fillZenodo(user);
          const repositoryConfig = await submittedRepositoryConfig(user);
          expect(repositoryConfig.meta.tags).toEqual([expect.objectContaining({ value: "HeLa" })]);
          expect(tagRequests(ARCHIVE_TAGS)).toHaveLength(2);
        });

        test("changing the format reloads the tags from the other format's endpoint", async () => {
          mockAxios.onPost(ARCHIVE_TAGS).reply(200, tagResponse("BT-20 cell"));
          mockAxios.onPost(PDF_TAGS).reply(200, tagResponse("HeLa"));
          const user = await openRepositoryStep([ZENODO]);
          await screen.findByRole("button", { name: "BT-20 cell" });

          await backToPdfRepositoryStep(user);

          expect(await screen.findByRole("button", { name: "HeLa" })).toBeVisible();
          expect(screen.queryByRole("button", { name: "BT-20 cell" })).not.toBeInTheDocument();
          expect(tagRequests(PDF_TAGS)).toHaveLength(1);
        });

        test("a tag response that arrives after the format changed is ignored", async () => {
          const { reply, release } = delayedReply();
          mockAxios.onPost(ARCHIVE_TAGS).reply(reply);
          mockAxios.onPost(PDF_TAGS).reply(200, tagResponse("HeLa"));
          const user = await openRepositoryStep([ZENODO]);

          await backToPdfRepositoryStep(user);
          await screen.findByRole("button", { name: "HeLa" });
          await act(async () => {
            release();
            await reply();
          });

          expect(screen.queryByRole("button", { name: "BT-20 cell" })).not.toBeInTheDocument();
        });

        test("changing another option keeps the tag edits and sends no new tag request", async () => {
          mockAxios.onPost(ARCHIVE_TAGS).reply(200, tagResponse("BT-20 cell"));
          const user = await openRepositoryStep([ZENODO]);
          await screen.findByRole("button", { name: "BT-20 cell" });
          await user.click(screen.getByRole("button", { name: "workspace:export.repositories.tags.clearButton" }));

          await backToFormatOptions(user);
          await user.type(screen.getByRole("textbox", { name: "workspace:export.format.htmlXml.description" }), "x");
          await user.click(screen.getByRole("button", { name: "common:actions.next" }));
          await screen.findByRole("radiogroup", { name: "workspace:export.repositories.labels.choice" });

          expect(screen.queryByRole("button", { name: "BT-20 cell" })).not.toBeInTheDocument();
          expect(tagRequests(ARCHIVE_TAGS)).toHaveLength(1);
        });

        test("a failed tag request is sent again on the next visit, and its tags are submitted", async () => {
          onTestFinished(silenceConsole(["error"], ["Request failed with status code 500"]));
          let requests = 0;
          mockAxios
            .onPost(ARCHIVE_TAGS)
            .reply(() => (requests++ === 0 ? [500, "Tags failed"] : [200, tagResponse("HeLa")]));
          const user = await openRepositoryStep([ZENODO]);
          await waitFor(() => {
            expect(tagRequests(ARCHIVE_TAGS)).toHaveLength(1);
          });

          await leaveAndReturn(user);

          expect(await screen.findByRole("button", { name: "HeLa" })).toBeVisible();
          await fillZenodo(user);
          const repositoryConfig = await submittedRepositoryConfig(user);
          expect(repositoryConfig.meta.tags).toEqual([expect.objectContaining({ value: "HeLa" })]);
        });
      });

      describe("the warning about exporting before the tags loaded", () => {
        const EARLY_EXPORT_WARNING = "Exporting before the record tags finished loading";
        const earlyExportWarnings = (warn: { mock: { calls: Array<Array<unknown>> } }) =>
          warn.mock.calls.filter(([message]) => String(message).includes(EARLY_EXPORT_WARNING));

        test("is not logged when the Repository step opens", async () => {
          const warn = vi.spyOn(console, "warn");
          onTestFinished(() => warn.mockRestore());
          mockAxios.onPost("/export/ajax/exportRecordTagsArchive").reply(200, tagResponse("BT-20 cell"));
          await openRepositoryStep([ZENODO]);
          await screen.findByRole("button", { name: "BT-20 cell" });

          expect(earlyExportWarnings(warn)).toHaveLength(0);
        });

        test("is logged once when Export is pressed while the tags load, and no tags are sent", async () => {
          const warn = vi.spyOn(console, "warn").mockImplementation(() => {});
          onTestFinished(() => warn.mockRestore());
          const { reply } = delayedReply();
          mockAxios.onPost("/export/ajax/exportRecordTagsArchive").reply(reply);
          const user = await openRepositoryStep([ZENODO]);
          await fillZenodo(user);

          const repositoryConfig = await submittedRepositoryConfig(user);

          expect(repositoryConfig.meta.tags).toEqual([]);
          expect(earlyExportWarnings(warn)).toHaveLength(1);
        });
      });

      test("tags that arrive after the step was left are shown on return and submitted", async () => {
        const { reply, release } = delayedReply();
        mockAxios.onPost("/export/ajax/exportRecordTagsArchive").reply(reply);
        const user = await openRepositoryStep([ZENODO]);
        await fillZenodo(user);

        await user.click(screen.getByRole("button", { name: "common:actions.back" }));
        await act(async () => {
          release();
          await reply();
        });
        await user.click(screen.getByRole("button", { name: "common:actions.next" }));

        expect(await screen.findByRole("button", { name: "BT-20 cell" })).toBeVisible();
        expect(screen.getByRole("textbox", { name: "workspace:export.repositories.common.title" })).toHaveValue(
          "Title",
        );
        const repositoryConfig = await submittedRepositoryConfig(user);
        expect(repositoryConfig.meta.tags).toEqual([expect.objectContaining({ value: "BT-20 cell" })]);
      });

      test("switching repository export off while the tags load sends no repository part", async () => {
        const { reply, release } = delayedReply();
        mockAxios.onPost("/export/ajax/exportRecordTagsArchive").reply(reply);
        const user = await openRepositoryStep([ZENODO]);
        await fillZenodo(user);

        await user.click(screen.getByRole("button", { name: "common:actions.back" }));
        await screen.findByText("workspace:export.format.htmlXml.includeLinksLabel");
        await user.click(screen.getByRole("button", { name: "common:actions.back" }));
        await user.click(
          await screen.findByRole("checkbox", { name: "workspace:export.format.chooser.exportToRepository" }),
        );
        await act(async () => {
          release();
          await reply();
        });
        await user.click(screen.getByRole("button", { name: "common:actions.next" }));
        await screen.findByText("workspace:export.format.htmlXml.includeLinksLabel");

        expect(await submittedRepositoryConfig(user)).toEqual({});
      });

      test("tags that arrive while repository export is off are not shown or submitted once it is on again", async () => {
        const { reply, release } = delayedReply();
        let tagRequests = 0;
        mockAxios
          .onPost("/export/ajax/exportRecordTagsArchive")
          .reply(() => (tagRequests++ === 0 ? reply() : [200, tagResponse("HeLa")]));
        const user = await openRepositoryStep([ZENODO]);

        await user.click(screen.getByRole("button", { name: "common:actions.back" }));
        await screen.findByText("workspace:export.format.htmlXml.includeLinksLabel");
        await user.click(screen.getByRole("button", { name: "common:actions.back" }));
        const repositorySwitch = await screen.findByRole("checkbox", {
          name: "workspace:export.format.chooser.exportToRepository",
        });
        await user.click(repositorySwitch);
        await act(async () => {
          release();
          await reply();
        });
        await user.click(repositorySwitch);
        await nextToRepositoryStep(user);
        await screen.findByRole("button", { name: "HeLa" });

        expect(screen.queryByRole("button", { name: "BT-20 cell" })).not.toBeInTheDocument();
        await fillZenodo(user);
        const repositoryConfig = await submittedRepositoryConfig(user);
        expect(repositoryConfig.meta.tags).toEqual([expect.objectContaining({ value: "HeLa" })]);
      });
    });

    test("the chosen repository stays chosen when the refreshed list puts it at another position", async () => {
      const ZENODO = mkRepo("app.zenodo", "Zenodo", [CC0]);
      mockAxios.onPost("/export/ajax/exportRecordTagsArchive").reply(200, { data: [] });
      const user = await openRepositoryStep([DATAVERSE, ZENODO]);
      await user.click(screen.getByRole("radio", { name: "Zenodo" }));
      await user.type(screen.getByRole("textbox", { name: "workspace:export.repositories.common.title" }), "Title");
      await user.type(
        screen.getByRole("textbox", { name: "workspace:export.repositories.common.description" }),
        "Description",
      );

      mockAxios.onGet("/repository/ajax/repo/uiConfig").reply(200, [ZENODO, DATAVERSE]);
      await user.click(screen.getByRole("button", { name: "common:actions.back" }));
      await screen.findByText("workspace:export.format.htmlXml.includeLinksLabel");
      await user.click(screen.getByRole("button", { name: "common:actions.back" }));
      await screen.findByRole("checkbox", { name: "workspace:export.format.chooser.exportToRepository" });
      await waitFor(() => {
        expect(mockAxios.history.get.filter(({ url }) => url === "/repository/ajax/repo/uiConfig")).toHaveLength(2);
      });
      await nextToRepositoryStep(user);

      expect(screen.getByRole("radio", { name: "Zenodo" })).toBeChecked();
      const repositoryConfig = await submittedRepositoryConfig(user);
      expect(repositoryConfig.appName).toBe("app.zenodo");
    });

    test("a chosen repository that disappears from the refreshed list must be chosen again before Export", async () => {
      const ZENODO = mkRepo("app.zenodo", "Zenodo", [CC0]);
      mockAxios.onPost("/export/ajax/exportRecordTagsArchive").reply(200, { data: [] });
      const user = await openRepositoryStep([DATAVERSE, ZENODO]);
      await user.click(screen.getByRole("radio", { name: "Zenodo" }));
      await user.type(screen.getByRole("textbox", { name: "workspace:export.repositories.common.title" }), "Title");

      mockAxios.onGet("/repository/ajax/repo/uiConfig").reply(200, [DATAVERSE]);
      await user.click(screen.getByRole("button", { name: "common:actions.back" }));
      await screen.findByText("workspace:export.format.htmlXml.includeLinksLabel");
      await user.click(screen.getByRole("button", { name: "common:actions.back" }));
      await screen.findByRole("checkbox", { name: "workspace:export.format.chooser.exportToRepository" });
      await waitFor(() => {
        expect(mockAxios.history.get.filter(({ url }) => url === "/repository/ajax/repo/uiConfig")).toHaveLength(2);
      });
      await nextToRepositoryStep(user);

      expect(screen.getByRole("radio", { name: "Dataverse - Main" })).not.toBeChecked();

      await user.click(screen.getByRole("button", { name: "common:actions.back" }));
      await screen.findByText("workspace:export.format.htmlXml.includeLinksLabel");
      await user.click(screen.getByRole("button", { name: "common:actions.back" }));
      await screen.findByRole("checkbox", { name: "workspace:export.format.chooser.exportToRepository" });
      await waitFor(() => {
        expect(mockAxios.history.get.filter(({ url }) => url === "/repository/ajax/repo/uiConfig")).toHaveLength(3);
      });
      await nextToRepositoryStep(user);

      expect(screen.getByRole("radio", { name: "Dataverse - Main" })).not.toBeChecked();
      await user.click(screen.getByRole("button", { name: "common:actions.export" }));
      expect(screen.getByRole("radiogroup", { name: "workspace:export.repositories.labels.choice" })).toBeVisible();
      expect(mockAxios.history.post.some(({ url }) => url === "/export/ajax/exportArchive")).toBe(false);
    });

    test("closing the dialog and opening it again resets every answer", async () => {
      mockAxios.onPost("/export/ajax/exportRecordTagsArchive").reply(200, { data: [] });
      const user = await openRepositoryStep([DATAVERSE]);
      await fillDataverseRequiredFields(user);
      await choose(user, "workspace:export.repositories.dataverse.license", "CC-BY");

      await user.keyboard("{Escape}");
      await waitFor(() => {
        expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
      });
      reopenDialog();
      await chooseXmlWithRepositoryExport(user);

      expect(screen.getByRole("textbox", { name: "workspace:export.repositories.common.title" })).toHaveValue("");
      expect(screen.getByRole("textbox", { name: "workspace:export.repositories.common.description" })).toHaveValue("");
      expect(
        screen.getByRole("combobox", { name: "workspace:export.repositories.dataverse.license" }),
      ).toHaveTextContent("CC-0");
    });

    test.each([
      ["app.zenodo", "Zenodo"],
      ["app.digitalCommonsData", "Digital Commons Data"],
    ])("a licence kept from another repository is replaced by %s's first licence", async (repoName, displayName) => {
      mockAxios.onPost("/export/ajax/exportRecordTagsArchive").reply(200, { data: [] });
      const user = await openRepositoryStep([DATAVERSE, mkRepo(repoName, displayName, [CC0])]);
      await choose(user, "workspace:export.repositories.dataverse.license", "CC-BY");

      await leaveAndReturn(user);
      await user.click(screen.getByRole("radio", { name: displayName }));
      await user.type(screen.getByRole("textbox", { name: "workspace:export.repositories.common.title" }), "Title");
      await user.type(
        screen.getByRole("textbox", { name: "workspace:export.repositories.common.description" }),
        "Description",
      );

      const repositoryConfig = await submittedRepositoryConfig(user);
      expect(repositoryConfig.appName).toBe(repoName);
      expect(repositoryConfig.meta.licenseName).toBe("CC-0");
    });

    test("a licence chosen for one repository is sent after switching to another repository and back", async () => {
      mockAxios.onPost("/export/ajax/exportRecordTagsArchive").reply(200, { data: [] });
      const user = await openRepositoryStep([DATAVERSE, mkRepo("app.zenodo", "Zenodo", [CC0])]);
      await fillDataverseRequiredFields(user);
      await choose(user, "workspace:export.repositories.dataverse.license", "CC-BY");

      await user.click(screen.getByRole("radio", { name: "Zenodo" }));
      await user.click(screen.getByRole("radio", { name: "Dataverse - Main" }));

      expect(
        screen.getByRole("combobox", { name: "workspace:export.repositories.dataverse.license" }),
      ).toHaveTextContent("CC-BY");
      const repositoryConfig = await submittedRepositoryConfig(user);
      expect(repositoryConfig.meta.licenseName).toBe("CC-BY");
    });
  });
  describe("When the dialog is rendered it is passed a selection.", () => {
    mockAxios.onGet("/repository/ajax/repo/uiConfig").reply(200, []);
    describe("On the second page of the dialog the name field should be set accordingly.", () => {
      mockAxios.onGet("/export/ajax/defaultPDFConfig").reply(200, { data: { pageSize: "A4" } });
      describe("When the selected export type is PDF", () => {
        test("and the selection is a set of documents.", async () => {
          const user = userEvent.setup();
          await fc.assert(
            fc.asyncProperty(
              arbDocumentSelection().filter(({ exportTypes }) =>
                exportTypes.every((t) => t === "NORMAL" || t === "NOTEBOOK"),
              ),
              async (selection) => {
                const { setProps } = renderExportDialog();
                act(() => {
                  setProps({ open: true, selection });
                });
                await user.click(
                  screen.getByRole("radio", {
                    name: (name) => name.startsWith("workspace:export.format.chooser.formats.pdfHeading"),
                  }),
                );
                await user.click(screen.getByRole("button", { name: "common:actions.next" }));
                await waitFor(() => {
                  expect(screen.getByRole("textbox")).toBeVisible();
                });
                expect(screen.getByRole("textbox")).toHaveValue(selection.exportNames[0].trimStart());
              },
            ),
            { numRuns: 1 },
          );
        });
        test("and the selection is a group.", async () => {
          const user = userEvent.setup();
          await fc.assert(
            fc.asyncProperty(arbGroupSelection, async (selection) => {
              const { setProps } = await renderExportDialogWithRealI18n();
              act(() => {
                setProps({ open: true, selection });
              });
              await user.click(screen.getByRole("radio", { name: (name) => name.startsWith("PDF file") }));

              await user.click(screen.getByRole("button", { name: "Next" }));
              await waitFor(() => {
                expect(screen.getByRole("textbox")).toBeVisible();
              });
              expect(screen.getByRole("textbox")).toHaveValue(`${selection.groupName} - all work`);
            }),
            { numRuns: 1 },
          );
        });
        test("and the selection is a user.", async () => {
          const user = userEvent.setup();
          await fc.assert(
            fc.asyncProperty(arbUserSelection, async (selection) => {
              const { setProps } = await renderExportDialogWithRealI18n();
              act(() => {
                setProps({ open: true, selection });
              });
              await user.click(screen.getByRole("radio", { name: (name) => name.startsWith("PDF file") }));

              await user.click(screen.getByRole("button", { name: "Next" }));
              await waitFor(() => {
                expect(screen.getByRole("textbox")).toBeVisible();
              });
              expect(screen.getByRole("textbox")).toHaveValue(`${selection.username} - all work`);
            }),
            { numRuns: 1 },
          );
        });
      });
      describe("When the selected export type is DOC", () => {
        test("and the selection is a single document.", async () => {
          const user = userEvent.setup();
          mockAxios.onGet("deploymentproperties/ajax/property").reply(200, true);
          await fc.assert(
            fc.asyncProperty(
              arbDocumentSelection({ max: 1 }).filter(({ exportTypes }) => exportTypes.every((t) => t === "NORMAL")),
              async (selection) => {
                const { setProps } = renderExportDialog();
                act(() => {
                  setProps({ open: true, selection });
                });
                await user.click(
                  await screen.findByRole("radio", {
                    name: (name) => name.startsWith("workspace:export.format.chooser.formats.docHeading"),
                  }),
                );
                await user.click(screen.getByRole("button", { name: "common:actions.next" }));
                await waitFor(() => {
                  expect(screen.getByRole("textbox")).toBeVisible();
                });
                expect(screen.getByRole("textbox")).toHaveValue(selection.exportNames[0].trimStart());
              },
            ),
            { numRuns: 1 },
          );
        });
      });
    });
    describe("The page size displayed on the second page should be set by a call to /defaultPDFConfig", () => {
      test.each(["A4", "LETTER"])("PDF export: pageSize = %s", async (pageSize) => {
        const user = userEvent.setup();
        await fc.assert(
          fc.asyncProperty(
            arbDocumentSelection().filter(({ exportTypes }) =>
              exportTypes.every((t) => t === "NORMAL" || t === "NOTEBOOK"),
            ),
            async (selection) => {
              mockAxios
                .onGet("/export/ajax/defaultPDFConfig")

                .reply(200, { data: { pageSize } });
              const { setProps } = renderExportDialog();
              act(() => {
                setProps({ open: true, selection });
              });
              await user.click(
                await screen.findByRole("radio", {
                  name: (name) => name.startsWith("workspace:export.format.chooser.formats.pdfHeading"),
                }),
              );
              await user.click(screen.getByRole("button", { name: "common:actions.next" }));
              await waitFor(() => {
                const pageSizeLabel = screen.getByText("workspace:export.format.pdf.pageFormatLabel");
                if (!pageSizeLabel.parentElement) throw new Error("pageSizeLabel has no parent");
                expect(within(pageSizeLabel.parentElement).getByRole("combobox")).toHaveTextContent(
                  `workspace:export.format.pdf.pageSize.${PAGE_SIZE_KEY_SUFFIX[pageSize]}`,
                );
              });
            },
          ),
          { numRuns: 1 },
        );
      });
      test.each(["A4", "LETTER"])("DOC export: pageSize = %s", async (pageSize) => {
        const user = userEvent.setup();
        await fc.assert(
          fc.asyncProperty(
            arbDocumentSelection({ max: 1 }).filter(({ exportTypes }) => exportTypes.every((t) => t === "NORMAL")),
            async (selection) => {
              mockAxios
                .onGet("/export/ajax/defaultPDFConfig")

                .reply(200, { data: { pageSize } });
              const { setProps } = renderExportDialog();
              act(() => {
                setProps({ open: true, selection });
              });
              await user.click(
                await screen.findByRole("radio", {
                  name: (name) => name.startsWith("workspace:export.format.chooser.formats.docHeading"),
                }),
              );
              await user.click(screen.getByRole("button", { name: "common:actions.next" }));
              await waitFor(() => {
                expect(screen.getByRole("combobox")).toHaveTextContent(
                  `workspace:export.format.word.pageSize.${PAGE_SIZE_KEY_SUFFIX[pageSize]}`,
                );
              });
            },
          ),
          { numRuns: 1 },
        );
      });
    });
  });
});
