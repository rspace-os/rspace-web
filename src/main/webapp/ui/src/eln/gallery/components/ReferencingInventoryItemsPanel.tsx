import Box from "@mui/material/Box";
import Typography from "@mui/material/Typography";
import { DataGrid, useGridApiRef } from "@mui/x-data-grid";
import React from "react";
import { useTranslation } from "react-i18next";
import type { PrivateLinkedRecordsByOwner } from "@/modules/workspace/schema";
import GlobalId from "../../../components/GlobalId";
import AnalyticsContext from "../../../stores/contexts/Analytics";
import { DataGridColumn } from "../../../util/table";
import {
  type ReferencingInventoryItem,
  useFilestoreReferencingInventoryItemsQuery,
  useReferencingInventoryItemsQuery,
} from "../queries";
import type { GalleryFile, RemoteFile } from "../useGalleryListing";
import { LinkedRecordsContent, PrivateRecordsByOwner, useAutosizeColumns } from "./LinkedDocumentsPanel";

/**
 * One grid row per link field for a Gallery file, per relation for a Filestore
 * item: either way a source item can repeat its globalId, so each row carries
 * its own synthetic unique id.
 */
type ReferencingItemRow = ReferencingInventoryItem & { rowId: string };

/**
 * Lists the Inventory items (samples, subsamples, containers, instruments) whose
 * Link extra-field points at this GalleryFile. The mirror image of
 * {@link LinkedDocumentsPanel}: where that shows ELN documents linking in, this
 * shows Inventory items linking in. The relation is displayed with the Inventory
 * item as the subject (e.g. "SA1 IsPartOf this file").
 *
 * @param file The GalleryFile that can be referenced by Inventory items.
 */
export function ReferencingInventoryItemsPanel({ file }: { file: GalleryFile }): React.ReactNode {
  const globalId = typeof file.globalId === "string" ? file.globalId : null;
  const referencing = useReferencingInventoryItemsQuery({
    globalId,
  });
  return (
    <ReferencingInventoryItemsGrid
      // a new grid per file, so another file opens on its first page
      key={file.key}
      items={referencing.data ?? []}
      isError={referencing.isError}
      loading={Boolean(globalId) && referencing.isPending}
    />
  );
}

export function FilestoreReferencingInventoryItemsPanel({ file }: { file: RemoteFile }): React.ReactNode {
  const related = useFilestoreReferencingInventoryItemsQuery(file);
  return (
    <ReferencingInventoryItemsGrid
      key={file.key}
      items={related.data?.items ?? []}
      privateByOwner={related.data?.privateByOwner ?? []}
      isError={related.isError}
      loading={related.isLoading}
    />
  );
}

function ReferencingInventoryItemsGrid({
  items,
  privateByOwner = [],
  isError,
  loading,
}: {
  items: ReadonlyArray<ReferencingInventoryItem>;
  privateByOwner?: ReadonlyArray<PrivateLinkedRecordsByOwner>;
  isError: boolean;
  loading: boolean;
}): React.ReactNode {
  const apiRef = useGridApiRef();
  const { t } = useTranslation(["inventory", "gallery"]);
  const { trackEvent } = React.useContext(AnalyticsContext);

  const rows = React.useMemo(
    () =>
      items.length === 0
        ? null
        : items.map((item, index) => ({
            ...item,
            relationType: item.isAttachment
              ? t("inventory:fields.link.relatedInventoryItems.attachment")
              : item.relationType,
            rowId: `${item.globalId}-${index}`,
          })),
    [items, t],
  );

  useAutosizeColumns(apiRef, rows);

  const columns = React.useMemo(
    () => [
      DataGridColumn.newColumnWithFieldName<"name", ReferencingItemRow>("name", {
        headerName: t("fields.link.relatedInventoryItems.columns.name"),
        flex: 1,
        sortable: false,
        resizable: true,
      }),
      DataGridColumn.newColumnWithFieldName<"relationType", ReferencingItemRow>("relationType", {
        headerName: t("fields.link.relatedInventoryItems.columns.relation"),
        flex: 0,
        sortable: false,
        resizable: true,
      }),
      DataGridColumn.newColumnWithFieldName<"globalId", ReferencingItemRow>("globalId", {
        headerName: t("fields.link.relatedInventoryItems.columns.globalId"),
        flex: 0,
        resizable: true,
        sortable: false,
        renderCell: ({ row }) => (
          <GlobalId
            record={row.linkableRecord}
            onClick={() => {
              trackEvent("user:click:globalId:galleryReferencingInventoryItems");
            }}
          />
        ),
      }),
    ],
    [t, trackEvent],
  );

  return (
    <Box component="section" sx={{ mt: 0.5, flexGrow: 1 }}>
      <Typography variant="h4" component="h4">
        {t("fields.link.relatedInventoryItems.title")}
      </Typography>
      <LinkedRecordsContent
        loading={loading}
        loadingLabel={t("gallery:referencingInventoryItems.loading")}
        outcomeLabel={
          isError
            ? t("gallery:referencingInventoryItems.loadFailedStatus")
            : t("gallery:referencingInventoryItems.loadedStatus", {
                count: items.length + privateByOwner.reduce((sum, p) => sum + p.count, 0),
              })
        }
        emptyLabel={
          isError
            ? t("gallery:referencingInventoryItems.loadFailed")
            : privateByOwner.length > 0
              ? null
              : t("gallery:referencingInventoryItems.noRows")
        }
        grid={
          rows && (
            <DataGrid
              columns={columns}
              rows={rows}
              initialState={{
                columns: {},
              }}
              density="compact"
              disableColumnFilter
              // the free DataGrid shows 100 rows per page, so the pager appears only past that; a
              // single page size keeps a smaller one from hiding rows behind the hidden footer
              hideFooter={rows.length <= 100}
              pageSizeOptions={[100]}
              autoHeight
              apiRef={apiRef}
              getRowId={(row) => row.rowId}
              sx={{
                ml: 2,
              }}
            />
          )
        }
      />
      <PrivateRecordsByOwner privateByOwner={privateByOwner} messageKey="referencingInventoryItems.privateItems" />
    </Box>
  );
}
