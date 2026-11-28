import { expect } from "@playwright/test";
import { env } from "@/__tests__/e2e/env";
import { dynamicUserTest as test } from "@/__tests__/e2e/fixtures/dynamicUser";
import { tags } from "@/__tests__/e2e/tags";
import { alphaNumericUnique } from "@/__tests__/e2e/testData";

const INTEGRATION_MODE = env.integrationMode;

const MOCK_CROSSREF_FUNDER_ID = "https://doi.org/10.13039/100000001";

test.describe(`Dryad integration [${INTEGRATION_MODE}]`, { tag: tags.APPS }, () => {
  test.skip(INTEGRATION_MODE === "real", "is out of scope");

  test.beforeEach(async ({ flowSysadminConfig }) => {
    await flowSysadminConfig.ensureSetting("dryad.available", "ALLOWED");
  });

  test.beforeEach(async ({ pageApps }) => {
    await pageApps.setEnabledWithOAuthConnect("Dryad");
  });

  test("As a user, I can export a document to Dryad and receive a completion notification", async ({
    page,
    clientDocuments,
    pageDocument,
    componentExportWizard,
    componentNotifications,
    componentToasts,
  }) => {
    await page.route("https://api.crossref.org/funders?query=Mock", (route) =>
      route.fulfill({
        json: {
          message: {
            items: [{ id: "100000001", uri: MOCK_CROSSREF_FUNDER_ID, name: "Mock Funding Body" }],
          },
        },
      }),
    );

    const doc = await clientDocuments.create({ name: alphaNumericUnique("Dryad export") });
    await page.goto(`/workspace/editor/structuredDocument/${doc.id}`);
    await pageDocument.isLoaded();

    const baselineNotificationCount = await componentNotifications.getBadgeCount();

    await pageDocument.toolbar.actions.exportButton.click();
    await componentExportWizard.waitForOpen();
    await componentExportWizard.selectFormat("pdf");
    await componentExportWizard.setExportToRepository(true);
    await componentExportWizard.next();

    await componentExportWizard.next();

    await componentExportWizard.selectRepository("Dryad");
    await componentExportWizard.fillTitle(`Title for ${doc.name}`);

    await componentExportWizard.fillAbstract(`Abstract for ${doc.name}`);
    await componentExportWizard.selectResearchDomain("Law");
    await componentExportWizard.selectRepositoryLicense("CC-0");
    await componentExportWizard.selectGrantingOrganization("Mock", "Mock Funding Body");

    const exportRequest = page.waitForRequest(
      (request) => request.url().endsWith("/export/ajax/export") && request.method() === "POST",
    );
    await componentExportWizard.submit();

    const exportRequestBody = (await exportRequest).postDataJSON() as {
      repositoryConfig?: { meta?: { otherProperties?: { funder?: string } } };
    };
    const submittedFunder = JSON.parse(exportRequestBody.repositoryConfig?.meta?.otherProperties?.funder ?? "{}") as {
      uri?: string;
    };

    expect(submittedFunder.uri).toBe(MOCK_CROSSREF_FUNDER_ID);

    await expect(
      componentToasts.byVariant("success", "Your export generation request has been submitted"),
    ).toBeVisible();

    await expect
      .poll(() => componentNotifications.getBadgeCount(), { timeout: 90_000, intervals: [2_000] })
      .toBeGreaterThanOrEqual(baselineNotificationCount + 2);

    await componentNotifications.open();
    const notificationTexts = (await componentNotifications.getNotificationTexts()).join("\n");
    expect(notificationTexts).toContain(`Your export [${doc.name}] is now available`);
    expect(notificationTexts).toContain("Your deposit to repository Dryad is complete");
    await componentNotifications.close();
  });

  test("As a user, my Dryad answers are kept and exported after I go back a step and return", async ({
    page,
    clientDocuments,
    pageDocument,
    componentExportWizard,
  }) => {
    await page.route("https://api.crossref.org/funders?query=Mock", (route) =>
      route.fulfill({
        json: {
          message: {
            items: [{ id: "100000001", uri: MOCK_CROSSREF_FUNDER_ID, name: "Mock Funding Body" }],
          },
        },
      }),
    );
    const doc = await clientDocuments.create({ name: alphaNumericUnique("Dryad return") });
    await page.goto(`/workspace/editor/structuredDocument/${doc.id}`);
    await pageDocument.isLoaded();

    await test.step("Given I have filled in the Dryad form", async () => {
      await pageDocument.toolbar.actions.exportButton.click();
      await componentExportWizard.waitForOpen();
      await componentExportWizard.selectFormat("pdf");
      await componentExportWizard.setExportToRepository(true);
      await componentExportWizard.next();
      await componentExportWizard.next();
      await componentExportWizard.selectRepository("Dryad");
      await componentExportWizard.fillTitle(`Title for ${doc.name}`);
      await componentExportWizard.fillAbstract(`Abstract for ${doc.name}`);
      await componentExportWizard.selectResearchDomain("Law");
      await componentExportWizard.selectRepositoryLicense("CC-0");
      await componentExportWizard.selectGrantingOrganization("Mock", "Mock Funding Body");
    });

    await test.step("When I go back a step and return to the Repository step", async () => {
      await componentExportWizard.back();
      await expect(componentExportWizard.root.getByRole("radio", { name: "Dryad", exact: true })).toBeHidden();
      await componentExportWizard.next();
    });

    await test.step("Then my answers are still shown", async () => {
      const dialog = componentExportWizard.root;
      await expect(dialog.getByRole("radio", { name: "Dryad", exact: true })).toBeChecked();
      await expect(dialog.getByRole("textbox", { name: "Title", exact: true })).toHaveValue(`Title for ${doc.name}`);
      await expect(dialog.getByRole("textbox", { name: "Add an abstract", exact: true })).toHaveValue(
        `Abstract for ${doc.name}`,
      );
      await expect(dialog.getByRole("combobox", { name: "Research Domain", exact: false })).toHaveText("Law");
      await expect(dialog.getByRole("combobox", { name: "Granting Organization", exact: false })).toHaveValue(
        "Mock Funding Body",
      );
    });

    await test.step("And they are sent with the export", async () => {
      const exportRequest = page.waitForRequest(
        (request) => request.url().endsWith("/export/ajax/export") && request.method() === "POST",
      );
      await componentExportWizard.submit();
      const { repositoryConfig } = (await exportRequest).postDataJSON() as {
        repositoryConfig: {
          appName: string;
          meta: {
            title: string;
            description: string;
            subject: string;
            licenseName: string;
            otherProperties: { funder: string };
          };
        };
      };
      expect(repositoryConfig.appName).toBe("app.dryad");
      expect(repositoryConfig.meta).toMatchObject({
        title: `Title for ${doc.name}`,
        description: `Abstract for ${doc.name}`,
        subject: "Law",
        licenseName: "CC-0",
      });
      expect((JSON.parse(repositoryConfig.meta.otherProperties.funder) as { uri: string }).uri).toBe(
        MOCK_CROSSREF_FUNDER_ID,
      );
    });
  });
});
