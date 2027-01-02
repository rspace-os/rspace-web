import { expect } from "@playwright/test";
import type { NetFileSystemSettings } from "@/__tests__/e2e/api/clients/NetFileSystemsClient";
import type {
  FileSystemForm,
  FileSystemTextField,
} from "@/__tests__/e2e/components/system/config/FileSystemFormComponent";
import { test } from "@/__tests__/e2e/fixtures/flows";
import { withIrodsHttpFlag } from "@/__tests__/e2e/fixtures/flows/environment/fileSystems";
import { tags } from "@/__tests__/e2e/tags";

// Nothing in these tests connects to the server, so any non-empty key is accepted.
const PLACEHOLDER_HOST_KEY = "AAAAB3NzaC1yc2EAAAADAQABAAABAQC";

const sftpUrl = (name: string) => `sftp://${name.toLowerCase()}.example.org`;

const enabledSftpFileSystem = (name: string): NetFileSystemSettings => ({
  name,
  url: sftpUrl(name),
  clientType: "SFTP",
  authType: "PASSWORD",
  clientOptions: `SFTP_SERVER_PUBLIC_KEY=${PLACEHOLDER_HOST_KEY}`,
  disabled: false,
});

interface NewFileSystem {
  form: FileSystemForm;
  /** As the file system list shows the client type. */
  listedClientType: string;
  savedFields: [FileSystemTextField, string][];
}

const NEW_FILE_SYSTEMS: { title: string; build: (name: string) => NewFileSystem }[] = [
  {
    title: "an SFTP",
    build: (name) => ({
      form: { clientType: "SFTP", name, url: sftpUrl(name), serverPublicKey: PLACEHOLDER_HOST_KEY, status: "Enabled" },
      listedClientType: "SFTP",
      savedFields: [
        ["URL", sftpUrl(name)],
        ["SFTP server public key", PLACEHOLDER_HOST_KEY],
      ],
    }),
  },
  {
    title: "a Samba",
    build: (name) => {
      const url = `smb://${name.toLowerCase()}.example.org`;
      return {
        form: { clientType: "Samba", name, url, domain: "WORKGROUP", shareName: "e2e-share", status: "Enabled" },
        listedClientType: "SMBv2/3",
        savedFields: [
          ["URL", url],
          ["Samba Domain", "WORKGROUP"],
          ["Share Name", "e2e-share"],
        ],
      };
    },
  },
  {
    title: "an iRODS (HTTP connector)",
    build: (name) => {
      const url = `https://${name.toLowerCase()}.example.org/irods-http-api/0.7.0`;
      return {
        form: {
          clientType: "iRODS",
          connector: "HTTP",
          name,
          url,
          searchPath: "/tempZone/home/e2e",
          status: "Enabled",
        },
        listedClientType: "IRODS",
        savedFields: [
          ["iRODS HTTP API URL", url],
          ["iRODS Search Path", "/tempZone/home/e2e"],
        ],
      };
    },
  },
];

test.describe("Institutional File Systems", { tag: tags.SYSTEM }, () => {
  for (const { title, build } of NEW_FILE_SYSTEMS) {
    test(`As a sysadmin, I can add ${title} file system, review its saved settings, and delete it`, async ({
      flowFileSystems,
      flowIrodsHttpEnabled: _,
    }) => {
      const { config, uniqueFileSystemName } = flowFileSystems;
      const name = uniqueFileSystemName();
      const { form, listedClientType, savedFields } = build(name);
      const fileSystems = await config.openFileSystems();

      await fileSystems.add(form);
      await expect(fileSystems.rowCells(name)).toHaveText([
        name,
        form.url,
        "true",
        listedClientType,
        "PASSWORD",
        "Details Delete",
      ]);

      const details = await fileSystems.openDetails(name);
      await expect(details.field("Name")).toHaveValue(name);
      for (const [field, value] of savedFields) {
        await expect(details.field(field)).toHaveValue(value);
      }
      await expect(details.clientTypeOption(form.clientType)).toBeChecked();
      await expect(details.statusOption("Enabled")).toBeChecked();

      await fileSystems.delete(name);
      await expect(fileSystems.row(name)).toHaveCount(0);
    });
  }

  test("As a sysadmin adding an iRODS file system with the HTTP connector, I am asked only for its URL and search path", async ({
    flowFileSystems,
    flowIrodsHttpEnabled: _,
  }) => {
    const fileSystems = await flowFileSystems.config.openFileSystems();
    const form = await fileSystems.openNewForm();
    await form.clientTypeOption("iRODS").check();
    await expect(form.connectorOption("Jargon")).toBeChecked();
    await expect(form.field("iRODS Host")).toBeVisible();
    await expect(form.field("iRODS Zone")).toBeVisible();

    await form.connectorOption("HTTP").check();

    await expect(form.field("iRODS HTTP API URL")).toBeVisible();
    await expect(form.field("iRODS Search Path")).toBeVisible();
    await expect(form.field("iRODS Zone")).toBeHidden();
    await expect(form.root.getByRole("textbox", { name: "iRODS Port", exact: true })).toBeHidden();
    await expect(form.root.getByRole("textbox", { name: "iRODS CS_NEG", exact: true })).toBeHidden();
    await expect(form.root.getByRole("radio", { name: "PAM", exact: true })).toBeHidden();
  });

  test("As a sysadmin, I can change the connector of an iRODS file system, and the form asks for what the new connector needs", async ({
    flowFileSystems,
    flowIrodsHttpEnabled: _,
  }) => {
    const { config, uniqueFileSystemName } = flowFileSystems;
    const name = uniqueFileSystemName();
    const httpUrl = `https://${name.toLowerCase()}.example.org/irods-http-api/0.7.0`;
    const host = `${name.toLowerCase()}.example.org`;
    const fileSystems = await config.openFileSystems();
    await fileSystems.add({
      clientType: "iRODS",
      connector: "HTTP",
      name,
      url: httpUrl,
      searchPath: "/tempZone/home/e2e",
      status: "Enabled",
    });

    let details = await fileSystems.openDetails(name);
    await expect(details.connectorOption("HTTP")).toBeChecked();
    // an iRODS file system changes its connector only
    await expect(details.clientTypeOption("SFTP")).toBeDisabled();
    await details.connectorOption("Jargon").check();
    await expect(details.field("iRODS Host")).toHaveValue("");
    await expect(details.field("iRODS Zone")).toBeVisible();
    // changing my mind puts the saved address back
    await details.connectorOption("HTTP").check();
    await expect(details.field("iRODS HTTP API URL")).toHaveValue(httpUrl);

    await details.connectorOption("Jargon").check();
    await details.field("iRODS Host").fill(host);
    await details.field("iRODS Zone").fill("tempZone");
    await details.root.getByRole("radio", { name: "Native", exact: true }).check();
    await fileSystems.saveForm();

    details = await fileSystems.openDetails(name);
    await expect(details.connectorOption("Jargon")).toBeChecked();
    await expect(details.field("iRODS Host")).toHaveValue(host);
    await expect(details.field("iRODS Search Path")).toHaveValue("/tempZone/home/e2e");

    await details.connectorOption("HTTP").check();
    await expect(details.field("iRODS HTTP API URL")).toHaveValue("");
    await details.field("iRODS HTTP API URL").fill(httpUrl);
    await fileSystems.saveForm();

    details = await fileSystems.openDetails(name);
    await expect(details.connectorOption("HTTP")).toBeChecked();
    await fileSystems.delete(name);
  });

  test("As a sysadmin changing an HTTP file system to Jargon, I am asked for its Password Type even after viewing a PAM file system", async ({
    flowFileSystems,
    flowIrodsHttpEnabled: _,
  }) => {
    const { config, client, uniqueFileSystemName } = flowFileSystems;
    const pamName = uniqueFileSystemName();
    const httpName = uniqueFileSystemName();
    await client.save({
      name: pamName,
      url: `${pamName.toLowerCase()}.example.org`,
      clientType: "IRODS",
      authType: "PASSWORD",
      clientOptions:
        "IRODS_ZONE=tempZone\nIRODS_HOME_DIR=/tempZone/home/e2e\nIRODS_PORT=1247\nIRODS_CSNEG=\nIRODS_AUTH=PAM\n",
      disabled: false,
    });
    await client.save({
      name: httpName,
      url: `https://${httpName.toLowerCase()}.example.org/irods-http-api/0.7.0`,
      clientType: "IRODS",
      authType: "PASSWORD",
      clientOptions: "IRODS_HOME_DIR=/tempZone/home/e2e\nIRODS_CONNECTOR=HTTP\n",
      disabled: false,
    });
    const fileSystems = await config.openFileSystems();
    await fileSystems.openDetails(pamName);

    const details = await fileSystems.openDetails(httpName);
    await details.connectorOption("Jargon").check();

    await expect(details.root.getByRole("radio", { name: "PAM", exact: true })).not.toBeChecked();
    await expect(details.root.getByRole("radio", { name: "Native", exact: true })).not.toBeChecked();
  });

  test("As a sysadmin, I am told why an iRODS file system with PAM passwords cannot change to the HTTP connector, and it keeps Jargon", async ({
    flowFileSystems,
    flowIrodsHttpEnabled: _,
  }) => {
    const { config, client, uniqueFileSystemName } = flowFileSystems;
    const name = uniqueFileSystemName();
    await client.save({
      name,
      url: `${name.toLowerCase()}.example.org`,
      clientType: "IRODS",
      authType: "PASSWORD",
      clientOptions:
        "IRODS_ZONE=tempZone\nIRODS_HOME_DIR=/tempZone/home/e2e\nIRODS_PORT=1247\nIRODS_CSNEG=\nIRODS_AUTH=PAM\n",
      disabled: false,
    });
    const fileSystems = await config.openFileSystems();

    const details = await fileSystems.openDetails(name);
    await details.connectorOption("HTTP").check();
    await details.field("iRODS HTTP API URL").fill(`https://${name.toLowerCase()}.example.org/irods-http-api/0.7.0`);
    await details.submit();

    await expect(
      config.browserPage.getByText("uses PAM passwords, which the HTTP connector does not support"),
    ).toBeVisible();
    const saved = (await client.list()).find((fileSystem) => fileSystem.name === name);
    expect(saved?.clientOptions).not.toContain("IRODS_CONNECTOR=HTTP");
  });

  test("As a sysadmin, while irods.http.available is Denied, I am not offered a connector for an existing Jargon file system", async ({
    flowFileSystems,
    flowIrodsHttpDisabled: _,
  }) => {
    const { config, client, uniqueFileSystemName } = flowFileSystems;
    const name = uniqueFileSystemName();
    await client.save({
      name,
      url: `${name.toLowerCase()}.example.org`,
      clientType: "IRODS",
      authType: "PASSWORD",
      clientOptions:
        "IRODS_ZONE=tempZone\nIRODS_HOME_DIR=/tempZone/home/e2e\nIRODS_PORT=1247\nIRODS_CSNEG=\nIRODS_AUTH=NATIVE\n",
      disabled: false,
    });
    const fileSystems = await config.openFileSystems();

    const details = await fileSystems.openDetails(name);

    await expect(details.connectorOption("HTTP")).toBeHidden();
    await expect(details.connectorOption("Jargon")).toBeHidden();
    await expect(details.field("iRODS Host")).toBeVisible();
  });

  test("As a sysadmin, while irods.http.available is Denied, I can still change an HTTP file system back to Jargon", async ({
    flowFileSystems,
  }) => {
    const { config, client, uniqueFileSystemName } = flowFileSystems;
    const name = uniqueFileSystemName();
    await withIrodsHttpFlag(config, "ALLOWED", () =>
      client.save({
        name,
        url: `https://${name.toLowerCase()}.example.org/irods-http-api/0.7.0`,
        clientType: "IRODS",
        authType: "PASSWORD",
        clientOptions: "IRODS_HOME_DIR=/tempZone/home/e2e\nIRODS_CONNECTOR=HTTP\n",
        disabled: false,
      }),
    );

    // the form reads the setting when Institutional File Systems opens
    await withIrodsHttpFlag(config, "DENIED", async () => {
      const fileSystems = await config.openFileSystems();
      const details = await fileSystems.openDetails(name);
      await details.connectorOption("Jargon").check();
      // the row stays, so I can change my mind before saving
      await expect(details.connectorOption("HTTP")).toBeVisible();
      await details.field("iRODS Host").fill(`${name.toLowerCase()}.example.org`);
      await details.field("iRODS Zone").fill("tempZone");
      await details.root.getByRole("radio", { name: "Native", exact: true }).check();
      await fileSystems.saveForm();
    });

    const saved = (await client.list()).find((fileSystem) => fileSystem.name === name);
    expect(saved?.clientOptions).not.toContain("IRODS_CONNECTOR=HTTP");
  });

  test("As a sysadmin, I cannot turn an existing SFTP file system into an iRODS one", async ({ flowFileSystems }) => {
    const { config, client, uniqueFileSystemName } = flowFileSystems;
    const name = uniqueFileSystemName();
    await client.save({
      name,
      url: `sftp://${name.toLowerCase()}.example.org`,
      clientType: "SFTP",
      authType: "PASSWORD",
      clientOptions: "SFTP_SERVER_PUBLIC_KEY=e2e-key",
      disabled: false,
    });
    const fileSystems = await config.openFileSystems();

    const details = await fileSystems.openDetails(name);

    await expect(details.clientTypeOption("iRODS")).toBeDisabled();
    await expect(details.clientTypeOption("Samba")).toBeEnabled();
  });

  test("As a sysadmin, while irods.http.available is Denied, I am not offered the HTTP connector for a new iRODS file system", async ({
    flowFileSystems,
    flowIrodsHttpDisabled: _,
  }) => {
    const fileSystems = await flowFileSystems.config.openFileSystems();
    const form = await fileSystems.openNewForm();

    await form.clientTypeOption("iRODS").check();

    await expect(form.connectorOption("HTTP")).toBeHidden();
    await expect(form.connectorOption("Jargon")).toBeHidden();
    await expect(form.field("iRODS Host")).toBeVisible();
    await expect(form.field("iRODS Zone")).toBeVisible();
  });

  test("As a sysadmin, I can't save a file system without a name or, for SFTP, the server's public key", async ({
    flowFileSystems,
  }) => {
    const { config, client, uniqueFileSystemName } = flowFileSystems;
    const name = uniqueFileSystemName();
    const url = sftpUrl(name);
    const fileSystems = await config.openFileSystems();
    const form = await fileSystems.openNewForm();

    await form.fill({ clientType: "SFTP", name: "", url, serverPublicKey: "", status: "Enabled" });
    await form.submit();
    await expect(form.field("Name")).toBeFocused();

    await form.field("Name").fill(name);
    await form.submit();
    await expect(form.field("SFTP server public key")).toBeFocused();
    await expect(form.addHeading).toBeVisible();

    expect((await client.list()).map((fileSystem) => fileSystem.url)).not.toContain(url);
  });

  test("As a user, I'm offered only enabled file systems when adding a filestore, so one the sysadmin disables disappears", async ({
    flowFileSystems,
    pageGallery,
  }) => {
    const { config, client, uniqueFileSystemName } = flowFileSystems;
    const stillEnabled = uniqueFileSystemName();
    const toDisable = uniqueFileSystemName();
    await client.save(enabledSftpFileSystem(stillEnabled));
    await client.save(enabledSftpFileSystem(toDisable));

    await pageGallery.open();
    const before = await pageGallery.openAddFilestoreDialog();
    await expect(before.fileSystemOption(stillEnabled)).toBeVisible();
    await expect(before.fileSystemOption(toDisable)).toBeVisible();
    await before.cancel();

    const fileSystems = await config.openFileSystems();
    const details = await fileSystems.openDetails(toDisable);
    await details.setStatus("Disabled");
    await fileSystems.saveForm();
    await expect(fileSystems.rowCells(toDisable)).toHaveText([
      toDisable,
      sftpUrl(toDisable),
      "false",
      "SFTP",
      "PASSWORD",
      "Details Delete",
    ]);

    await pageGallery.open();
    const after = await pageGallery.openAddFilestoreDialog();
    await expect(after.fileSystemOption(stillEnabled)).toBeVisible();
    await expect(after.fileSystemOption(toDisable)).toHaveCount(0);
  });
});
