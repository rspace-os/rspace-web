import MenuList from "@mui/material/MenuList";
import React from "react";

const SELECT_COLUMNS_LABEL = "Select columns";
const SHOW_HIDE_ALL_LABEL = "Show/Hide All";
const CHECKBOX_SELECTION_LABEL = "Checkbox selection";
const EXPORT_LABEL = "Export";

type GridId = string | number;

type SelectionModel =
  | {
      type?: "include" | "exclude";
      ids?: Set<GridId> | Array<GridId>;
    }
  | Array<GridId>
  | undefined;

type GridColumn<Row> = {
  field?: string;
  headerName?: string;
  hide?: boolean;
  disableExport?: boolean;
  renderHeader?: () => React.ReactNode;
  renderCell?: (params: { id: GridId; field: string; row: Row; value: unknown }) => React.ReactNode;
  valueGetter?: (...args: Array<unknown>) => unknown;
  valueFormatter?: (value: unknown) => unknown;
};

type DataGridStubProps<Row> = {
  rows?: Array<Row>;
  columns?: Array<GridColumn<Row>>;
  getRowId?: (row: Row) => GridId;
  checkboxSelection?: boolean;
  rowSelectionModel?: SelectionModel;
  onRowSelectionModelChange?: (model: { type: "include"; ids: Set<GridId> }) => void;
  columnVisibilityModel?: Record<string, boolean>;
  localeText?: {
    checkboxSelectionHeaderName?: string;
    noRowsLabel?: string;
  };
  initialState?: {
    columns?: {
      columnVisibilityModel?: Record<string, boolean>;
    };
  };
  showToolbar?: boolean;
  slots?: {
    toolbar?: React.ComponentType<Record<string, unknown>>;
  };
  slotProps?: {
    toolbar?: Record<string, unknown>;
  };
  apiRef?: React.MutableRefObject<GridApi | null>;
  "aria-label"?: string;
};

type GridApi = {
  exportDataAsCsv: () => void;
  autosizeColumns: (options?: unknown) => Promise<void>;
  setRows: (rows: Array<unknown>) => void;
};

const GridApiContext = React.createContext<React.MutableRefObject<GridApi | null> | null>(null);

const toSelectedIds = (selectionModel: SelectionModel): Set<GridId> => {
  if (Array.isArray(selectionModel)) return new Set(selectionModel);
  const ids = selectionModel?.ids;
  if (!ids) return new Set();
  return ids instanceof Set ? new Set(ids) : new Set(ids);
};

export const createRowSelectionManager = (selectionModel: SelectionModel) => {
  const ids = toSelectedIds(selectionModel);
  const excludes = !Array.isArray(selectionModel) && selectionModel?.type === "exclude";
  return { has: (id: GridId) => ids.has(id) !== excludes };
};

const getColumnValue = <Row,>(row: Row, column: GridColumn<Row>): unknown => {
  const baseValue =
    typeof column.valueGetter === "function"
      ? (() => {
          const fieldValue =
            typeof column.field === "string" && row && typeof row === "object"
              ? (row as Record<string, unknown>)[column.field]
              : undefined;
          return column.valueGetter?.(fieldValue, row);
        })()
      : typeof column.field === "string" && row && typeof row === "object"
        ? (row as Record<string, unknown>)[column.field]
        : undefined;
  if (typeof column.valueFormatter === "function") {
    return column.valueFormatter(baseValue);
  }
  if (typeof column.valueGetter === "function") {
    return baseValue;
  }
  return baseValue;
};

const toText = (value: unknown): string => {
  if (value === null || value === undefined || typeof value === "boolean") {
    return "";
  }
  return String(value);
};

const escapeCsv = (value: string): string => {
  if (/[",\n]/.test(value)) return `"${value.replaceAll('"', '""')}"`;
  return value;
};

export const gridClasses = new Proxy(
  {},
  {
    get: (_target, property) => `MuiDataGrid-${String(property)}`,
  },
) as Record<string, string>;

/*
 * Mirrors MUI's generateUtilityClass: global state slots (e.g. "selected")
 * resolve to the framework-wide `Mui-<slot>` class, everything else to
 * `MuiDataGrid-<slot>`.
 */
const GLOBAL_STATE_SLOTS = new Set([
  "active",
  "checked",
  "completed",
  "disabled",
  "error",
  "expanded",
  "focused",
  "focusVisible",
  "open",
  "readOnly",
  "required",
  "selected",
]);

export const getDataGridUtilityClass = (slot: string): string =>
  GLOBAL_STATE_SLOTS.has(slot) ? `Mui-${slot}` : `MuiDataGrid-${slot}`;

export const GRID_CHECKBOX_SELECTION_COL_DEF = {
  field: "__checkbox__",
};

export const useGridApiRef = () =>
  React.useRef<GridApi>({
    exportDataAsCsv: () => {},
    autosizeColumns: () => Promise.resolve(),
    setRows: () => {},
  });

export const useGridApiContext = () => {
  const apiRef = React.useContext(GridApiContext);
  return (
    apiRef ?? {
      current: {
        exportDataAsCsv: () => {},
        autosizeColumns: () => Promise.resolve(),
        setRows: () => {},
      },
    }
  );
};

export const GridToolbarContainer = ({ children }: { children: React.ReactNode }) => (
  <div role="toolbar">{children}</div>
);

const ColumnsMenuContext = React.createContext<{
  columns: Array<{ label: string }>;
} | null>(null);

export const GridToolbarColumnsButton = () => {
  const columnsMenu = React.useContext(ColumnsMenuContext);

  // Stub renders the trigger and panel inline without an open/close toggle
  // because the toolbar slot in real usage is re-created on each parent render,
  // which would unmount any local state in jsdom tests.
  return (
    <div>
      <button type="button">{SELECT_COLUMNS_LABEL}</button>
      <div role="menu">
        <label>
          <input type="checkbox" aria-label={SHOW_HIDE_ALL_LABEL} defaultChecked />
          {SHOW_HIDE_ALL_LABEL}
        </label>
        <label>
          <input type="checkbox" aria-label={CHECKBOX_SELECTION_LABEL} defaultChecked />
          {CHECKBOX_SELECTION_LABEL}
        </label>
        {(columnsMenu?.columns ?? []).map(({ label }) => (
          <label key={label}>
            <input type="checkbox" aria-label={label} defaultChecked />
            {label}
          </label>
        ))}
      </div>
    </div>
  );
};

export const ColumnsPanelTrigger = GridToolbarColumnsButton;

export const GridToolbarExportContainer = ({
  children,
  slotProps,
}: {
  children: React.ReactNode;
  slotProps?: { button?: { disabled?: boolean; "aria-disabled"?: boolean; startIcon?: React.ReactNode } };
}) => {
  // Stub renders the trigger and menu items inline without an open/close toggle
  // because the toolbar slot in real usage is re-created on each parent render,
  // which would unmount any local state in jsdom tests.
  return (
    <div>
      <button type="button" disabled={slotProps?.button?.disabled} aria-disabled={slotProps?.button?.["aria-disabled"]}>
        {slotProps?.button?.startIcon}
        {EXPORT_LABEL}
      </button>
      <MenuList>{children}</MenuList>
    </div>
  );
};

export const Toolbar = GridToolbarContainer;

export function DataGrid<Row>({
  rows = [],
  columns = [],
  getRowId,
  checkboxSelection = false,
  rowSelectionModel,
  onRowSelectionModelChange,
  columnVisibilityModel,
  localeText,
  initialState,
  showToolbar,
  slots,
  slotProps,
  apiRef,
  "aria-label": ariaLabel,
}: DataGridStubProps<Row>) {
  const internalApiRef: React.MutableRefObject<GridApi | null> = apiRef ?? {
    current: {
      exportDataAsCsv: () => {},
      autosizeColumns: () => Promise.resolve(),
      setRows: () => {},
    },
  };
  // like the real grid, export reads the rows the grid holds: setRows replaces them until the rows prop changes
  const heldRows = React.useRef({ prop: rows, rows });
  if (heldRows.current.prop !== rows) heldRows.current = { prop: rows, rows };

  const selectedIds = toSelectedIds(rowSelectionModel);
  const effectiveColumnVisibility = {
    ...(initialState?.columns?.columnVisibilityModel ?? {}),
    ...(columnVisibilityModel ?? {}),
  };
  const visibleColumns = columns.filter((column) => {
    if (!column.field) return true;
    return effectiveColumnVisibility[column.field] !== false && column.hide !== true;
  });
  const allColumns = columns.filter((column) => column.field !== "__checkbox__" && !column.disableExport);
  const ToolbarComponent = showToolbar ? slots?.toolbar : undefined;

  internalApiRef.current = {
    exportDataAsCsv: (options?: { getRowsToExport?: () => Array<GridId>; allColumns?: boolean }) => {
      const selectedRowIds = toSelectedIds(rowSelectionModel);
      const rowIdsToExport =
        options?.getRowsToExport?.() ??
        (selectedRowIds.size > 0
          ? Array.from(selectedRowIds)
          : heldRows.current.rows.map((row, rowIndex) => (getRowId ? getRowId(row) : rowIndex)));
      const columnsToExport = (options?.allColumns ? allColumns : visibleColumns)
        .filter((column) => column.field)
        .map((column) => ({
          ...column,
          field: column.field as string,
        }));
      const exportedRows = heldRows.current.rows.filter((row, rowIndex) =>
        rowIdsToExport.includes(getRowId ? getRowId(row) : rowIndex),
      );
      const lines = [
        columnsToExport.map((column) => escapeCsv(column.headerName ?? column.field)).join(","),
        ...exportedRows.map((row) =>
          columnsToExport.map((column) => escapeCsv(toText(getColumnValue(row, column)))).join(","),
        ),
      ];
      const blob = new Blob([lines.join("\n")], { type: "text/csv" });
      window.URL.createObjectURL(blob);
    },
    autosizeColumns: () => Promise.resolve(),
    setRows: (newRows) => {
      heldRows.current.rows = newRows as Array<Row>;
    },
  };

  const toggleRow = (id: GridId, checked: boolean) => {
    const nextIds = new Set(selectedIds);
    if (checked) nextIds.add(id);
    else nextIds.delete(id);
    onRowSelectionModelChange?.({
      type: "include",
      ids: nextIds,
    });
  };

  return (
    <GridApiContext.Provider value={internalApiRef}>
      <ColumnsMenuContext.Provider
        value={{
          columns: allColumns
            .filter((column) => column.field)
            .map((column) => ({
              label: column.headerName ?? column.field ?? "",
            })),
        }}
      >
        <div>
          {ToolbarComponent ? <ToolbarComponent {...slotProps?.toolbar} /> : null}
          {/* biome-ignore lint/a11y/useSemanticElements: test stub mirrors MUI DataGrid ARIA markup */}
          <div role="grid" aria-label={ariaLabel}>
            {/* biome-ignore lint/a11y/useSemanticElements: test stub mirrors MUI DataGrid ARIA markup */}
            {/* biome-ignore lint/a11y/useFocusableInteractive: test stub mirrors MUI DataGrid ARIA markup */}
            <div role="row">
              {checkboxSelection ? (
                // biome-ignore lint/a11y/useSemanticElements: test stub mirrors MUI DataGrid ARIA markup
                // biome-ignore lint/a11y/useFocusableInteractive: test stub mirrors MUI DataGrid ARIA markup
                <div role="columnheader">{localeText?.checkboxSelectionHeaderName ?? "Select"}</div>
              ) : null}
              {visibleColumns.map((column, index) => (
                // biome-ignore lint/a11y/useSemanticElements: test stub mirrors MUI DataGrid ARIA markup
                // biome-ignore lint/a11y/useFocusableInteractive: test stub mirrors MUI DataGrid ARIA markup
                <div role="columnheader" key={column.field ?? column.headerName ?? index}>
                  {typeof column.renderHeader === "function"
                    ? column.renderHeader()
                    : (column.headerName ?? column.field ?? "")}
                </div>
              ))}
            </div>
            {rows.length === 0 ? (
              // biome-ignore lint/a11y/useSemanticElements: test stub mirrors MUI DataGrid ARIA markup
              // biome-ignore lint/a11y/useFocusableInteractive: test stub mirrors MUI DataGrid ARIA markup
              <div role="row">
                {/* biome-ignore lint/a11y/useSemanticElements: test stub mirrors MUI DataGrid ARIA markup */}
                {/* biome-ignore lint/a11y/useFocusableInteractive: test stub mirrors MUI DataGrid ARIA markup */}
                <div role="gridcell">{localeText?.noRowsLabel ?? "No rows"}</div>
              </div>
            ) : null}
            {rows.map((row, rowIndex) => {
              const id = getRowId ? getRowId(row) : rowIndex;
              return (
                // biome-ignore lint/a11y/useSemanticElements: test stub mirrors MUI DataGrid ARIA markup
                // biome-ignore lint/a11y/useFocusableInteractive: test stub mirrors MUI DataGrid ARIA markup
                <div role="row" key={String(id)}>
                  {checkboxSelection ? (
                    // biome-ignore lint/a11y/useSemanticElements: test stub mirrors MUI DataGrid ARIA markup
                    // biome-ignore lint/a11y/useFocusableInteractive: test stub mirrors MUI DataGrid ARIA markup
                    <div role="gridcell">
                      <input
                        type="checkbox"
                        // biome-ignore lint/a11y/useAriaPropsForRole: test stub mirrors MUI DataGrid ARIA markup
                        // biome-ignore lint/a11y/noRedundantRoles: test stub mirrors MUI DataGrid ARIA markup
                        role="checkbox"
                        aria-label="Select row"
                        checked={selectedIds.has(id)}
                        onChange={(event) => toggleRow(id, event.target.checked)}
                      />
                    </div>
                  ) : null}
                  {visibleColumns.map((column, columnIndex) => {
                    const value = getColumnValue(row, column);
                    const content =
                      typeof column.renderCell === "function"
                        ? column.renderCell({
                            id,
                            field: column.field ?? String(columnIndex),
                            row,
                            value,
                          })
                        : toText(value);
                    return (
                      // biome-ignore lint/a11y/useSemanticElements: test stub mirrors MUI DataGrid ARIA markup
                      // biome-ignore lint/a11y/useFocusableInteractive: test stub mirrors MUI DataGrid ARIA markup
                      <div role="gridcell" key={`${String(id)}-${column.field ?? columnIndex}`}>
                        {content}
                      </div>
                    );
                  })}
                </div>
              );
            })}
          </div>
        </div>
      </ColumnsMenuContext.Provider>
    </GridApiContext.Provider>
  );
}

export const DataGridProps = {};
export const GridColDef = {};
export const GridColumnVisibilityModel = {};
export const GridRenderCellParams = {};
export const GridRowId = {};
export const GridRowSelectionModel = {};
export const GridSlotProps = {};
export const GridSortModel = {};
export const GridValidRowModel = {};
