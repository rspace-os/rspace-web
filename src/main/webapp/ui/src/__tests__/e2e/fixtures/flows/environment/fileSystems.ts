import { NetFileSystemsClient } from "@/__tests__/e2e/api/clients/NetFileSystemsClient";
import { env } from "@/__tests__/e2e/env";
import { apiTest } from "@/__tests__/e2e/fixtures/api";
import { withSysadminPage } from "@/__tests__/e2e/fixtures/flows/sessions/sysadminSessions";
import { SystemConfigPage, type SystemPropertyValue } from "@/__tests__/e2e/pageObjects/system/SystemConfigPage";
import { trackedUniqueNames } from "@/__tests__/e2e/testData";

type FileSystemFixtures = {
  flowFileSystems: {
    config: SystemConfigPage;
    client: NetFileSystemsClient;
    /** Teardown deletes only file systems named by this. */
    uniqueFileSystemName: () => string;
  };
  flowIrodsHttpEnabled: undefined;
  flowIrodsHttpDisabled: undefined;
};

const IRODS_HTTP_FLAG = "irods.http.available";

/** Runs `run` with irods.http.available set to `value`, then puts back the value it had. */
export async function withIrodsHttpFlag<T>(
  config: SystemConfigPage,
  value: SystemPropertyValue,
  run: () => Promise<T>,
): Promise<T> {
  await config.open();
  const original = (await config.getSetting(IRODS_HTTP_FLAG)).trim() as SystemPropertyValue;
  try {
    await config.ensureSetting(IRODS_HTTP_FLAG, value);
    return await run();
  } finally {
    await config.open();
    await config.ensureSetting(IRODS_HTTP_FLAG, original);
  }
}

export const test = apiTest.extend<FileSystemFixtures>({
  flowFileSystems: async ({ browser, browserContextOptions }, use) => {
    env.assertGlobalMutationsAllowed("flowFileSystems");
    await withSysadminPage(
      browser,
      browserContextOptions,
      async (page) => ({ config: new SystemConfigPage(page), client: new NetFileSystemsClient(page.request) }),
      async ({ config, client }) => {
        const names = trackedUniqueNames("e2eFileSystem");
        try {
          await use({ config, client, uniqueFileSystemName: names.next });
        } finally {
          // Deleting works only while no filestore uses the file system; these tests never add one.
          for (const fileSystem of await client.list()) {
            if (names.created.has(fileSystem.name)) {
              await client.delete(fileSystem.id);
            }
          }
        }
      },
    );
  },

  // The form reads the flag when it opens, so request these before opening Institutional File Systems.
  flowIrodsHttpEnabled: async ({ flowFileSystems }, use) =>
    withIrodsHttpFlag(flowFileSystems.config, "ALLOWED", () => use(undefined)),
  flowIrodsHttpDisabled: async ({ flowFileSystems }, use) =>
    withIrodsHttpFlag(flowFileSystems.config, "DENIED", () => use(undefined)),
});
