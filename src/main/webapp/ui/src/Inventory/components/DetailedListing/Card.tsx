import MoreHorizIcon from "@mui/icons-material/MoreHoriz";
import PhotoIcon from "@mui/icons-material/Photo";
import Box from "@mui/material/Box";
import CardMedia from "@mui/material/CardMedia";
import IconButton from "@mui/material/IconButton";
import Portal from "@mui/material/Portal";
import { useTheme } from "@mui/material/styles";
import { observer } from "mobx-react-lite";
import type React from "react";
import { useContext, useEffect, useState } from "react";
import { useTranslation } from "react-i18next";
import TimeAgoCustom from "@/components/TimeAgoCustom";
import TransRichText from "@/modules/common/i18n/TransRichText";
import CustomTooltip from "../../../components/CustomTooltip";
import DescriptionList from "../../../components/DescriptionList";
import ImagePreview from "../../../components/ImagePreview";
import RecordTypeIcon from "../../../components/RecordTypeIcon";
import StyledMenu from "../../../components/StyledMenu";
import UserDetails from "../../../components/UserDetails";
import NavigateContext from "../../../stores/contexts/Navigate";
import SearchContext from "../../../stores/contexts/Search";
import { hasRequiredPermissions, type InventoryRecord } from "../../../stores/definitions/InventoryRecord";
import ContainerModel from "../../../stores/models/ContainerModel";
import InstrumentModel from "../../../stores/models/InstrumentModel";
import InventoryBaseRecord from "../../../stores/models/InventoryBaseRecord";
import SampleModel from "../../../stores/models/SampleModel";
import SubSampleModel from "../../../stores/models/SubSampleModel";
import useStores from "../../../stores/use-stores";
import { UserCancelledAction } from "../../../util/error";
import { menuIDs } from "../../../util/menuIDs";
import { preventEventBubbling } from "../../../util/Util";
import ContentsChips from "../../Container/Content/ContentsChips";
import { useRetainedImage } from "../../useRetainedImage";
import contextActions from "../ContextMenu/ContextActions";
import { useProcessAvailable } from "../ContextMenu/useProcessAvailable";
import { RecordLink } from "../RecordLink";
import CardStructure from "./CardStructure";

type CardArgs = {
  record: InventoryRecord;
};

type ContentItem = React.ComponentProps<typeof DescriptionList>["content"][number];

/**
 * The full image preview of a card, pinned while it is open. It closes when
 * the image cannot be shown or the record moves to another image: the
 * lightbox keeps the URL it opened with, which may be revoked once replaced.
 */
const CardImagePreview = observer(function CardImagePreview({
  record,
  onClose,
}: {
  record: InventoryBaseRecord;
  onClose: () => void;
}): React.ReactNode {
  const { failed } = useRetainedImage(record, "image");
  const [size, setSize] = useState<{ width: number; height: number } | null>(null);
  const missing = !record.image && !record.imageLoading && !record._links.image;
  const [openedOn, setOpenedOn] = useState<string | null>(null);
  if (record.image && openedOn === null) setOpenedOn(record.image);
  const replaced = openedOn !== null && record.image !== openedOn;
  useEffect(() => {
    if (failed || missing || replaced) onClose();
  }, [failed, missing, replaced, onClose]);
  if (!record.image || replaced) return null;
  return (
    <Portal>
      <ImagePreview closePreview={onClose} link={record.image} size={size} setSize={setSize} />
    </Portal>
  );
});

function RecordCard({ record }: CardArgs): React.ReactNode {
  const { search, disabled, isChild, scopedResult, differentSearchForSettingActiveResult } = useContext(SearchContext);
  const { searchStore, uiStore } = useStores();
  const { useNavigate } = useContext(NavigateContext);
  const navigate = useNavigate();
  const theme = useTheme();
  const { t } = useTranslation("inventory");

  const activateResult = (r: InventoryRecord) => {
    differentSearchForSettingActiveResult
      .setActiveResult(r)
      .then(() => {
        uiStore.setVisiblePanel("right");
      })
      .catch((e) => {
        if (e instanceof UserCancelledAction) return;
        throw e;
      });
  };

  const navigateToResult = (r: InventoryRecord) => {
    if (!scopedResult) throw new Error("A scoped record has not been assigned to this search");
    const params = searchStore.fetcher.generateNewQuery({
      parentGlobalId: scopedResult.globalId,
    });
    navigate(`/inventory/search?${params.toString()}`, {
      skipToParentContext: true,
    });
    activateResult(r);
  };

  const [previewOpen, setPreviewOpen] = useState(false);
  const fetching = previewOpen && !record.image;

  const [anchorEl, setAnchorEl] = useState<HTMLElement | null>(null);

  const isFilteredOut = search.alwaysFilterOut(record);
  const hasPermission = hasRequiredPermissions(record.permittedActions, search.uiConfig?.requiredPermissions);
  const cardIsGreyedOut = isFilteredOut || !hasPermission;
  const filteredOutReason = isFilteredOut ? search.uiConfig?.alwaysFilteredOutReason : undefined;
  const tooltipText = filteredOutReason ?? (!hasPermission ? t("detailedListing.card.requiredPermissions") : undefined);

  const processAvailable = useProcessAvailable();

  const menuItems = contextActions({
    selectedResults: [record],
    menuID: menuIDs.CARD,
    closeMenu: () => setAnchorEl(null),
    forceDisabled: search.processingContextActions ? t("contextMenu.actionInProgress") : "",
    basketSearch: search.fetcher.basketSearch,
    processAvailable,
  })("menuitem");

  const navigateOnClick = !disabled && !anchorEl && !cardIsGreyedOut && Boolean(isChild);
  const greyOut = cardIsGreyedOut && !tooltipText;

  const fullAccess = record.readAccessLevel === "full";
  const notPublic = record.readAccessLevel !== "public";
  const contentItems: Array<ContentItem> = [];
  if (fullAccess && record instanceof ContainerModel) {
    contentItems.push({
      label: t("detailedListing.card.contentLabels.contents"),
      value: <ContentsChips record={record} />,
    });
  }
  if (fullAccess && record instanceof SampleModel) {
    contentItems.push({ label: t("detailedListing.card.contentLabels.totalQuantity"), value: record.quantityLabel });
  }
  if (fullAccess && record instanceof SubSampleModel) {
    contentItems.push({ label: t("detailedListing.card.contentLabels.quantity"), value: record.quantityLabel });
  }
  if (notPublic && record instanceof SubSampleModel) {
    contentItems.push({
      label: t("detailedListing.card.contentLabels.sample"),
      value: <RecordLink record={record.sample} overflow />,
      reducedPadding: true,
    });
  }
  if (record.owner) {
    contentItems.push({
      label: t("detailedListing.card.contentLabels.owner"),
      value: <UserDetails userId={record.owner.id} fullName={record.owner.fullName} position={["bottom", "right"]} />,
      reducedPadding: true,
    });
  }
  if (
    notPublic &&
    (record instanceof SubSampleModel || record instanceof ContainerModel || record instanceof InstrumentModel) &&
    record.immediateParentContainer
  ) {
    contentItems.push({
      label: t("detailedListing.card.contentLabels.location"),
      value: (
        <Box sx={{ mt: 0.5 }}>
          <RecordLink record={record.immediateParentContainer} overflow />
        </Box>
      ),
      below: true,
    });
  }

  const card = (
    <CardStructure
      sx={{
        transition: "filter .2s ease-in-out, opacity .2s ease-in-out",
        cursor: navigateOnClick ? "pointer" : "default",
        height: "100%",
        ...(greyOut ? { filter: "grayscale(1)", pointerEvents: "none", opacity: 0.6 } : {}),
      }}
      deleted={record.deleted}
      image={
        record.thumbnail ? (
          <CardMedia
            sx={{
              height: "100%",
              cursor: fetching ? "progress" : "zoom-in",
              backgroundSize: "contain",
            }}
            title={record.name}
            image={record.thumbnail}
            onClick={() => {
              if (record instanceof InventoryBaseRecord) setPreviewOpen(true);
            }}
          />
        ) : (
          <CardMedia
            sx={{
              display: "flex",
              backgroundColor: (theme) => theme.palette.primary.saturated,
              opacity: "0.3",
              height: "100%",
            }}
          >
            <PhotoIcon
              sx={{
                color: "white",
                margin: "auto auto",
                fontSize: "5em",
              }}
            />
          </CardMedia>
        )
      }
      headerAvatar={<RecordTypeIcon record={record} color={record.deleted ? theme.palette.deletedGrey : undefined} />}
      title={record.name}
      subheader={record.cardTypeLabel}
      headerAction={
        <>
          <IconButton
            sx={{ p: 1 }}
            onClick={preventEventBubbling((e: React.MouseEvent<HTMLButtonElement>) => setAnchorEl(e.currentTarget))}
          >
            <MoreHorizIcon fontSize="small" />
          </IconButton>
          <StyledMenu
            anchorEl={anchorEl}
            open={Boolean(anchorEl)}
            onClose={() => setAnchorEl(null)}
            disableAutoFocusItem={true}
          >
            {menuItems.filter(({ hidden }) => !hidden).map(({ component }) => component)}
          </StyledMenu>
        </>
      }
      content={<DescriptionList content={contentItems} />}
      contentFooter={
        record.readAccessLevel === "full" ? (
          <Box
            sx={{
              m: (theme) => theme.spacing(0, 1, 1, 1),
              color: "text.secondary",
              fontSize: "0.8em",
            }}
          >
            <TransRichText
              i18nKey="inventory:detailedListing.card.modifiedBy"
              values={{ name: record.modifiedByFullName }}
              components={{
                timeAgo: <TimeAgoCustom time={record.lastModified} compact />,
              }}
            />
          </Box>
        ) : null
      }
      onClick={() => {
        if (disabled || anchorEl || cardIsGreyedOut) {
          return;
        }
        if (isChild ?? false) {
          navigateToResult(record);
        } else {
          activateResult(record);
        }
      }}
    />
  );

  return (
    <>
      {previewOpen && record instanceof InventoryBaseRecord && (
        <CardImagePreview record={record} onClose={() => setPreviewOpen(false)} />
      )}
      {tooltipText ? (
        <CustomTooltip title={tooltipText}>
          <Box aria-disabled="true" sx={{ filter: "grayscale(1)", opacity: 0.6 }}>
            <Box sx={{ pointerEvents: "none" }}>{card}</Box>
          </Box>
        </CustomTooltip>
      ) : (
        card
      )}
    </>
  );
}

export default observer(RecordCard);
