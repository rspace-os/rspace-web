import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import fc, { type Arbitrary } from "fast-check";
import { observable, runInAction } from "mobx";
import { HttpResponse, http } from "msw/http";
import type React from "react";
import { beforeEach, describe, expect, test, vi } from "vitest";
import { mkValidator } from "../../util/Validator";
import ExportRepo from "../ExportRepo";
import funders from "./funders.json";
import repoList from "./repoList.json";
import zenodoRepoList from "./zenodoRepoList.json";
import "@/__tests__/__mocks__/matchMedia";
import { expectAccessible } from "@/__tests__/accessibility";
import { renderWithRealI18n } from "@/__tests__/helpers/realI18n";
import { server } from "@/__tests__/mswServer";
import type { Plan } from "@/eln-dmp-integration/linkedPlan";
import appsEn from "@/modules/common/i18n/locales/en-US/apps.json";
import commonEn from "@/modules/common/i18n/locales/en-US/common.json";
import workspaceEn from "@/modules/common/i18n/locales/en-US/workspace.json";
import { buildRepositoryConfig } from "../repositories/buildRepositoryConfig";
import { DEFAULT_REPOSITORY_FORM, type Repo, type RepositoryForm } from "../repositories/common";

window.fetch = vi.fn(() =>
  Promise.resolve({
    status: 200,
    ok: true,
    json: () => Promise.resolve(funders),
  } as Response),
);
const props = {
  repoList: repoList.map((repo) => ({
    ...repo,
    repoCfg: -1,
  })),
  loadTags: vi.fn().mockResolvedValue(undefined),
};

/*
 * The export dialog owns the Repository step's answers. This stands in for it,
 * holding them in an observable that outlives the step being unmounted.
 */
const mkDialogForm = (answers: Partial<RepositoryForm> = {}) => {
  const form = observable<RepositoryForm>({ ...DEFAULT_REPOSITORY_FORM, ...answers });
  const onFormChange = (changes: Partial<RepositoryForm>) => {
    runInAction(() => {
      Object.assign(form, changes);
    });
  };
  return { form, onFormChange };
};

const renderStep = (
  repos: Array<Repo>,
  {
    answers,
    validator = mkValidator(),
    renderer = render,
  }: {
    answers?: Partial<RepositoryForm>;
    validator?: ReturnType<typeof mkValidator>;
    renderer?: (ui: React.ReactElement) => unknown;
  } = {},
) => {
  const { form, onFormChange } = mkDialogForm(answers);
  const ui = () => (
    <ExportRepo
      repoList={repos}
      form={form}
      onFormChange={onFormChange}
      validator={validator}
      loadTags={props.loadTags}
    />
  );
  const rendered = renderer(ui());
  return { form, validator, ui, rendered, request: () => buildRepositoryConfig(form, repos) };
};
const sentPlans = (request: () => ReturnType<typeof buildRepositoryConfig>) => request()?.selectedDMPs;

describe("ExportRepo", () => {
  beforeEach(() => {
    props.loadTags.mockClear();
  });

  test("Should display selection message", async () => {
    renderStep(props.repoList);
    await waitFor(() => {
      expect(props.loadTags).toHaveBeenCalled();
    });
    expect(screen.getByText("workspace:export.repositories.choiceLabel")).toBeInTheDocument();
  });
  test("Should display repository list with two repositories", async () => {
    renderStep(props.repoList);
    await waitFor(() => {
      expect(props.loadTags).toHaveBeenCalled();
    });
    expect(screen.getByText("Repository 1")).toBeInTheDocument();
    expect(screen.getByText("Repository 2")).toBeInTheDocument();
  });

  test("Should have first repository in list selected", async () => {
    renderStep(props.repoList);
    await waitFor(() => {
      expect(props.loadTags).toHaveBeenCalled();
    });
    const repo1RadioButton = screen.getByTestId<HTMLInputElement>("radio-button-app.repo1");
    expect(repo1RadioButton).toBeChecked();
  });
  const arbListOfDMPs = (n: number): Arbitrary<Array<Plan>> =>
    fc.array(
      fc.record<Plan>({
        dmpUserInternalId: fc.nat(),
        dmpTitle: fc.string(),
        dmpId: fc.string(),
        platformName: fc.string(),
        writeBackStatus: fc.constantFrom("OK", "NOT_CONNECTED"),
      }),
      { maxLength: n, minLength: n },
    );
  const arbSetOfIndexes = (min: number, max: number): Arbitrary<Set<number>> =>
    fc
      .uniqueArray(fc.nat(max - 1), { minLength: min, maxLength: max })

      .map((arr) => new Set(arr));
  test(
    "If chosen repository is Zenodo and more than 1 DMP is selected then a warning should be shown.",
    async () => {
      await fc.assert(
        fc
          .asyncProperty(
            // limit of 10 DMPs is set to cap memory usage
            fc
              .integer({ min: 2, max: 10 })
              .chain((n) => fc.tuple<[Set<number>, Array<Plan>]>(arbSetOfIndexes(2, n), arbListOfDMPs(n)))
              .filter(([, linkedDMPs]) => {
                const ids = new Set(linkedDMPs.map((dmp) => dmp.dmpUserInternalId));
                return ids.size === linkedDMPs.length;
              }),
            async ([indexes, linkedDMPs]) => {
              const user = userEvent.setup();
              const generatedRepoList = [{ ...zenodoRepoList[0], linkedDMPs, repoCfg: -1 }];
              renderStep(generatedRepoList);
              await waitFor(() => {
                expect(props.loadTags).toHaveBeenCalled();
              });
              const repoChoice = await screen.findByRole("radiogroup", {
                name: "workspace:export.repositories.labels.choice",
              });
              expect(
                await within(repoChoice).findByRole("radio", {
                  name: "Zenodo",
                }),
              ).toBeChecked();
              await user.click(
                await screen.findByRole("checkbox", {
                  name: "workspace:export.repositories.dmp.associateLabel",
                }),
              );

              const dmpTable = await screen.findByRole("table");
              const checkboxes = await within(dmpTable).findAllByRole("checkbox", {
                name: "apps:dmpIntegrations.dialog.selectPlanLabel",
              });
              for (const [index, checkbox] of checkboxes.entries()) {
                if (indexes.has(index)) await user.click(checkbox);
              }
              expect(await screen.findByRole("alert")).toHaveTextContent(
                "workspace:export.repositories.dmp.zenodoLimit",
              );
            },
          )
          .beforeEach(() => {
            cleanup();
            props.loadTags.mockClear();
          }),
        { numRuns: 1 },
      );
    },
    30 * 1000,
  );
  test("Zenodo's placeholder people and subject do not leak into Dataverse, also after Back and Next.", async () => {
    const user = userEvent.setup();
    server.use(
      http.get("/directory/ajax/subject", () =>
        HttpResponse.json({ fullName: "Test User", email: "test@example.com" }),
      ),
    );
    const zenodoThenDataverse = [
      { ...zenodoRepoList[0], linkedDMPs: zenodoRepoList[0].linkedDMPs as Array<Plan>, repoCfg: -1 },
      { ...repoList[0], repoName: "app.dataverse", displayName: "Dataverse", repoCfg: -1 },
    ];
    const validator = mkValidator();
    const { form, ui, rendered } = renderStep(zenodoThenDataverse, { validator });
    const switchFromZenodoToDataverse = async () => {
      await user.click(screen.getByRole("radio", { name: "Zenodo" }));
      // Title and description are valid, so only Dataverse's missing subject can fail validation.
      await user.clear(screen.getByRole("textbox", { name: "workspace:export.repositories.common.title" }));
      await user.type(screen.getByRole("textbox", { name: "workspace:export.repositories.common.title" }), "Title");
      await user.clear(screen.getByRole("textbox", { name: "workspace:export.repositories.common.description" }));
      await user.type(
        screen.getByRole("textbox", { name: "workspace:export.repositories.common.description" }),
        "Description",
      );
      await user.click(screen.getByRole("radio", { name: "Dataverse" }));
      // The current user is the default author and contact.
      expect(await screen.findAllByText(/^Test User - /)).toHaveLength(2);
      expect(screen.queryByText(/DUMMY_VALUE/)).not.toBeInTheDocument();
      expect(JSON.stringify(buildRepositoryConfig(form, zenodoThenDataverse))).not.toContain("DUMMY_VALUE");
      await expect(validator.isValid()).resolves.toBe(false);
    };

    await switchFromZenodoToDataverse();

    // Back then Next unmounts the step and mounts it again with the dialog's answers.
    (rendered as ReturnType<typeof render>).unmount();
    render(ui());
    await switchFromZenodoToDataverse();
  });

  test("asks for a subject again after switching to a repository that does not list the chosen one", async () => {
    const user = userEvent.setup();
    const repos = [
      { ...repoList[0], repoName: "app.dataverse", displayName: "Dataverse", repoCfg: -1 },
      {
        ...repoList[0],
        repoName: "app.figshare",
        displayName: "Figshare",
        subjects: [{ id: null, name: "Chemistry", parentSubject: null }],
        repoCfg: -1,
      },
    ];
    const { validator, request } = renderStep(repos, {
      answers: {
        title: "Survey data",
        description: "Survey data",
        subject: "History",
        // seeded, so the repository forms do not look up the current user
        authors: [{ uniqueName: "user user", email: "user@user.com", type: "Author" }],
        contacts: [{ uniqueName: "user user", email: "user@user.com", type: "Contact" }],
      },
    });
    await expect(validator.isValid()).resolves.toBe(true);

    await user.click(screen.getByRole("radio", { name: "Figshare" }));

    await expect(validator.isValid()).resolves.toBe(false);
    expect(request()?.meta.subject).toBe("");
  });

  describe("Plans sent with the export", () => {
    const plans: Array<Plan> = [
      {
        dmpUserInternalId: 1,
        dmpTitle: "Soil survey plan",
        dmpId: "plan-1",
        platformName: "DMPTool",
        writeBackStatus: "OK",
      },
      {
        dmpUserInternalId: 2,
        dmpTitle: "River survey plan",
        dmpId: "plan-2",
        platformName: "DMPTool",
        writeBackStatus: "OK",
      },
    ];
    const renderWithPlans = async (selectedPlans: Array<number> = []) => {
      const user = userEvent.setup();
      const step = renderStep([{ ...zenodoRepoList[0], linkedDMPs: plans, repoCfg: -1 }], {
        answers: {
          selectedPlans,
          linkDMP: selectedPlans.length > 0,
          title: "Survey data",
          description: "Survey data",
          subject: "Mathematics",
        },
        renderer: (ui) =>
          renderWithRealI18n(ui, {
            resources: { workspace: workspaceEn, apps: appsEn, common: commonEn },
            defaultNS: "workspace",
          }),
      });
      await step.rendered;
      const associateSwitch = await screen.findByRole("checkbox", {
        name: "Associate export with a Data Management Plans (DMPs)",
      });
      return { user, request: step.request, associateSwitch, validator: step.validator };
    };
    const tick = (user: ReturnType<typeof userEvent.setup>, title: string) =>
      user.click(screen.getByRole("checkbox", { name: `Select plan: ${title}` }));

    test("sends a plan ticked as the last action", async () => {
      const { user, request, associateSwitch } = await renderWithPlans();
      await user.click(associateSwitch);
      await user.click(screen.getByRole("checkbox", { name: "Select plan: River survey plan" }));
      expect(sentPlans(request)).toEqual([2]);
    });

    test("sends no plans after the association switch is turned off", async () => {
      const { user, request, associateSwitch } = await renderWithPlans();
      await user.click(associateSwitch);
      await user.click(screen.getByRole("checkbox", { name: "Select plan: River survey plan" }));
      expect(sentPlans(request)).toEqual([2]);
      await user.click(associateSwitch);
      expect(sentPlans(request)).toEqual([]);
    });

    test("sends the earlier ticks again after the association switch is turned off and on", async () => {
      const { user, request, associateSwitch } = await renderWithPlans();
      await user.click(associateSwitch);
      await tick(user, "River survey plan");
      await user.click(associateSwitch);
      await user.click(associateSwitch);
      expect(screen.getByRole("checkbox", { name: "Select plan: River survey plan" })).toBeChecked();
      expect(sentPlans(request)).toEqual([2]);
    });

    test("sends only the plan still ticked after another is unticked", async () => {
      const { user, request, associateSwitch } = await renderWithPlans();
      await user.click(associateSwitch);
      await tick(user, "Soil survey plan");
      await tick(user, "River survey plan");
      await tick(user, "Soil survey plan");
      expect(sentPlans(request)).toEqual([2]);
    });

    test("blocks a Zenodo export with two plans ticked", async () => {
      const { user, associateSwitch, validator } = await renderWithPlans();
      await user.click(associateSwitch);
      await tick(user, "Soil survey plan");
      await tick(user, "River survey plan");
      expect(await validator.isValid()).toBe(false);
    });

    test("lets a Zenodo export continue with two plans ticked once the association switch is off", async () => {
      const { user, request, associateSwitch, validator } = await renderWithPlans();
      await user.click(associateSwitch);
      await tick(user, "Soil survey plan");
      await tick(user, "River survey plan");
      await user.click(associateSwitch);
      expect(await validator.isValid()).toBe(true);
      expect(sentPlans(request)).toEqual([]);
    });

    test("shows the switch and ticked plans held by the dialog when the step is opened", async () => {
      const { associateSwitch } = await renderWithPlans([2]);
      expect(associateSwitch).toBeChecked();
      expect(screen.getByRole("checkbox", { name: "Select plan: River survey plan" })).toBeChecked();
      expect(screen.getByRole("checkbox", { name: "Select plan: Soil survey plan" })).not.toBeChecked();
    });

    const renderThreeRepos = async () => {
      const user = userEvent.setup();
      const withPlans = (repoName: string, displayName: string) => ({
        ...repoList[0],
        repoName,
        displayName,
        linkedDMPs: plans,
        repoCfg: -1,
      });
      const step = renderStep(
        [
          withPlans("app.dryad", "Dryad"),
          withPlans("app.dataverse", "Dataverse"),
          { ...zenodoRepoList[0], linkedDMPs: plans, repoCfg: -1 },
        ],
        {
          answers: {
            title: "Survey data",
            description: "Survey data",
            subject: "Mathematics",
            // seeded, so Dryad and Dataverse do not look up the current user
            authors: [{ uniqueName: "user user", email: "user@user.com", type: "Author" }],
            contacts: [{ uniqueName: "user user", email: "user@user.com", type: "Contact" }],
          },
          renderer: (ui) =>
            renderWithRealI18n(ui, {
              resources: { workspace: workspaceEn, apps: appsEn, common: commonEn },
              defaultNS: "workspace",
            }),
        },
      );
      await step.rendered;
      const associateSwitch = await screen.findByRole("checkbox", {
        name: "Associate export with a Data Management Plans (DMPs)",
      });
      return { user, request: step.request, associateSwitch, validator: step.validator };
    };

    test("still sends plans ticked on Dryad after switching to Dataverse", async () => {
      const { user, request, associateSwitch } = await renderThreeRepos();
      await user.click(associateSwitch);
      await tick(user, "Soil survey plan");
      await tick(user, "River survey plan");
      await user.click(screen.getByRole("radio", { name: "Dataverse" }));
      expect(sentPlans(request)).toEqual([1, 2]);
    });

    test("blocks the export and explains the limit after switching to Zenodo with two plans ticked", async () => {
      const { user, validator } = await renderThreeRepos();
      await user.click(screen.getByRole("radio", { name: "Dataverse" }));
      await user.click(screen.getByRole("checkbox", { name: "Associate export with a Data Management Plans (DMPs)" }));
      await tick(user, "Soil survey plan");
      await tick(user, "River survey plan");
      await user.click(screen.getByRole("radio", { name: "Zenodo" }));
      expect(await validator.isValid()).toBe(false);
      expect(screen.getByText("Only one DMP can be associated with an export to Zenodo.")).toBeVisible();
    });

    test("does not send a remembered plan that is no longer listed", async () => {
      const { user, request } = await renderWithPlans([2, 99]);
      await tick(user, "Soil survey plan");
      expect(sentPlans(request)).toEqual([2, 1]);
    });

    test("does not block a Zenodo export with one listed plan and one remembered plan no longer listed", async () => {
      const { validator } = await renderWithPlans([2, 99]);
      expect(await validator.isValid()).toBe(true);
      expect(screen.queryByText("Only one DMP can be associated with an export to Zenodo.")).not.toBeInTheDocument();
    });
  });

  describe("Digital Commons Data", () => {
    const renderDigitalCommonsData = async (linkedDMPs: Array<Plan>) => {
      const user = userEvent.setup();
      const repo = {
        ...zenodoRepoList[0],
        repoName: "app.digitalCommonsData",
        displayName: "Digital Commons Data",
        linkedDMPs,
        repoCfg: -1,
      };
      const step = renderStep([repo], {
        renderer: (ui) =>
          renderWithRealI18n(ui, {
            resources: { workspace: workspaceEn, apps: appsEn, common: commonEn },
            defaultNS: "workspace",
          }),
      });
      const { baseElement } = (await step.rendered) as ReturnType<typeof render>;
      const request = step.request;
      await user.click(
        await screen.findByRole("checkbox", {
          name: "Associate export with a Data Management Plans (DMPs)",
        }),
      );
      return { user, baseElement, request, table: await screen.findByRole("table") };
    };

    test("sends a ticked plan with the export", async () => {
      const { user, request, table } = await renderDigitalCommonsData([
        {
          dmpUserInternalId: 1,
          dmpTitle: "Soil survey plan",
          dmpId: "plan-1",
          platformName: "DMPTool",
          writeBackStatus: "OK",
        },
      ]);
      await user.click(within(table).getByRole("checkbox", { name: "Select plan: Soil survey plan" }));
      expect(sentPlans(request)).toEqual([1]);
    });

    test("lists a plan on a connected platform without a warning", async () => {
      const { table } = await renderDigitalCommonsData([
        {
          dmpUserInternalId: 1,
          dmpTitle: "Soil survey plan",
          dmpId: "plan-1",
          platformName: "DMPTool",
          writeBackStatus: "OK",
        },
      ]);
      expect(
        within(table).getByRole("checkbox", { name: "Select plan: Soil survey plan" }),
      ).not.toHaveAccessibleDescription();
      expect(within(table).queryByText(/is not connected/)).not.toBeInTheDocument();
    });

    test("warns that a plan on a platform the user has not connected will not be updated, and still lets it be ticked", async () => {
      const { user, table } = await renderDigitalCommonsData([
        {
          dmpUserInternalId: 1,
          dmpTitle: "Soil survey plan",
          dmpId: "plan-1",
          platformName: "DMPonline",
          writeBackStatus: "NOT_CONNECTED",
        },
      ]);
      const checkbox = within(table).getByRole("checkbox", { name: "Select plan: Soil survey plan" });
      expect(checkbox).toHaveAccessibleDescription("DMPonline is not connected, so this plan will not be updated.");
      expect(checkbox).toBeEnabled();
      await user.click(checkbox);
      expect(checkbox).toBeChecked();
    });

    test.each([
      ["PLATFORM_OFF", "DMPTool", "DMPTool is switched off, so this plan will not be updated."],
      [
        "NOT_SUPPORTED",
        "DSW / FAIR Wizard",
        "RSpace cannot yet update plans on DSW / FAIR Wizard, so this plan will not be updated.",
      ],
      ["UNKNOWN_SOURCE", "", "RSpace does not know which service this plan came from, so it will not be updated."],
    ] as const)(
      "warns when a plan's status is %s, and still sends it when ticked",
      async (writeBackStatus, platformName, warning) => {
        const { user, request, table } = await renderDigitalCommonsData([
          { dmpUserInternalId: 1, dmpTitle: "Soil survey plan", dmpId: "plan-1", platformName, writeBackStatus },
        ]);
        const checkbox = within(table).getByRole("checkbox", { name: "Select plan: Soil survey plan" });
        expect(checkbox).toHaveAccessibleDescription(warning);
        await user.click(checkbox);
        expect(sentPlans(request)).toEqual([1]);
      },
    );

    test("has no accessibility violations when a plan's platform is not connected", async () => {
      const { baseElement } = await renderDigitalCommonsData([
        {
          dmpUserInternalId: 1,
          dmpTitle: "Soil survey plan",
          dmpId: "plan-1",
          platformName: "DMPonline",
          writeBackStatus: "NOT_CONNECTED",
        },
      ]);
      await expectAccessible(baseElement);
    });

    test("describes only the checkbox of the plan whose platform is not connected", async () => {
      const { table } = await renderDigitalCommonsData([
        {
          dmpUserInternalId: 1,
          dmpTitle: "Soil survey plan",
          dmpId: "plan-1",
          platformName: "DMPTool",
          writeBackStatus: "OK",
        },
        {
          dmpUserInternalId: 2,
          dmpTitle: "River survey plan",
          dmpId: "plan-2",
          platformName: "DMPonline",
          writeBackStatus: "NOT_CONNECTED",
        },
      ]);
      const connected = within(table).getByRole("checkbox", { name: "Select plan: Soil survey plan" });
      const notConnected = within(table).getByRole("checkbox", { name: "Select plan: River survey plan" });
      expect(connected).not.toHaveAttribute("aria-describedby");
      expect(notConnected).toHaveAccessibleDescription("DMPonline is not connected, so this plan will not be updated.");
    });
  });
});
