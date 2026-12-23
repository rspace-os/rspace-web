import { existsSync } from "node:fs";
import { fileURLToPath } from "node:url";

const envFile = fileURLToPath(new URL("../../../.env", import.meta.url));
if (existsSync(envFile)) {
  process.loadEnvFile(envFile);
}

function optional(name: string, fallback: string): string {
  const value = process.env[name];
  return value === undefined || value === "" ? fallback : value;
}

function booleanFlag(name: string, fallback: boolean): boolean {
  const value = optional(name, String(fallback));
  if (value !== "true" && value !== "false") {
    throw new Error(`${name} must be "true" or "false", got "${value}".`);
  }
  return value === "true";
}

function isLocalTarget(url: string): boolean {
  try {
    return ["localhost", "127.0.0.1", "::1"].includes(new URL(url).hostname);
  } catch {
    return false;
  }
}

export const env = {
  baseURL: optional("RSPACE_BASE_URL", "http://localhost:8080"),
  headless: optional("HEADLESS", "true") !== "false",
  ci: process.env.CI === "true",
  integrationMode: optional("E2E_INTEGRATION_MODE", "mock") === "real" ? ("real" as const) : ("mock" as const),
  browser: optional("E2E_BROWSER", ""),
  cloud: booleanFlag("E2E_CLOUD", false),
  mockPort: optional("E2E_MOCK_PORT", "9099"),
  playwrightLog: optional("PW_LOG", "off") as "trace" | "info" | "off",

  mockBaseUrl: `http://localhost:${optional("E2E_MOCK_PORT", "9099")}`,
  mailpitBaseUrl: optional("MAILPIT_HTTP_URL", "http://localhost:8025"),

  get mockBackendBaseUrl(): string {
    return optional("E2E_MOCK_BACKEND_URL", this.mockBaseUrl);
  },

  enablePlaywrightApiDebug(): void {
    if (!optional("DEBUG", "")) {
      process.env.DEBUG = "pw:api";
    }
  },

  sysadminUsername: optional("RSPACE_SYSADMIN_USERNAME", "sysadmin1"),
  sysadminPassword: optional("RSPACE_SYSADMIN_PASSWORD", "sysWisc23!"),
  sysadminApiKey: optional("RSPACE_SYSADMIN_API_KEY", "abcdefghijklmnop12"),
  s3FilestoreUrl: optional("E2E_S3_FILESTORE_URL", ""),
  s3FilestoreBucket: optional("E2E_S3_FILESTORE_BUCKET", "rspace-test"),
  realS3FilestoreUrl: optional("E2E_REAL_S3_URL", ""),
  realS3FilestoreBucket: optional("E2E_REAL_S3_BUCKET", ""),
  realS3FilestoreRegion: optional("E2E_REAL_S3_REGION", "auto"),
  sftpFilestoreUrl: optional("E2E_SFTP_FILESTORE_URL", ""),
  sftpFilestoreHostKey: optional("E2E_SFTP_FILESTORE_HOST_KEY", ""),
  sambaFilestoreUrl: optional("E2E_SAMBA_FILESTORE_URL", ""),
  irodsFilestoreUrl: optional("E2E_IRODS_FILESTORE_URL", ""),
  irods5FilestoreUrl: optional("E2E_IRODS5_FILESTORE_URL", ""),
  irods5FilestorePort: optional("E2E_IRODS5_FILESTORE_PORT", "1247"),
  irodsHttpFilestoreUrl: optional("E2E_IRODS_HTTP_FILESTORE_URL", ""),
  realIrodsUrl: optional("E2E_REAL_IRODS_URL", ""),
  realIrodsUsername: optional("E2E_REAL_IRODS_USERNAME", ""),
  realIrodsPassword: optional("E2E_REAL_IRODS_PASSWORD", ""),
  // Real SFTP and Samba host; reachable only on a VPN.
  realSftpUrl: optional("E2E_REAL_SFTP_URL", ""),
  realSftpHostKey: optional("E2E_REAL_SFTP_HOST_KEY", ""),
  realSftpUsername: optional("E2E_REAL_SFTP_USERNAME", ""),
  realSftpPassword: optional("E2E_REAL_SFTP_PASSWORD", ""),
  realSambaUrl: optional("E2E_REAL_SAMBA_URL", ""),
  realSambaShare: optional("E2E_REAL_SAMBA_SHARE", ""),
  realSambaUsername: optional("E2E_REAL_SAMBA_USERNAME", ""),
  realSambaPassword: optional("E2E_REAL_SAMBA_PASSWORD", ""),
  filestoreUsername: optional("E2E_FILESTORE_USERNAME", "rspacetest"),
  filestorePassword: optional("E2E_FILESTORE_PASSWORD", "rspacetestpass"),
  fieldmarkApiKey: optional("FIELDMARK_API_KEY", ""),
  zenodoApiKey: optional("ZENODO_API_KEY", ""),
  bioportalApiKey: optional("BIOPORTAL_API_KEY", ""),
  galaxyEuApiKey: optional("GALAXY_EU_APIKEY", ""),
  dataverseApiToken: optional("DATAVERSE_API_TOKEN", ""),
  dataverseServerUrl: optional("DATAVERSE_SERVER_URL", ""),
  dataverseName: optional("DATAVERSE_NAME", ""),
  dswApiKey: optional("DSW_API_KEY", ""),
  dswServerUrl: optional("DSW_SERVER_URL", ""),
  pyratApiKey: optional("PYRAT_API_KEY", ""),
  omeroUsername: optional("OMERO_USERNAME", ""),
  omeroPassword: optional("OMERO_PASSWORD", ""),
  caliraUsername: optional("CALIRA_USERNAME", ""),
  caliraPassword: optional("CALIRA_PASSWORD", ""),
  nextcloudUsername: optional("NEXTCLOUD_USERNAME", ""),
  nextcloudPassword: optional("NEXTCLOUD_PASS", ""),
  ownCloudUsername: optional("OWNCLOUD_USERNAME", ""),
  ownCloudPassword: optional("OWNCLOUD_PASS", ""),
  msteamsWebhookUrl: optional("MSTEAMS_WEBHOOK_URL", ""),
  boxUsername: optional("BOX_USERNAME", ""),
  boxPassword: optional("BOX_PASSWD", ""),
  dropboxUsername: optional("DROPBOX_USERNAME", ""),
  dropboxPassword: optional("DROPBOX_PASSWD", ""),
  onedriveUsername: optional("ONEDRIVE_USERNAME", ""),
  onedrivePassword: optional("ONEDRIVE_PASSWORD", ""),
  protocolsioUsername: optional("PROTOCOLIO_USERNAME", ""),
  protocolsioPassword: optional("PROTOCOLIO_PASSWORD", ""),
  orcidUsername: optional("RSPACE_DEV_ORCID_EMAIL", ""),
  orcidPassword: optional("RSPACE_DEV_ORCID_PASS", ""),
  igsnAccountId: optional("IGSN_ACCOUNT_ID", ""),
  igsnPassword: optional("IGSN_PASSWORD", ""),
  igsnRepoPrefix: optional("IGSN_REPO_PREFIX", ""),
  igsnServerUrl: optional("IGSN_SERVER_URL", "https://api.test.datacite.org"),
  pidinstB2instCommunityId: optional("PIDINST_B2INST_COMMUNITY_ID", ""),
  pidinstB2instToken: optional("PIDINST_B2INST_TOKEN", ""),
  pidinstB2instServerUrl: optional("PIDINST_B2INST_SERVER_URL", "https://b2inst-test.gwdg.de"),

  // Some fixtures create real sysadmin-owned accounts or overwrite instance-global
  // settings (IGSN/DataCite config) with no restore step. Only safe against a
  // disposable local/CI instance, or one explicitly opted into via this flag.
  get allowsGlobalMutations(): boolean {
    return isLocalTarget(this.baseURL) || optional("E2E_ALLOW_GLOBAL_MUTATIONS", "") === "true";
  },
  assertGlobalMutationsAllowed(action: string): void {
    if (!this.allowsGlobalMutations) {
      throw new Error(
        `${action} mutates instance-global state and refuses to run against a non-local RSPACE_BASE_URL ` +
          `(${this.baseURL}). Set E2E_ALLOW_GLOBAL_MUTATIONS=true to override.`,
      );
    }
  },
};
