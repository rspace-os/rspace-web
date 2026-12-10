import FormControl from "@mui/material/FormControl";
import InputAdornment from "@mui/material/InputAdornment";
import MenuItem from "@mui/material/MenuItem";
import Select, { type SelectChangeEvent, selectClasses } from "@mui/material/Select";
import { observer } from "mobx-react-lite";
import type React from "react";
import { useTranslation } from "react-i18next";
import useStores from "../../stores/use-stores";
import baseTheme from "../../theme";

type UnitSelectArgs = {
  /**
   * A list of categories of units, as defined in the UnitStore.
   * E.g. `[ "volume", "mass" ]` to get "ml", "kg", etc. in the menu
   */
  categories: Array<string>;

  /**
   * The UnitId of the selected unit, as defined in the UnitStore, and
   * ultimately from the API. Whilst it is a numerical value, the specific
   * value is not significant and is purely a consistent identifier to a
   * particular unit.
   */
  value: number;

  handleChange: (event: SelectChangeEvent<number>) => void;
  disabled?: boolean;

  /** Names the select after its field; defaults to the generic "Quantity units". */
  ariaLabel?: string;
};

function UnitSelect({ disabled, handleChange, value, categories, ariaLabel }: UnitSelectArgs): React.ReactNode {
  const { t } = useTranslation("common");
  const { unitStore } = useStores();

  return (
    <InputAdornment position="end">
      <FormControl>
        <Select<number>
          disabled={disabled}
          onChange={handleChange}
          inputProps={{
            "aria-label": ariaLabel ?? t("inputs.unitSelect.quantityUnits"),
          }}
          // A non-positive id means "no unit chosen" (e.g. after amounts are cleared for a new
          // process); render the dropdown empty rather than as an out-of-range value.
          value={value > 0 ? value : ""}
          size="small"
          sx={{
            [`& .${selectClasses.select}`]: {
              mt: 0.25,
              pt: 0.5,
              borderRadius: 0,
              mb: 0.25,
              pb: 0.5,
              ":focus": {
                borderRadius: 0,
              },
              // The outline border is removed below, so keyboard focus needs its own indicator. The
              // base theme's dark primary keeps at least 3:1 against white, near-white and dark
              // surfaces (WCAG 1.4.11); the page accent and the lighter primary do not.
              "&:focus-visible": {
                outline: `2px solid ${baseTheme.palette.primary.dark}`,
                outlineOffset: "-2px",
              },
            },
            "& fieldset": {
              border: "none",
            },
          }}
        >
          {unitStore.unitsOfCategory(categories).map((u) => (
            <MenuItem key={u.id} value={u.id}>
              {u.label}
            </MenuItem>
          ))}
        </Select>
      </FormControl>
    </InputAdornment>
  );
}

export default observer(UnitSelect);
