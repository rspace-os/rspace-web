import { type RenderResult, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { HttpResponse, http } from "msw/http";
import type React from "react";
import { beforeEach, describe, expect, test, vi } from "vitest";
import ExportRepo, { repositoryFormValidator } from "../ExportRepo";
import { DEFAULT_EXPORT_FORM_VALUES, type ExportForm } from "../exportForm";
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
import WithExportForm from "./WithExportForm";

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
 * The export dialog's form holds the Repository step's answers. This stands in
 * for the dialog, keeping the form while the step is unmounted and mounted
 * again, as Back then Next does.
 */
function DialogForm({
  repos,
  answers,
  showStep,
  formRef,
}: {
  repos: Array<Repo>;
  answers: Partial<RepositoryForm>;
  showStep: boolean;
  formRef: { current: ExportForm | null };
}) {
  return (
    <WithExportForm
      values={{
        exportConfig: { ...DEFAULT_EXPORT_FORM_VALUES.exportConfig, repository: true, repoData: repos },
        repositoryForm: { ...DEFAULT_REPOSITORY_FORM, ...answers },
      }}
      formRef={formRef}
    >
      {(form) => showStep && <ExportRepo form={form} errors={undefined} loadTags={props.loadTags} />}
    </WithExportForm>
  );
}

const renderStep = (
  repos: Array<Repo>,
  {
    answers = {},
    renderer = render,
  }: {
    answers?: Partial<RepositoryForm>;
    renderer?: (ui: React.ReactElement) => unknown;
  } = {},
) => {
  const formRef: { current: ExportForm | null } = { current: null };
  const ui = (showStep: boolean) => (
    <DialogForm repos={repos} answers={answers} showStep={showStep} formRef={formRef} />
  );
  const rendered = renderer(ui(true));
  const currentAnswers = () => {
    if (!formRef.current) throw new Error("The form is not rendered");
    return formRef.current.state.values.repositoryForm;
  };
  // passes when tapping Next on the step would move on
  const validator = {
    isValid: () => Promise.resolve(repositoryFormValidator(repos)({ value: currentAnswers() }) === undefined),
  };
  const remount = () => {
    const { rerender } = rendered as RenderResult;
    rerender(ui(false));
    rerender(ui(true));
  };
  return { validator, rendered, remount, request: () => buildRepositoryConfig(currentAnswers(), repos) };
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
    const { validator, remount, request } = renderStep(zenodoThenDataverse);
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
      expect(JSON.stringify(request())).not.toContain("DUMMY_VALUE");
      await expect(validator.isValid()).resolves.toBe(false);
    };

    await switchFromZenodoToDataverse();

    // Back then Next unmounts the step and mounts it again with the dialog's answers.
    remount();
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

    test("lets a Zenodo export with two plans ticked continue and sends both plans", async () => {
      const { user, request, associateSwitch, validator } = await renderWithPlans();
      await user.click(associateSwitch);
      await tick(user, "Soil survey plan");
      await tick(user, "River survey plan");
      expect(await validator.isValid()).toBe(true);
      expect(sentPlans(request)).toEqual([1, 2]);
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

    test("does not send a remembered plan that is no longer listed", async () => {
      const { user, request } = await renderWithPlans([2, 99]);
      await tick(user, "Soil survey plan");
      expect(sentPlans(request)).toEqual([2, 1]);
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

  test("Validation reads the latest answers and marks the fields that fail it.", async () => {
    const user = userEvent.setup();
    const repos = [{ ...zenodoRepoList[0], linkedDMPs: zenodoRepoList[0].linkedDMPs as Array<Plan>, repoCfg: -1 }];
    const onNext = vi.fn();
    const formRef: { current: ExportForm | null } = { current: null };
    // as the export dialog renders the step: inside the FormGroup that validates it, with a Next button
    render(
      <WithExportForm
        values={{ exportConfig: { ...DEFAULT_EXPORT_FORM_VALUES.exportConfig, repository: true, repoData: repos } }}
        formRef={formRef}
      >
        {(form) => (
          <form.FormGroup
            name="repositoryForm"
            validators={{ onSubmit: repositoryFormValidator(repos) }}
            onGroupSubmit={onNext}
          >
            {(group) => (
              <>
                <ExportRepo
                  form={form}
                  errors={group.state.meta.submissionAttempts > 0 ? group.state.meta.errorMap.onSubmit : undefined}
                  loadTags={props.loadTags}
                />
                <button type="button" aria-label="Next" onClick={() => void group.handleSubmit()} />
              </>
            )}
          </form.FormGroup>
        )}
      </WithExportForm>,
    );
    const title = screen.getByRole("textbox", { name: "workspace:export.repositories.common.title" });
    expect(title).toHaveAttribute("aria-invalid", "false");

    await user.click(screen.getByRole("button", { name: "Next" }));
    await waitFor(() => expect(title).toHaveAttribute("aria-invalid", "true"));
    expect(onNext).not.toHaveBeenCalled();

    await user.type(title, "Title");
    await user.type(
      screen.getByRole("textbox", { name: "workspace:export.repositories.common.description" }),
      "Description",
    );
    await user.click(screen.getByRole("button", { name: "Next" }));
    await waitFor(() => expect(onNext).toHaveBeenCalledTimes(1));
    expect(title).toHaveAttribute("aria-invalid", "false");
    expect(formRef.current?.state.values.repositoryForm).toMatchObject({ title: "Title", description: "Description" });
  });
});
