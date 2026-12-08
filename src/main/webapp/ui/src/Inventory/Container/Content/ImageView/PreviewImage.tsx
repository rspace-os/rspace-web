import Box from "@mui/material/Box";
import { observer } from "mobx-react-lite";
import React, { useContext, useLayoutEffect, useRef, useState } from "react";
import { useTranslation } from "react-i18next";
import SearchContext from "../../../../stores/contexts/Search";
import ContainerModel from "../../../../stores/models/ContainerModel";
import OverlayLoadingSpinner from "../../../components/OverlayLoadingSpinner";
import EmptyListing from "../../../Search/components/EmptyListing";
import { useRetainedImage } from "../../../useRetainedImage";
import * as DragAndDrop from "../DragAndDrop";
import Dragger from "../Dragger";
import LocationContent from "../LocationContent";
import LocationWrapper from "./LocationWrapper";

function PreviewImage(): React.ReactNode {
  const { t } = useTranslation("inventory");
  const { scopedResult, search } = useContext(SearchContext);

  const noSelection = search.uiConfig.selectionMode === "NONE";
  if (!(scopedResult && scopedResult instanceof ContainerModel))
    throw new Error("Search context's scopedResult must be a ContainerModel");
  const container: ContainerModel = scopedResult;
  if (!container.locations) throw new Error("Container locations must be known.");
  useRetainedImage(container, "locationsImage");

  const [img, setImg] = useState<HTMLImageElement | null>(null);
  // Observe changes to the size of the image
  const [imageDimensions, setImageDimensions] = useState<{
    width: number;
    height: number;
  } | null>(null);
  const resizeObserver = useRef(
    new ResizeObserver((entries) => {
      const { width, height } = entries[0].target.getBoundingClientRect();
      setImageDimensions({ width, height });
    }),
  );
  const imgRef = useRef<HTMLImageElement | null>(null);

  useLayoutEffect(() => {
    const currentImgRef = imgRef.current;
    const currentResizeObserver = resizeObserver.current;
    if (currentImgRef) {
      currentResizeObserver.observe(currentImgRef);
    }
    return () => {
      if (currentImgRef) currentResizeObserver.unobserve(currentImgRef);
    };
  }, [img]);

  /*
   * When the user taps anywhere inside the image, initially we want to do
   * nothing but record where they tapped. If after 500ms they have neither
   * moved the cursor nor releases the click then drag-and-drop should be
   * begin. If they release the cursor without moving it then just that one
   * tapped location should be selected. If they move the cursor without
   * releasing the tap then drag selection should instead start.
   */
  const [mouseDownPoint, setMouseDownPoint] = React.useState<{
    event: React.MouseEvent;
    clickTimeout: ReturnType<typeof setTimeout>;
  } | null>(null);

  return (
    <DragAndDrop.Context container={container}>
      <Box
        sx={{ position: "relative", m: 1 }}
        onMouseDown={(e: React.MouseEvent) => {
          if (noSelection) return;
          setMouseDownPoint({
            event: { ...e },
            clickTimeout: setTimeout(() => {
              // if after 300ms the click is still being held
              // then cancel it because drag-and-drop is starting
              setMouseDownPoint(null);
            }, 300),
          });
        }}
        onMouseUp={() => {
          if (noSelection) return;

          if (mouseDownPoint) {
            clearTimeout(mouseDownPoint.clickTimeout);
            container.startSelection(mouseDownPoint.event);
            setMouseDownPoint(null);
          }
          container.stopSelection(search);
        }}
        onMouseMove={(e: React.MouseEvent) => {
          if (noSelection) return;
          if (mouseDownPoint) {
            clearTimeout(mouseDownPoint.clickTimeout);
            container.startSelection(mouseDownPoint.event);
            setMouseDownPoint(null);
          }
          container.moveSelection(e);
        }}
      >
        <Box
          component="img"
          src={container.locationsImage || undefined}
          alt={t("container.content.previewAlt", { name: container.name })}
          sx={{
            width: "auto",
            height: "auto",
            maxWidth: "100%",
            userSelect: "none",
            cursor: "crosshair",
          }}
          onLoad={({ target }) => {
            setImg(target as HTMLImageElement);
          }}
          onMouseDown={(e) => {
            e.preventDefault();
          }}
          ref={imgRef}
        />
        {container.initializedLocations && !container.loading && (
          <>
            {img && imageDimensions
              ? container.locations?.map((location) => (
                  <LocationWrapper
                    key={`${location.coordX}-${location.coordY}`}
                    location={location}
                    parentRect={imageDimensions}
                  >
                    <LocationContent
                      location={location}
                      container={container}
                      /*
                       * PreviewImage is not keyboard accessible (although it ought
                       * to be to be compliant with the WCAG standard. As such,
                       * there is never a time when the locations have focus.
                       */
                      hasFocus={false}
                    />
                  </LocationWrapper>
                ))
              : container.globalId && <EmptyListing parentGlobalId={container.globalId} />}
            <Dragger container={container} parentRef={imgRef} />
          </>
        )}
        {(container.locationsImage ? container.loading : container.locationsImageLoading) && <OverlayLoadingSpinner />}
      </Box>
    </DragAndDrop.Context>
  );
}

export default observer(PreviewImage);
