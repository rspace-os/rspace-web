import Box from "@mui/material/Box";
import Typography from "@mui/material/Typography";
import visuallyHidden from "@mui/utils/visuallyHidden";
import { DataGrid, useGridApiRef } from "@mui/x-data-grid";
import type { UseQueryResult } from "@tanstack/react-query";
import React from "react";
import { useTranslation } from "react-i18next";
import type { PrivateLinkedRecordsByOwner } from "@/modules/workspace/schema";
import GlobalId from "../../../components/GlobalId";
import AnalyticsContext from "../../../stores/contexts/Analytics";
import { DataGridColumn } from "../../../util/table";
import {
  type Document,
  type LinkedDocuments,
  useFilestoreLinkedDocumentsQuery,
  useLinkedDocumentsQuery,
} from "../queries";
import type { GalleryFile, RemoteFile } from "../useGalleryListing";

/**
 * This table lists all of the ELN documents that reference the passed
 * GalleryFile, providing a backlink. For some files, this graph of references
 * is a nice addition whilst in other cases it forms the basis for the
 * justification of storing files in the RSpace Gallery. Take Data Management
 * Plans (DMPs), for example: being able to mark experiments as recording data
 * that adheres to a DMP means that finding all such experiments becomes
 * trivial with the aid of this table.
 *
 * @param file The GalleryFile that can be referenced by ELN documents.
 */
export function LinkedDocumentsPanel({ file }: { file: GalleryFile }): React.ReactNode {
  const linkedDocuments = useLinkedDocumentsQuery(file);
  return <LinkedDocumentsGrid key={file.key} linkedDocuments={linkedDocuments} />;
}

export function FilestoreLinkedDocumentsPanel({ file }: { file: RemoteFile }): React.ReactNode {
  const linkedDocuments = useFilestoreLinkedDocumentsQuery(file);
  return <LinkedDocumentsGrid key={file.key} linkedDocuments={linkedDocuments} />;
}

// both panels key this grid by the selected file: the Info panel keeps it mounted across
// selections, so without the key another file would open on the page the last one was left on
function LinkedDocumentsGrid({
  linkedDocuments,
}: {
  linkedDocuments: UseQueryResult<LinkedDocuments>;
}): React.ReactNode {
  const { t } = useTranslation("gallery");
  const apiRef = useGridApiRef();
  const documents = linkedDocuments.data?.documents ?? [];
  const privateByOwner = linkedDocuments.data?.privateByOwner ?? [];
  const { trackEvent } = React.useContext(AnalyticsContext);
  const hasRows = documents.length > 0;

  useAutosizeColumns(apiRef, hasRows ? documents : null);

  const columns = React.useMemo(
    () => [
      DataGridColumn.newColumnWithFieldName<"name", Document>("name", {
        headerName: t("linkedDocumentsPanel.columns.name"),
        flex: 1,
        sortable: false,
        resizable: true,
      }),
      DataGridColumn.newColumnWithFieldName<"globalId", Document>("globalId", {
        headerName: t("linkedDocumentsPanel.columns.globalId"),
        flex: 0,
        resizable: true,
        sortable: false,
        renderCell: ({ row }) => (
          <GlobalId
            record={row.linkableRecord}
            onClick={() => {
              trackEvent("user:click:globalId:galleryLinkedDocuments");
            }}
          />
        ),
      }),
    ],
    [t, trackEvent],
  );

  return (
    <Box component="section" sx={{ flexGrow: 1, mt: 0.5 }}>
      <Typography variant="h4" component="h4">
        {t("linkedDocumentsPanel.heading")}
      </Typography>
      <LinkedRecordsContent
        loading={linkedDocuments.isLoading}
        loadingLabel={t("linkedDocumentsPanel.loading")}
        outcomeLabel={
          linkedDocuments.isError
            ? t("linkedDocumentsPanel.loadFailedStatus")
            : t("linkedDocumentsPanel.loadedStatus", {
                count: documents.length + privateByOwner.reduce((sum, p) => sum + p.count, 0),
              })
        }
        // when only private placeholders exist the per-owner counts below explain the
        // empty section, so "No Linked Documents" would contradict them
        emptyLabel={
          linkedDocuments.isError
            ? t("linkedDocumentsPanel.loadFailed")
            : privateByOwner.length > 0
              ? null
              : t("linkedDocumentsPanel.noRows")
        }
        grid={
          hasRows && (
            <DataGrid
              columns={columns}
              rows={documents}
              initialState={{
                columns: {},
              }}
              density="compact"
              disableColumnFilter
              // the free DataGrid shows 100 rows per page, so the pager appears only past that; a
              // single page size keeps a smaller one from hiding rows behind the hidden footer
              hideFooter={documents.length <= 100}
              pageSizeOptions={[100]}
              autoHeight
              apiRef={apiRef}
              getRowId={(row) => row.id}
              sx={{
                ml: 2,
              }}
            />
          )
        }
      />
      <PrivateRecordsByOwner privateByOwner={privateByOwner} messageKey="linkedDocumentsPanel.privateDocs" />
    </Box>
  );
}

/**
 * Sizes a linked-records grid's columns to their content once its rows have rendered. Pass
 * `null` while no grid is mounted, so an empty section schedules no work. A pending sizing is
 * cancelled when the rows change or the section unmounts on another selection.
 */
export function useAutosizeColumns(
  apiRef: ReturnType<typeof useGridApiRef>,
  rows: ReadonlyArray<unknown> | null,
): void {
  React.useEffect(() => {
    if (!rows) return;
    const timeout = setTimeout(() => {
      void apiRef.current?.autosizeColumns({
        includeHeaders: true,
        includeOutliers: true,
      });
    }, 10); // 10ms for react to re-render
    return () => clearTimeout(timeout);
  }, [rows, apiRef]);
}

/**
 * The body of an Info panel section listing linking records. A DataGrid mounts only when there
 * are rows: an empty one still measures the page on every selection, so loading, failure and
 * no results are plain text instead. The status region shows the loading line and, once a
 * load this section waited for finishes, a visually hidden outcome for screen readers. Results
 * already cached when the section mounts, and later background refetches, announce nothing.
 */
export function LinkedRecordsContent({
  loading,
  loadingLabel,
  outcomeLabel,
  emptyLabel,
  grid,
}: {
  loading: boolean;
  loadingLabel: string;
  /** The short result announced after loading, such as a count or the failure. */
  outcomeLabel: string;
  /** Shown when there is no grid; null when the private counts below already explain it. */
  emptyLabel: string | null;
  grid: React.ReactNode;
}): React.ReactNode {
  // sections are keyed by the selected file, so this tracks a load within one selection
  const [waitedForLoad, setWaitedForLoad] = React.useState(loading);
  if (loading && !waitedForLoad) setWaitedForLoad(true);
  return (
    <>
      <Box role="status" sx={{ ml: 2 }}>
        {loading ? (
          <Typography variant="body2">{loadingLabel}</Typography>
        ) : (
          waitedForLoad && (
            <Box component="span" sx={visuallyHidden}>
              {outcomeLabel}
            </Box>
          )
        )}
      </Box>
      {!loading &&
        (grid ||
          (emptyLabel && (
            <Typography variant="body2" sx={{ ml: 2 }}>
              {emptyLabel}
            </Typography>
          )))}
    </>
  );
}

/**
 * The per-owner counts under an Info panel grid of the linking records the viewer cannot read.
 */
export function PrivateRecordsByOwner({
  privateByOwner,
  messageKey,
}: {
  privateByOwner: ReadonlyArray<PrivateLinkedRecordsByOwner>;
  messageKey: "linkedDocumentsPanel.privateDocs" | "referencingInventoryItems.privateItems";
}): React.ReactNode {
  const { t } = useTranslation("gallery");
  return privateByOwner.map((p) => (
    // a private row with no owner name is bucketed under "", so fall back to a
    // named unknown-owner string rather than rendering a dangling "belonging to "
    <Typography key={p.ownerFullName || "unknownOwner"} variant="body2" sx={{ ml: 2, mt: 0.5 }}>
      {t(messageKey, {
        count: p.count,
        ownerFullName: p.ownerFullName || t("linkedDocumentsPanel.unknownOwner"),
      })}
    </Typography>
  ));
}
