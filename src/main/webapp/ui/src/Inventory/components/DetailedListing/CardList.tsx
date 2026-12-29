import Box from "@mui/material/Box";
import Grid from "@mui/material/Grid";
import { observer } from "mobx-react-lite";
import type React from "react";
import { useTranslation } from "react-i18next";
import type { InventoryRecord } from "../../../stores/definitions/InventoryRecord";
import { useIsSingleColumnLayout } from "../Layout/Layout2x1";
import Card from "./Card";

type CardListArgs = {
  records: Array<InventoryRecord>;
};

/*
 * Keys that follow the record, so that loading another page or re-sorting does
 * not hand one card's local state to another record. Pages are appended without
 * deduplication, so a record can appear twice; later occurrences get a suffix.
 */
function recordKeys(records: ReadonlyArray<InventoryRecord>): Array<string> {
  const seen = new Map<string, number>();
  return records.map((r, i) => {
    if (r.globalId === null) return `index-${i}`;
    const occurrence = (seen.get(r.globalId) ?? 0) + 1;
    seen.set(r.globalId, occurrence);
    return occurrence === 1 ? r.globalId : `${r.globalId}#${occurrence}`;
  });
}

function CardList({ records }: CardListArgs): React.ReactNode {
  const { t } = useTranslation("inventory");
  const isSingleColumnLayout = useIsSingleColumnLayout();
  const keys = recordKeys(records);

  return (
    <Box sx={{ mt: 1 }}>
      <Grid
        container
        spacing={2}
        direction="row"
        sx={{ width: "100%", ml: -0.25, mb: 1, alignItems: "stretch" }}
        role="list"
        aria-label={t("detailedListing.cardListLabel")}
      >
        {records.map((r, i) => (
          <Grid
            key={keys[i]}
            role="listitem"
            size={{
              xs: 12,
              md: isSingleColumnLayout ? 6 : 12,
              xl: isSingleColumnLayout ? 4 : 12,
            }}
          >
            <Card record={r} />
          </Grid>
        ))}
      </Grid>
    </Box>
  );
}

export default observer(CardList);
