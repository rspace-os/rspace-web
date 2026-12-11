import Alert from "@mui/material/Alert";
import Button from "@mui/material/Button";
import Card from "@mui/material/Card";
import Stack from "@mui/material/Stack";
import { observable, runInAction } from "mobx";
import type React from "react";
import { useEffect, useState } from "react";
import { useTranslation } from "react-i18next";
import axios, { isAxiosError } from "@/common/axios";
import { useConfirm } from "../components/ConfirmProvider";
import LoadingFade from "../components/LoadingFade";
import { formatFileSize } from "../util/files";
import { sum } from "../util/iterators";
import { Optional } from "../util/optional";
import RsSet, { flattenWithUnion } from "../util/set";
import type { UseState } from "../util/types";
import type { Validator } from "../util/Validator";
import type { ExportSelection, FileLink, FileSystem, FolderLink, MixedLink } from "./common";
import FileFilters from "./fileStoreComponents/FileFilters";
import FoundLinksListing from "./fileStoreComponents/FoundLinksListing";
import LinkAvailabilityScan from "./fileStoreComponents/LinkAvailabilityScan";
import LoginStatus from "./fileStoreComponents/LoginStatus";

/*
 * When exporting RSpace documents that contain references to files in
 * institutional filestores, the export process can pull those files and add
 * them to the export bundle. If the user chooses to do so when exporting to a
 * .zip bundle, then an additional step will be added to the export wizard, as
 * implemented below.
 *
 * To test this code,
 * (1) Enable the test samba file store by logging in as a sysadmin, and under
 *     System -> Configuration -> Institutional File Systems add the details
 *     stored in [HowlerSambaSetupConstants.java].
 * (2) As a regular user, go to the Filestores Gallery tab and add a new
 *     filestore. To do this, tap the "Add" button under "My Filestores" and
 *     login with the details again found in [HowlerSambaSetupConstants.java].
 *     Select a folder and give it a name in the dialog that opens.
 * (3) Add a link to a file in the filestore to an RSpace document. This is
 *     done just like any other Gallery file.
 * (4) Export that RSpace document. In the export dialog, choose one of the
 *     .ZIP options and, when it appears, tap the "Include filestore links"
 *     switch. A third page will have been added to the end of the wizard, the
 *     contents of which is the code below.
 *
 * [HowlerSambaSetupConstants.java]: src/test/java/com/researchspace/netfiles/samba/HowlerSambaSetupConstants.java
 *
 */

type ExportConfig = {
  archiveType: string;
  repository: boolean;
  fileStores: boolean;
  allVersions: boolean;
  repoData: Array<unknown>;
};

type NfsConfig = {
  excludedFileExtensions: string; // comma-separated
  includeNfsFiles: boolean;
  maxFileSizeInMB: number | string;
};

type ExportPlanId = number;

type FullExportPlan = {
  planId: ExportPlanId;
  foundFileSystems: Array<FileSystem>;
  maxArchiveSizeMBProp: number;
  currentlyAllowedArchiveSizeMB: number;
};

type ExportFileStoreArgs = {
  exportConfig: ExportConfig;
  exportSelection: ExportSelection;
  nfsConfig: NfsConfig;
  updateFilters: {
    (key: "maxFileSizeInMB", value: number | string): void;
    (key: "excludedFileExtensions", value: string): void;
  };
  validator: Validator;
};

export default function ExportFileStore({
  exportConfig,
  exportSelection,
  nfsConfig,
  updateFilters,
  validator,
}: ExportFileStoreArgs): React.ReactNode {
  const { t } = useTranslation(["workspace", "common"]);
  const [loadingQuickPlan, setLoadingQuickPlan]: UseState<boolean> = useState(false);
  const [loadingFullPlan, setLoadingFullPlan]: UseState<boolean> = useState(false);

  const [totalFilesFound, setTotalFilesFound]: UseState<number> = useState(0);
  const [fileSystems, setFileSystems] = useState<Array<FileSystem>>([]);
  const [checkedFileSystems, setCheckedFileSystems] = useState<Array<FileSystem>>([]);
  const [planId, setPlanId]: UseState<ExportPlanId> = useState(0);
  const [maxFileSizeInMB, setMaxFileSizeInMB]: UseState<number | string> = useState(nfsConfig.maxFileSizeInMB);
  const [excludedFileExtensions, setExcludedFileExtensions]: UseState<string> = useState(
    nfsConfig.excludedFileExtensions,
  );

  // extracted and computed data from full export plan scan
  const [scanResultsPresent, setScanResultsPresent] = useState(false);
  const [scanResultsOmittedCount, setScanResultsOmittedCount] = useState(0);
  const [scanResultsAvailableCount, setScanResultsAvailableCount] = useState(0);
  const [scanResultsTotalFileSize, setScanResultsTotalFileSize] = useState(0);
  // set when a scan finds its plan evicted: "refreshed" once a new plan with links arrives, "refreshFailed" if fetching it failed
  const [planExpired, setPlanExpired] = useState<"refreshed" | "refreshFailed" | null>(null);

  const [validationData] = useState(
    observable({
      totalFilesFound: 0,
      loggedOut: [] as Array<FileSystem>,
      scanResultsPresent: false,
      maxArchiveSizeBytes: 0,
      scanResultsTotalFileSize: 0,
      currentlyAllowedArchiveSizeBytes: 0,
    }),
  );

  const confirm = useConfirm();

  useEffect(() => {
    validator.setValidFunc(async () => {
      if (validationData.totalFilesFound > 0 && validationData.loggedOut.length > 0) {
        if (
          !(await confirm(
            "",
            t("export.fileStore.validation.loggedOut"),
            t("export.fileStore.validation.proceedButton"),
          ))
        )
          return false;
      }

      if (!validationData.scanResultsPresent) {
        if (
          !(await confirm(
            "",
            t("export.fileStore.validation.scanNotPerformed"),
            t("export.fileStore.validation.proceedButton"),
          ))
        )
          return false;
      }

      if (
        validationData.scanResultsPresent &&
        validationData.maxArchiveSizeBytes !== 0 &&
        validationData.scanResultsTotalFileSize >= validationData.currentlyAllowedArchiveSizeBytes
      ) {
        await confirm(
          "",
          validationData.scanResultsTotalFileSize > validationData.maxArchiveSizeBytes
            ? t("export.fileStore.validation.exceedsGlobalLimit", {
                size: formatFileSize(validationData.scanResultsTotalFileSize),
              })
            : t("export.fileStore.validation.exceedsDiskSpace", {
                size: formatFileSize(validationData.scanResultsTotalFileSize),
              }),
          t("common:actions.ok"),
          "",
        );
        return false;
      }

      return true;
    });
  }, [confirm, t, validationData, validator]);

  /** Resolves to the number of links found, or null if the check failed. */
  const fileStoreCheck = async (): Promise<number | null> => {
    const url = "/nfsExport/ajax/createQuickExportPlan";
    setLoadingQuickPlan(true);

    try {
      const response = await axios.post<{
        foundFileSystems: Array<FileSystem>;
        planId: ExportPlanId;
      }>(url, { exportConfig, exportSelection, nfsConfig });

      const fileSystems = response.data.foundFileSystems;
      setFileSystems(fileSystems);

      const newTotalFilesFound = sum(fileSystems.map((fs) => fs.foundNfsLinks.length));
      setTotalFilesFound(newTotalFilesFound);

      runInAction(() => {
        validationData.loggedOut = fileSystems.filter((fs) => !fs.loggedAs);
        validationData.totalFilesFound = newTotalFilesFound;
      });

      setPlanId(response.data.planId);
      return newTotalFilesFound;
    } catch (error) {
      console.log(error);
      return null;
    } finally {
      setLoadingQuickPlan(false);
    }
  };

  const calculateFullScanSummary = (plan: FullExportPlan) => {
    console.log("full scan result", plan);

    const fileSystems: RsSet<FileSystem> = new RsSet(plan.foundFileSystems);

    const omittedCount = sum(
      fileSystems.map(
        // checkedNfsLinkMessages will contain an error message for each link that is to be omitted
        (fileSystem) => Object.keys(fileSystem.checkedNfsLinkMessages).length,
      ),
    );

    const isFile = (link: MixedLink): link is FileLink => link.type === "file";
    const isFolder = (link: MixedLink): link is FolderLink => link.type === "folder";

    // FileSystem is bundled with each link for further filtering
    const links: RsSet<{ fs: FileSystem; link: MixedLink }> = flattenWithUnion(
      fileSystems.map((fs) =>
        new RsSet(fs.checkedNfsLinks).mapOptional((link) => (link ? Optional.present({ fs, link }) : Optional.empty())),
      ),
    );

    const includedLinks: RsSet<MixedLink> = links
      .filter(
        // again, checkedNfsLinkMessages contains an error for each omitted link
        ({ fs, link }) => !fs.checkedNfsLinkMessages[link.fileSystemFullPath],
      )
      .map(({ link }) => link);

    const rootFileLinks: RsSet<FileLink> = includedLinks.mapOptional((link) =>
      isFile(link) ? Optional.present(link) : Optional.empty(),
    );
    const rootFolderLinks: RsSet<FolderLink> = includedLinks.mapOptional((link) =>
      isFolder(link) ? Optional.present(link) : Optional.empty(),
    );

    const linksToFilesInsideAFolder: RsSet<FileLink> = flattenWithUnion(
      rootFolderLinks.map((link) =>
        new RsSet(link.content).mapOptional((link) => (isFile(link) ? Optional.present(link) : Optional.empty())),
      ),
    );
    const fileLinks: RsSet<FileLink> = rootFileLinks.union(linksToFilesInsideAFolder);

    setScanResultsOmittedCount(omittedCount);
    setScanResultsAvailableCount(fileLinks.size);
    setScanResultsTotalFileSize(sum(fileLinks.map((link) => link.size)));
    runInAction(() => {
      validationData.scanResultsTotalFileSize = sum(fileLinks.map((link) => link.size));
    });
  };

  const refreshExpiredPlan = async () => {
    const linksFound = await fileStoreCheck();
    if (linksFound === null) setPlanExpired("refreshFailed");
    else setPlanExpired(linksFound > 0 ? "refreshed" : null);
  };

  const fileStoreScan = async (): Promise<boolean> => {
    const url = `/nfsExport/ajax/createFullExportPlan?planId=${planId}`;
    setLoadingFullPlan(true);
    setCheckedFileSystems([]);
    setScanResultsPresent(false);
    runInAction(() => {
      validationData.scanResultsPresent = false;
      validationData.scanResultsTotalFileSize = 0;
    });
    try {
      const response = await axios.post<FullExportPlan>(url, {
        exportConfig,
        exportSelection,
        nfsConfig,
      });
      calculateFullScanSummary(response.data);
      setCheckedFileSystems(response.data.foundFileSystems);
      setScanResultsPresent(true);
      setPlanExpired(null);
      runInAction(() => {
        validationData.scanResultsPresent = true;
        validationData.maxArchiveSizeBytes = response.data.maxArchiveSizeMBProp * 1024 * 1024;
        validationData.currentlyAllowedArchiveSizeBytes = response.data.currentlyAllowedArchiveSizeMB * 1024 * 1024;
      });
      return true;
    } catch (error) {
      console.error(error);
      // the server only keeps a session's most recent plans, so fetch a new one to scan
      if (isAxiosError(error) && error.response?.status === 410) {
        await refreshExpiredPlan();
      }
      return false;
    } finally {
      setLoadingFullPlan(false);
    }
  };

  useEffect(() => {
    void fileStoreCheck();
  }, []);

  return (
    <Stack spacing={1}>
      {planExpired === "refreshed" && <Alert severity="warning">{t("export.fileStore.scan.planExpired")}</Alert>}
      {planExpired === "refreshFailed" && !loadingQuickPlan && (
        <Alert
          severity="error"
          action={
            <Button color="inherit" size="small" onClick={() => void refreshExpiredPlan()}>
              {t("export.fileStore.scan.retryCheckButton")}
            </Button>
          }
        >
          {t("export.fileStore.scan.planExpiredCheckFailed")}
        </Alert>
      )}
      {/* whilst loading, showing loading animation */}
      {loadingQuickPlan && (
        <Card sx={{ p: 1 }}>
          <LoadingFade loading={true} />
        </Card>
      )}

      {/* if the user intended for there to be some links to filestores in
       * their selection, but we didn't find any then a warning it shown.
       */}
      {!loadingQuickPlan && totalFilesFound === 0 && (
        <Card sx={{ p: 1 }}>
          <div>
            <h4>{t("export.fileStore.noLinks.message")}</h4>
          </div>
        </Card>
      )}

      {!loadingQuickPlan && totalFilesFound > 0 && (
        <>
          <FoundLinksListing filesCount={totalFilesFound} fileSystems={fileSystems} />

          <LoginStatus fileSystems={fileSystems} fileStoreCheck={() => void fileStoreCheck()} />

          <FileFilters
            maxFileSizeInMB={maxFileSizeInMB}
            setMaxFileSizeInMB={(max) => {
              setMaxFileSizeInMB(max);
              updateFilters("maxFileSizeInMB", max);
            }}
            excludedFileExtensions={excludedFileExtensions}
            setExcludedFileExtensions={(ext) => {
              setExcludedFileExtensions(ext);
              updateFilters("excludedFileExtensions", ext);
            }}
          />

          <LinkAvailabilityScan
            scanResultsPresent={scanResultsPresent}
            scanResultsAvailableCount={scanResultsAvailableCount}
            scanResultsTotalFileSize={scanResultsTotalFileSize}
            scanResultsOmittedCount={scanResultsOmittedCount}
            fileStoreScan={fileStoreScan}
            loadingScanResults={loadingFullPlan}
            checkedFileSystems={checkedFileSystems}
          />
        </>
      )}
    </Stack>
  );
}
