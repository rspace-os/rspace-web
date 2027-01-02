import Box from "@mui/material/Box";
import Skeleton from "@mui/material/Skeleton";
import Table from "@mui/material/Table";
import TableBody from "@mui/material/TableBody";
import TableCell, { tableCellClasses } from "@mui/material/TableCell";
import TableContainer from "@mui/material/TableContainer";
import TableHead from "@mui/material/TableHead";
import TableRow from "@mui/material/TableRow";
import visuallyHidden from "@mui/utils/visuallyHidden";
import { runInAction } from "mobx";
import { observer, useLocalObservable } from "mobx-react-lite";
import React, { type KeyboardEvent, type MouseEvent, useContext, useEffect, useRef, useState } from "react";
import { useTranslation } from "react-i18next";
import SearchContext from "../../../../stores/contexts/Search";
import type { Location } from "../../../../stores/definitions/Container";
import ContainerModel from "../../../../stores/models/ContainerModel";
import useStores from "../../../../stores/use-stores";
import { preventEventBubbling } from "../../../../util/Util";
import * as DragAndDrop from "../DragAndDrop";
import { canStartDrag } from "../DragAndDrop/Draggable";
import Dragger from "../Dragger";
import LocationContent from "../LocationContent";
import GridCell, { type GridCellArgs } from "./GridCell";

type Coord = {
  x: number;
  y: number;
};

type MouseDownPointType = {
  event: MouseEvent;
  offset: {
    left: number;
    top: number;
    right: number;
    bottom: number;
  };
  clickTimeout: NodeJS.Timeout;
} | null;

/**
 * This component is a performance improvement for the columnar hover effect.
 * If every GridCell were to check whether its columnIndex is in
 * columnsUnderHover then every GridCell would have to re-render whenever
 * columnsUnderHover changed. Instead, we only re-render the GridCells whose
 * columnIndex has either been added or removed from columnsUnderHover since
 * the last render, reducing the performance characteristics thusly:
 *
 * Before:
 *    timeToRender(GridCell) * numOfRows * numOfColumns
 *
 * After:
 *    (timeToRender(WrappedGridCell) * numOfRows * numOfColumns) +
 *    (timeToRender(GridCell) * numOfRows * 2)
 *
 * Given that GridCell is a lot more costly to render with all of its
 * drag-and-drop functionality, plus the LocationContent that is passed as its
 * children, this works out to reduce the amount of time a re-render takes and
 * results in the hover effect remaining closer to the user's cursor.
 * We have to use this wrapper component because ContentGrid itself defines
 * columnsUnderHover and thus doesn't re-render when it is mutated.
 */
const WrappedGridCell = observer((props: Omit<GridCellArgs, "hoverEffect">) => {
  const hoverEffect = props.columnsUnderHover.has(props.columnIndex);
  return <GridCell {...props} hoverEffect={hoverEffect} />;
});

const tableSx = {
  WebkitTouchCallout: "none",
  WebkitUserSelect: "none",
  userSelect: "none",
  cursor: "crosshair",
  tableLayout: "fixed",
  minWidth: "calc(100% - 8px)",
  width: "unset",
  maxWidth: "calc(100% - 8px)",
  "& th": {
    maxWidth: 0,
  },
  [`& .${tableCellClasses.head}`]: {
    borderBottom: "none",
  },
  "& *": {
    outline: "none",
  },
  [`& .${tableCellClasses.root}:focus`]: {
    backgroundColor: "unset",
  },
} as const;

interface LoadedContentProps {
  container: ContainerModel;
}

const LoadedContent = observer(({ container }: LoadedContentProps) => {
  const { t } = useTranslation("inventory");
  const { search } = React.useContext(SearchContext);
  const { moveStore } = useStores();
  const columnsUnderHover = useLocalObservable(() => new Set<number>());

  /*
   * This coordinate specifies the roving tab-index.
   * When user tabs to the table, initially the first cell has focus.
   * They can then use the arrow keys, as implemented below, to move that
   * focus. If they then tab away from the table and back again, the last cell
   * they had focussed is remembered and returned to.
   * Note that this is implemeted with 1-based indexing, just like the data
   * model.
   */
  const [tabIndexCoord, setTabIndexCoord] = useState<Coord>({ x: 1, y: 1 });

  /*
   * Whilst elements within the table have focus, this variable is set to the
   * tabIndexCoord. When nothing in the table has focus this is set to null.
   */
  const [focusCoord, setFocusCoord] = useState<Coord | null>(null);

  /*
   * When using the arrow keys with shift held down, the region of selected
   * locations expands relative to the current focussed location and the
   * location that had focus when the shift key began being held down. This
   * state variables holds that later coordinate for the duration of the shift
   * key being held.
   */
  const [shiftOrigin, setShiftOrigin] = useState<Coord | null>(null);

  /*
   * In a selection-only grid, the locations the current Shift+Arrow range
   * added. Locations picked before the range began are kept as it grows or
   * shrinks.
   */
  const shiftRange = useRef<Set<Location>>(new Set());

  /*
   * When the user taps anywhere inside the table, initially we want to do
   * nothing but record where they tapped. If after 500ms they have neither
   * moved the cursor nor releases the click then drag-and-drop should be
   * begin. If they release the cursor without moving it then just that one
   * tapped location should be selected. If they move the cursor without
   * releasing the tap then drag selection should instead start.
   */
  const [mouseDownPoint, setMouseDownPoint] = useState<MouseDownPointType>(null);

  const tableRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    if (tableRef.current?.contains(document.activeElement)) {
      setFocusCoord(tabIndexCoord);
    } else {
      setFocusCoord(null);
    }
  }, [document.activeElement]);

  const topLeftCellRef = useRef<HTMLTableCellElement | null>(null);
  const { disabled } = useContext(SearchContext);

  const [keyboardTips, setKeyboardTips] = useState(false);
  // A click focuses the cell too, but the tips are for keyboard users.
  const focusFromPointer = useRef(false);
  const tipsTimeout = useRef<ReturnType<typeof setTimeout> | undefined>(undefined);
  const hideKeyboardTips = () => {
    clearTimeout(tipsTimeout.current);
    setKeyboardTips(false);
  };
  useEffect(() => () => clearTimeout(tipsTimeout.current), []);
  const instructionsId = React.useId();

  /*
   * When DndKit's keyboard-driven drag-and-drop mode is active, we don't want
   * arrow keys to change the selection of the locations. This boolean variable
   * records whether we're in the keyboard-driven drag-and-drop mode (it is set
   * by "space" and unset by "enter", "return", and "escape"; the default keys)
   * and when set all other keys are prevented from doing anything.
   */
  const [inKeyboardDragAndDropMode, setInKeyboardDragAndDropMode] = useState(false);

  /*
   * Why a key press did not select. Each refusal gets an id from a counter that
   * never resets, so that a repeated message replaces the live region's content
   * and is announced again.
   */
  const [announcement, setAnnouncement] = useState<{ id: number; text: string } | null>(null);
  const announcementId = useRef(0);
  const announce = (text: string) => setAnnouncement({ id: ++announcementId.current, text });

  const findLocation = (col: { value: number }, row: { value: number }): Location => {
    const loc = container.findLocation(col.value, row.value);
    if (!loc) throw new Error("Could not find location");
    return loc;
  };

  return (
    <>
      <TableContainer
        component="div"
        onMouseUp={() => {
          if (mouseDownPoint) {
            clearTimeout(mouseDownPoint.clickTimeout);
            // Use type assertion for DOM MouseEvent compatibility
            // Using any here to work around React and DOM MouseEvent incompatibility
            container.startSelection(mouseDownPoint.event, mouseDownPoint.offset);
            setMouseDownPoint(null);
          }
          container.stopSelection(search);
        }}
        ref={tableRef}
      >
        <Table
          stickyHeader
          aria-label={t("container.content.gridViewLabel")}
          role="grid"
          aria-multiselectable="true"
          sx={tableSx}
          padding="normal"
          size="small"
          aria-describedby={instructionsId}
          onFocus={(e) => {
            if (!focusFromPointer.current && !e.currentTarget.contains(e.relatedTarget)) {
              setKeyboardTips(true);
              clearTimeout(tipsTimeout.current);
              tipsTimeout.current = setTimeout(() => setKeyboardTips(false), 6000);
            }
            setFocusCoord((current) => current ?? tabIndexCoord);
          }}
          onBlur={(e) => {
            if (e.currentTarget.contains(e.relatedTarget)) return;
            hideKeyboardTips();
            focusFromPointer.current = false;
          }}
          onMouseDown={(e) => {
            if (e.currentTarget === tableRef.current) return; // ignore taps to scrollbar
            if (!disabled) {
              setMouseDownPoint({
                event: { ...e },
                offset: {
                  left: topLeftCellRef.current?.clientWidth ?? 0,
                  top: topLeftCellRef.current?.clientHeight ?? 0,
                  right: 0,
                  bottom: 0,
                },
                clickTimeout: setTimeout(() => {
                  // if after 300ms the click is still being held
                  // then cancel it because drag-and-drop is starting
                  setMouseDownPoint(null);
                }, 300),
              });
            }
          }}
          onMouseMove={(e) => {
            if (!disabled) {
              if (mouseDownPoint) {
                clearTimeout(mouseDownPoint.clickTimeout);
                container.startSelection(mouseDownPoint.event, mouseDownPoint.offset);
                setMouseDownPoint(null);
              }
              // Use type assertion for DOM MouseEvent compatibility
              // Using any here to work around React and DOM MouseEvent incompatibility
              container.moveSelection(e, {
                left: topLeftCellRef.current?.clientWidth ?? 0,
                top: topLeftCellRef.current?.clientHeight ?? 0,
                right: 0,
                bottom: 0,
              });
            }
          }}
          onKeyDown={(e: KeyboardEvent) => {
            focusFromPointer.current = false;
            if (e.key === " " || e.key.startsWith("Arrow")) hideKeyboardTips();
            /*
             * A grid without drag-and-drop is used only to choose locations, so
             * it follows the WAI-ARIA grid multi-select model: arrows move focus,
             * Space toggles the focused location, Escape clears the selection.
             */
            const selectionOnly = search.uiConfig.dragAndDropDisabled;
            if (e.key === " " && !selectionOnly && !inKeyboardDragAndDropMode) {
              const focused = focusCoord && container.findLocation(focusCoord.x, focusCoord.y);
              if (focused && canStartDrag(container, focused, search, moveStore)) {
                setInKeyboardDragAndDropMode(true);
              } else {
                e.preventDefault();
                announce(t("container.content.keyboard.nothingToMove"));
              }
              return;
            }
            if (inKeyboardDragAndDropMode && (e.key === "Enter" || e.key === "Return" || e.key === "Escape")) {
              setInKeyboardDragAndDropMode(false);
              return;
            }
            if (inKeyboardDragAndDropMode) return;

            if (!focusCoord) throw new Error("A cell must have focus for key events to be handled");
            const { onlyAllowSelectingEmptyLocations: emptyOnly, selectionLimit } = search.uiConfig;
            if (e.key === " ") {
              e.preventDefault();
              const focused = container.findLocation(focusCoord.x, focusCoord.y);
              if (!focused) return;
              const wasSelected = focused.selected;
              container.onSelect(focused, search);
              setShiftOrigin(null);
              if (wasSelected || focused.selected) setAnnouncement(null);
              else if (!focused.isSelectable(search)) announce(t("container.content.keyboard.occupied"));
              else
                announce(
                  t("container.content.keyboard.limitReached", { count: container.selectedLocations?.length ?? 0 }),
                );
              return;
            }
            setAnnouncement(null);
            if (e.key === "Escape") {
              setShiftOrigin(null);
              container.toggleAllLocations(false);
              e.preventDefault();
              if (selectionOnly) {
                // Grids used only to choose locations sit in dialogs, which would otherwise close on Escape.
                e.stopPropagation();
                return;
              }
              const focused = container.findLocation(focusCoord.x, focusCoord.y);
              if (focused) focused.toggleSelected(true);
            }

            const newCoord: {
              [key: string]: (coord: Coord) => Coord;
            } = {
              ArrowRight: ({ x, y }) => ({
                x: Math.min(x + 1, container.columns.length),
                y,
              }),
              ArrowLeft: ({ x, y }) => ({
                x: Math.max(x - 1, 1),
                y,
              }),
              ArrowDown: ({ x, y }) => ({
                x,
                y: Math.min(y + 1, container.rows.length),
              }),
              ArrowUp: ({ x, y }) => ({
                x,
                y: Math.max(y - 1, 1),
              }),
            };
            if (!(e.key in newCoord)) return;
            e.preventDefault();
            const { x, y } = newCoord[e.key](focusCoord);

            const origin = e.shiftKey ? (shiftOrigin ?? focusCoord) : { x, y };
            const left = Math.min(x, origin.x);
            const right = Math.max(x, origin.x);
            const top = Math.min(y, origin.y);
            const bottom = Math.max(y, origin.y);

            const inRectangle = (container.locations ?? []).filter(
              (l) =>
                l.coordX >= left &&
                l.coordX <= right &&
                l.coordY >= top &&
                l.coordY <= bottom &&
                (!emptyOnly || l.selected || l.isSelectable(search)),
            );
            let toSelect = new Set(inRectangle.slice(0, emptyOnly ? selectionLimit : Infinity));
            if (selectionOnly && e.shiftKey) {
              const previousRange = shiftOrigin ? shiftRange.current : new Set<Location>();
              const earlierPicks = new Set((container.selectedLocations ?? []).filter((l) => !previousRange.has(l)));
              const room = Math.max(selectionLimit - earlierPicks.size, 0);
              const candidates = inRectangle.filter((l) => !earlierPicks.has(l));
              const range = candidates.slice(0, room);
              if (candidates.length > room)
                announce(t("container.content.keyboard.limitReached", { count: earlierPicks.size + range.length }));
              shiftRange.current = new Set(range);
              toSelect = new Set([...earlierPicks, ...range]);
            }
            if (!selectionOnly || e.shiftKey) {
              // Cells already in the right state are left alone, so the Move dialog's staged previews survive.
              container.locations?.forEach((l) => {
                if (l.selected && !toSelect.has(l)) l.toggleSelected(false);
              });
              container.locations?.forEach((l) => {
                if (!l.selected && toSelect.has(l)) l.toggleSelected(true);
              });
            }

            setShiftOrigin(e.shiftKey ? (shiftOrigin ?? focusCoord) : null);
            setFocusCoord({ x, y });
            setTabIndexCoord({ x, y });
          }}
        >
          <TableHead>
            <TableRow>
              <TableCell align="center" ref={topLeftCellRef} onMouseDown={preventEventBubbling()}>
                <Box component="span" sx={visuallyHidden}>
                  {t("container.content.rowHeaderLabel")}
                </Box>
              </TableCell>
              {container.columns.map((column, columnIndex) => (
                <TableCell
                  key={column.label}
                  align="center"
                  onMouseDown={preventEventBubbling()}
                  onMouseEnter={() => {
                    runInAction(() => {
                      columnsUnderHover.add(columnIndex);
                    });
                  }}
                  onMouseLeave={() => {
                    runInAction(() => {
                      columnsUnderHover.delete(columnIndex);
                    });
                  }}
                >
                  {column.label}
                </TableCell>
              ))}
            </TableRow>
          </TableHead>
          <TableBody>
            {container.rows.map((row) => (
              <TableRow hover tabIndex={-1} key={`row-${row.value}`}>
                <TableCell variant="head" align="center" onMouseDown={preventEventBubbling()} role="rowheader">
                  {row.label}
                </TableCell>
                {container.initializedLocations &&
                  container.columns.map((col, index) => {
                    const location = findLocation(col, row);
                    return (
                      <WrappedGridCell
                        width={`calc(100% / ${container.columns.length})`}
                        key={`row-${row.value}-col-${col.value}`}
                        location={location}
                        parentRef={tableRef}
                        columnsUnderHover={columnsUnderHover}
                        columnIndex={index}
                        onPointerFocus={(coord) => {
                          focusFromPointer.current = true;
                          setTabIndexCoord(coord);
                          setFocusCoord(coord);
                          setShiftOrigin(null);
                        }}
                      >
                        <LocationContent
                          location={location}
                          container={container}
                          tabIndex={tabIndexCoord.x === col.value && tabIndexCoord.y === row.value ? 0 : -1}
                          hasFocus={focusCoord?.x === col.value && focusCoord?.y === row.value}
                        />
                      </WrappedGridCell>
                    );
                  })}
              </TableRow>
            ))}
          </TableBody>
        </Table>
        <Dragger container={container} parentRef={tableRef} />
      </TableContainer>
      <Box role="status" sx={visuallyHidden}>
        {announcement && <span key={announcement.id}>{announcement.text}</span>}
      </Box>
      <Box id={instructionsId} sx={visuallyHidden}>
        {search.uiConfig.dragAndDropDisabled
          ? t("container.content.keyboard.selectionTips")
          : t("container.content.keyboard.tips")}
      </Box>
      {/* Sticky inside the scrolling content, so in a dialog it sits above the footer's buttons. */}
      {(keyboardTips || inKeyboardDragAndDropMode) && (
        <Box
          role="note"
          sx={{
            position: "sticky",
            bottom: 0,
            px: 1,
            py: 0.5,
            typography: "body2",
            bgcolor: "background.paper",
            borderTop: 1,
            borderColor: "divider",
          }}
        >
          {inKeyboardDragAndDropMode
            ? t("container.content.keyboard.dragTips")
            : search.uiConfig.dragAndDropDisabled
              ? t("container.content.keyboard.selectionTips")
              : t("container.content.keyboard.tips")}
        </Box>
      )}
    </>
  );
});

const ContentGrid: React.FC = () => {
  const { scopedResult } = useContext(SearchContext);
  if (!(scopedResult && scopedResult instanceof ContainerModel))
    throw new Error("Search context's scopedResult must be a ContainerModel");
  const container: ContainerModel = scopedResult;

  return (
    <>
      {(!container.initializedLocations || container.loading) && (
        <TableContainer>
          <Table stickyHeader role="grid" sx={tableSx} padding="normal" size="small">
            <TableHead>
              <TableRow>
                <TableCell align="center"></TableCell>
                {container.columns.map((column) => (
                  <TableCell key={column.label} align="center">
                    {column.label}
                  </TableCell>
                ))}
              </TableRow>
            </TableHead>
            <TableBody>
              {container.rows.map((row) => (
                <TableRow key={`row-${row.value}`}>
                  <TableCell variant="head" align="center">
                    {row.label}
                  </TableCell>
                  {container.columns.map((col) => (
                    <TableCell
                      key={`row-${row.value}-col-${col.value}`}
                      sx={{
                        p: 0.5,
                        borderBottom: "none",
                      }}
                    >
                      <Skeleton
                        variant="rectangular"
                        /*
                         * These dimensions are chosen to copy the size the
                         * content of the cells once the data has loaded.
                         */
                        width={30}
                        height={30}
                        sx={{ mx: "auto" }}
                      />
                    </TableCell>
                  ))}
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </TableContainer>
      )}
      {container.initializedLocations && !container.loading && (
        <DragAndDrop.Context container={container} supportKeyboard supportMultiple>
          <LoadedContent container={container} />
        </DragAndDrop.Context>
      )}
    </>
  );
};

export default observer(ContentGrid);
