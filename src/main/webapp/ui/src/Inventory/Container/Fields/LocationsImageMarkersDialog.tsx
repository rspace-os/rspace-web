import ImageOutlinedIcon from "@mui/icons-material/ImageOutlined";
import ViewAgendaOutlinedIcon from "@mui/icons-material/ViewAgendaOutlined";
import ViewHeadlineIcon from "@mui/icons-material/ViewHeadline";
import Alert from "@mui/material/Alert";
import Box from "@mui/material/Box";
import Button from "@mui/material/Button";
import DialogContentText from "@mui/material/DialogContentText";
import Grid from "@mui/material/Grid";
import List from "@mui/material/List";
import ListItem from "@mui/material/ListItem";
import Tab from "@mui/material/Tab";
import Tabs from "@mui/material/Tabs";
import { observer } from "mobx-react-lite";
import React, { useEffect, useRef } from "react";
import { useTranslation } from "react-i18next";
import TransRichText from "@/modules/common/i18n/TransRichText";
import TitledBox from "../../../components/TitledBox";
import type { Location } from "../../../stores/definitions/Container";
import ContainerModel from "../../../stores/models/ContainerModel";
import useStores from "../../../stores/use-stores";
import { useIsSingleColumnLayout } from "../../components/Layout/Layout2x1";
import Layout2x1Dialog from "../../components/Layout/Layout2x1Dialog";
import ContentImage, { type TappedLocationData } from "../Content/ImageView/PlaceMarkers/ContentImage";
import LocationsTable from "../Content/ImageView/PlaceMarkers/LocationsTable";
import SummaryCard from "../Content/ImageView/PlaceMarkers/SummaryCard";

export const COMPACT_VIEW = 0;

export const DETAILED_VIEW = 1;

export const IMAGE_VIEW = 2;

export const LOCATION_TAPPED_EVENT = "locationTapped";

type LocationsImageMarkersDialogArgs = {
  open: boolean;
  close: () => void;
};

type MarkerCardArgs = {
  location: Location;
  number: number;
  cardParent: React.RefObject<HTMLDivElement | null>;
  scrollOnTap: boolean;
  selected?: number;
  onRemove: (mark: TappedLocationData) => void;
  onTap: (mark: TappedLocationData) => void;
};

/*
 * Declared at module level so that selecting a marker re-renders each card
 * instead of remounting it; a remount would release the card's image pin and
 * could evict an image the card goes on showing.
 */
function MarkerCard({ location, number, cardParent, scrollOnTap, selected, onRemove, onTap }: MarkerCardArgs) {
  const cardRef = useRef<HTMLLIElement | null>(null);
  const mark = { location, number, point: { left: 0, top: 0 } }; // point is unused, but necessary for type

  useEffect(() => {
    const c = cardParent.current;
    if (!c || !scrollOnTap) return;
    const onTapped = (event: Event) => {
      if ((event as CustomEvent<{ number: number }>).detail.number === number) {
        cardRef.current?.scrollIntoView({ behavior: "smooth" });
      }
    };
    c.addEventListener(LOCATION_TAPPED_EVENT, onTapped);
    return () => c.removeEventListener(LOCATION_TAPPED_EVENT, onTapped);
  }, [cardParent, scrollOnTap, number]);

  return (
    <ListItem ref={cardRef} disableGutters>
      <SummaryCard
        location={location}
        number={number}
        editable={true}
        onRemove={() => onRemove(mark)}
        selected={selected}
        onClick={() => onTap(mark)}
        fullWidth
      />
    </ListItem>
  );
}

function LocationsImageMarkersDialog({ open, close }: LocationsImageMarkersDialogArgs): React.ReactNode {
  const { t } = useTranslation("inventory");
  const { searchStore } = useStores();
  const isSingleColumnLayout = useIsSingleColumnLayout();
  const activeResult = searchStore.activeResult;
  if (!activeResult || !(activeResult instanceof ContainerModel)) throw new Error("ActiveResult must be a Container");
  const [selected, setSelected] = React.useState<TappedLocationData | null>(null);
  const [rightView, setRightView] = React.useState<number>(isSingleColumnLayout ? IMAGE_VIEW : COMPACT_VIEW);
  const cardParent = useRef<HTMLDivElement | null>(null);
  const tableParent = useRef<HTMLElement | null>(null);

  const noMarkersWarning = () =>
    activeResult.locations === null ||
    typeof activeResult.locations === "undefined" ||
    activeResult.locations.length === 0 ? (
      <Alert severity="warning">{t("container.fields.locationsImage.noMarkers")}</Alert>
    ) : null;

  const onLocationTap = (mark: TappedLocationData) => {
    setSelected(mark);
    if (isSingleColumnLayout && rightView === IMAGE_VIEW) setRightView(DETAILED_VIEW);
    const event = new CustomEvent(LOCATION_TAPPED_EVENT, {
      detail: { number: mark.number },
    });
    if (cardParent.current) {
      cardParent.current.dispatchEvent(event);
    }
    if (tableParent.current) {
      tableParent.current.dispatchEvent(event);
    }
  };

  const deleteLocation = ({ number }: { number: number }) => {
    setSelected(null);
    activeResult.deleteSortedLocation(number - 1);
  };

  const colRight = () => (
    <TitledBox>
      <Grid container sx={{ flexDirection: "column" }}>
        <Grid>
          <DialogContentText>
            <TransRichText i18nKey="inventory:container.fields.locationsImage.instructions" />
          </DialogContentText>
        </Grid>
        <Grid size={12}>
          <ContentImage
            editable
            onLocationTap={onLocationTap}
            onClearSelection={() => setSelected(null)}
            selected={selected}
          />
        </Grid>
      </Grid>
    </TitledBox>
  );

  return (
    <Layout2x1Dialog
      colLeft={
        <TitledBox>
          <Tabs
            value={rightView}
            onChange={(_, v: number) => setRightView(v)}
            indicatorColor="primary"
            textColor="primary"
          >
            <Tab
              icon={<ViewHeadlineIcon />}
              label={t("container.fields.locationsMarkersDialog.compact")}
              iconPosition="start"
              value={COMPACT_VIEW}
            />
            <Tab
              icon={<ViewAgendaOutlinedIcon />}
              label={t("container.fields.locationsMarkersDialog.detailed")}
              iconPosition="start"
              value={DETAILED_VIEW}
            />
            {isSingleColumnLayout && (
              <Tab
                icon={<ImageOutlinedIcon />}
                label={t("container.fields.locationsMarkersDialog.image")}
                iconPosition="start"
                value={IMAGE_VIEW}
              />
            )}
          </Tabs>
          {rightView === COMPACT_VIEW && (
            <Box ref={tableParent} sx={{ pr: 1 }}>
              <LocationsTable
                locations={activeResult.sortedLocations ?? []}
                onRemove={deleteLocation}
                isCompactView={rightView === COMPACT_VIEW}
                parentRef={tableParent}
                selected={selected?.number}
                onClick={onLocationTap}
              />
              {noMarkersWarning()}
            </Box>
          )}
          {rightView === DETAILED_VIEW && (
            <Box sx={{ pr: 1 }}>
              <List component="div" ref={cardParent} sx={{ mb: 1.25, flexWrap: "unset" }}>
                {noMarkersWarning()}
                {(activeResult.sortedLocations ?? []).map((location: Location, index: number) => (
                  <MarkerCard
                    location={location}
                    number={index + 1}
                    key={index}
                    cardParent={cardParent}
                    scrollOnTap={rightView === DETAILED_VIEW}
                    selected={selected?.number}
                    onRemove={deleteLocation}
                    onTap={onLocationTap}
                  />
                ))}
              </List>
            </Box>
          )}
          {isSingleColumnLayout && rightView === IMAGE_VIEW && colRight()}
        </TitledBox>
      }
      colRight={colRight()}
      open={open}
      onClose={close}
      dialogTitle={t("container.fields.locationsMarkersDialog.dialogTitle")}
      actions={
        <Button onClick={close} color="primary">
          {t("container.fields.locationsMarkersDialog.done")}
        </Button>
      }
    />
  );
}

export default observer(LocationsImageMarkersDialog);
