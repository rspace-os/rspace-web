import type React from "react";
import { useTranslation } from "react-i18next";
import { formatFileSize } from "../../util/files";
import type { ScanResultsSummary } from "./summariseScan";

/**
 * Describes how many of the linked files the export will include, and
 * whether any will be skipped.
 */
export default function ScanSummary({ summary }: { summary: ScanResultsSummary }): React.ReactNode {
  const { t } = useTranslation("workspace");
  return (
    <p>
      {summary.availableCount === 0
        ? t("export.fileStore.scan.noFilesIncluded")
        : t("export.fileStore.scan.filesIncluded", {
            count: summary.availableCount,
            size: formatFileSize(summary.totalFileSize),
          })}
      {summary.availableCount > 0 &&
        summary.omittedCount > 0 &&
        t("export.fileStore.scan.filesSkipped", { count: summary.omittedCount })}
      {summary.omittedCount > 0 && t("export.fileStore.scan.checkResults")}
    </p>
  );
}
