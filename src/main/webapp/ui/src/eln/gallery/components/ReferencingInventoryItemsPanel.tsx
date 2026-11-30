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

  React.useEffect(() => {
    setTimeout(() => {
      void apiRef.current?.autosizeColumns({
        includeHeaders: true,
        includeOutliers: true,
      });
    }, 10); // 10ms for react to re-render
  }, [items, apiRef]);

  return (
    <Box component="section" sx={{ mt: 0.5, "--DataGrid-overlayHeight": "40px", flexGrow: 1 }}>
      <Typography variant="h4" component="h4">
        {t("fields.link.relatedInventoryItems.title")}
      </Typography>
      <DataGrid
        columns={[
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
        ]}
        rows={items.map((item, index) => ({
          ...item,
          relationType: item.isAttachment
            ? t("inventory:fields.link.relatedInventoryItems.attachment")
            : item.relationType,
          // one row per link field (Gallery file) or per relation (Filestore item):
          // a source item can repeat its globalId, so the grid row id needs the index too
          rowId: `${item.globalId}-${index}`,
        }))}
        initialState={{
          columns: {},
        }}
        density="compact"
        disableColumnFilter
        // the free DataGrid shows 100 rows per page, so the pager appears only past that
        hideFooter={items.length <= 100}
        autoHeight
        apiRef={apiRef}
        localeText={{
          noRowsLabel: isError
            ? t("gallery:referencingInventoryItems.loadFailed")
            : privateByOwner.length > 0
              ? ""
              : t("gallery:referencingInventoryItems.noRows"),
        }}
        loading={loading}
        getRowId={(row) => row.rowId}
        sx={{
          ml: 2,
        }}
      />
      {privateByOwner.map((p) => (
        <Typography key={p.ownerFullName || "unknownOwner"} variant="body2" sx={{ ml: 2, mt: 0.5 }}>
          {t("gallery:referencingInventoryItems.privateItems", {
            count: p.count,
            ownerFullName: p.ownerFullName || t("gallery:linkedDocumentsPanel.unknownOwner"),
          })}
        </Typography>
      ))}
    </Box>
  );
}
