import Box from "@mui/material/Box";
import Button from "@mui/material/Button";
import FormLabel from "@mui/material/FormLabel";
import Grid from "@mui/material/Grid";
import InputAdornment from "@mui/material/InputAdornment";
import MenuItem from "@mui/material/MenuItem";
import Select, { type SelectChangeEvent } from "@mui/material/Select";
import Stack from "@mui/material/Stack";
import { observer } from "mobx-react-lite";
import React, { useEffect, useRef, useState } from "react";
import { useTranslation } from "react-i18next";
import NumericTextField from "../../../components/Inputs/NumericTextField";
import {
  CELSIUS,
  FAHRENHEIT,
  formatTemperature,
  isValidTemperature,
  KELVIN,
  LIQUID_NITROGEN,
  type Temperature,
  type TemperatureScale,
  temperatureFromTo,
  temperatureProblem,
} from "../../../stores/definitions/Units";
import { amountIsStorable, parseTypedNumber } from "../../../util/decimals";
import BatchFormField from "../../components/Inputs/BatchFormField";

const asText = (value: number): string => (Number.isNaN(value) ? "" : `${value}`);

type LabelArgs = {
  min: number;
  max: number;
  unitId: TemperatureScale;
  errorId: string;
};

const Label = ({ min, max, unitId, errorId }: LabelArgs): React.ReactNode => {
  const { t } = useTranslation("inventory");
  const render = (x: number) => {
    const value = formatTemperature(x);
    return unitId === CELSIUS ? `${value}°C` : unitId === KELVIN ? `${value}K` : /* else FAHRENHEIT */ `${value}°F`;
  };

  const problems = [
    temperatureProblem({ numericValue: min, unitId }),
    temperatureProblem({ numericValue: max, unitId }),
  ];
  const error = (message: string) => (
    <span id={errorId} role="status">
      {message}
    </span>
  );
  if (problems.includes("invalid")) return error(t("sample.fields.storageTemperature.invalidValues"));
  if (problems.includes("belowAbsoluteZero")) return error(t("sample.fields.storageTemperature.belowAbsoluteZero"));
  if (problems.includes("tooManyDecimals")) return error(t("sample.fields.storageTemperature.tooManyDecimals"));
  if (min === max) return render(min);
  return <>{t("sample.fields.storageTemperature.between", { max: render(max), min: render(min) })}</>;
};

type TemperatureRange = { min: number; max: number; unitId: TemperatureScale };

const sameRange = (a: TemperatureRange | null, b: TemperatureRange): boolean =>
  a !== null && Object.is(a.min, b.min) && Object.is(a.max, b.max) && a.unitId === b.unitId;

type TemperatureButtonArgs = {
  onClick: () => void;
  wide?: boolean;
  label: string;
};

const TemperatureButton = (props: TemperatureButtonArgs) => (
  <Grid size={props.wide ? 12 : 6}>
    <Button sx={{ width: "100%" }} onClick={props.onClick} variant="outlined" color="primary">
      {props.label}
    </Button>
  </Grid>
);

type SpecifiedStorageTemperatureArgs = {
  setTemperatures: ({
    storageTempMin,
    storageTempMax,
  }: {
    storageTempMin: Temperature;
    storageTempMax: Temperature;
  }) => void;
  setFieldEditable: (value: boolean) => void;
  storageTempMin: Temperature;
  storageTempMax: Temperature;
  disabled: boolean;
  canChooseWhichToEdit: boolean;
  onErrorStateChange: (value: boolean) => void;
};

function SpecifiedStorageTemperature({
  setTemperatures,
  storageTempMin,
  storageTempMax,
  disabled,
  canChooseWhichToEdit,
  setFieldEditable,
  onErrorStateChange,
}: SpecifiedStorageTemperatureArgs): React.ReactNode {
  const { t } = useTranslation("inventory");
  if (storageTempMin.unitId !== storageTempMax.unitId)
    throw new Error("Unit IDs of storageTempMin and storageTempMax are not the same.");
  const unitId: TemperatureScale = storageTempMin.unitId;
  const minValue: number = storageTempMin.numericValue;
  const maxValue: number = storageTempMax.numericValue;

  const unitSelectId = React.useId();
  const errorId = React.useId();

  const [min, setMin] = useState(minValue);
  const [max, setMax] = useState(maxValue);
  const [minField, setMinField] = useState<string>(asText(minValue));
  const [maxField, setMaxField] = useState<string>(asText(maxValue));

  /*
   * Unit switches convert each bound from the value the user last entered for it rather than from
   * the previous conversion, so switching back restores it exactly instead of accumulating 3-decimal
   * rounding. A bound keeps its source until it changes, and only while the props are still what
   * this component last emitted.
   */
  const minSource = useRef<Temperature | null>(null);
  const maxSource = useRef<Temperature | null>(null);
  const forgetSources = (): void => {
    minSource.current = null;
    maxSource.current = null;
  };
  const lastEmitted = useRef<TemperatureRange | null>(null);

  const reportErrorState = (range: TemperatureRange): void => {
    onErrorStateChange(
      !isValidTemperature({ numericValue: range.min, unitId: range.unitId }) ||
        !isValidTemperature({ numericValue: range.max, unitId: range.unitId }),
    );
  };

  useEffect(() => {
    const incoming = {
      min: storageTempMin.numericValue,
      max: storageTempMax.numericValue,
      unitId: storageTempMin.unitId,
    };
    if (!sameRange(lastEmitted.current, incoming)) {
      // A cancel or another record replaced the values, so the form's error state must follow them.
      forgetSources();
      if (!disabled) reportErrorState(incoming);
    }
    setMin(incoming.min);
    setMax(incoming.max);
    // Keep text that already denotes the value, so "4.0" can become "4.05" and "-0" can become "-0.5".
    setMinField((text) => (Object.is(parseTypedNumber(text), incoming.min) ? text : asText(incoming.min)));
    setMaxField((text) => (Object.is(parseTypedNumber(text), incoming.max) ? text : asText(incoming.max)));
  }, [storageTempMin, storageTempMax]);

  // Unticking the field in a batch edit drops its value from the save, so it drops its error too;
  // ticking it again brings both back.
  useEffect(() => {
    if (disabled) onErrorStateChange(false);
    else reportErrorState({ min, max, unitId });
  }, [disabled]);

  const emit = (range: TemperatureRange): void => {
    lastEmitted.current = range;
    setTemperatures({
      storageTempMin: { numericValue: range.min, unitId: range.unitId },
      storageTempMax: { numericValue: range.max, unitId: range.unitId },
    });
    reportErrorState(range);
  };

  const handleButtonPressed = (newMin: number, newMax: number): void => {
    forgetSources();
    setMin(newMin);
    setMax(newMax);
    setMinField(asText(newMin));
    setMaxField(asText(newMax));
    emit({ min: newMin, max: newMax, unitId });
  };

  const handleUnitIdChange = (event: SelectChangeEvent<number>) => {
    const newUnitId = event.target.value as TemperatureScale;
    const convert = (from: Temperature) => temperatureFromTo(from.unitId, newUnitId, from.numericValue);
    let fromMin = minSource.current ?? { numericValue: min, unitId };
    let fromMax = maxSource.current ?? { numericValue: max, unitId };
    // Bounds restored from different sources can round past each other; convert what is shown instead.
    if (convert(fromMin) > convert(fromMax)) {
      fromMin = { numericValue: min, unitId };
      fromMax = { numericValue: max, unitId };
    }
    minSource.current = fromMin;
    maxSource.current = fromMax;
    const minValueInNewUnit = convert(fromMin);
    const maxValueInNewUnit = convert(fromMax);
    setMin(minValueInNewUnit);
    setMax(maxValueInNewUnit);
    setMinField(asText(minValueInNewUnit));
    setMaxField(asText(maxValueInNewUnit));
    emit({ min: minValueInNewUnit, max: maxValueInNewUnit, unitId: newUnitId });
  };

  // The other bound follows only a valid value, so correcting the edited bound clears both errors.
  const handleMinFieldChange = (value: string) => {
    setMinField(value);
    const newMin = parseTypedNumber(value);
    const newMax = isValidTemperature({ numericValue: newMin, unitId }) && newMin > max ? newMin : max;
    minSource.current = null;
    if (newMax !== max) maxSource.current = null;
    setMin(newMin);
    setMax(newMax);
    emit({ min: newMin, max: newMax, unitId });
  };

  const handleMaxFieldChange = (value: string) => {
    setMaxField(value);
    const newMax = parseTypedNumber(value);
    const newMin = isValidTemperature({ numericValue: newMax, unitId }) && newMax < min ? newMax : min;
    maxSource.current = null;
    if (newMin !== min) minSource.current = null;
    setMax(newMax);
    setMin(newMin);
    emit({ min: newMin, max: newMax, unitId });
  };

  const hasError =
    !isValidTemperature({ numericValue: min, unitId }) || !isValidTemperature({ numericValue: max, unitId });
  // A conversion rounds to 3 decimal places, so switching unit would silently fix an over-precise
  // value, even one also below absolute zero; a 3-decimal value below absolute zero stays
  // switchable, since another unit is a legitimate way to correct it.
  const unitSwitchBlocked = [min, max].some(
    (value) => temperatureProblem({ numericValue: value, unitId }) === "invalid" || !amountIsStorable(value),
  );

  return (
    <BatchFormField
      label={t("sample.fields.storageTemperature.label")}
      value={{ min, max, unitId }}
      canChooseWhichToEdit={canChooseWhichToEdit}
      disabled={disabled}
      setDisabled={(checked) => {
        setFieldEditable(checked);
      }}
      asFieldset
      renderInput={() => (
        // id prop is ignored because there is no HTMLInputElement to attach it to
        <>
          <Label min={min} max={max} unitId={unitId} errorId={errorId} />
          {!disabled && (
            <Box sx={{ mt: 2 }}>
              <Stack spacing={1}>
                <Box>
                  <FormLabel sx={{ pr: 1 }} htmlFor={unitSelectId}>
                    {t("sample.fields.storageTemperature.unit")}
                  </FormLabel>
                  <Select
                    variant="standard"
                    value={unitId}
                    disabled={disabled || unitSwitchBlocked}
                    onChange={handleUnitIdChange}
                    inputProps={{
                      id: unitSelectId,
                    }}
                  >
                    <MenuItem value={CELSIUS}>{"°C"}</MenuItem>
                    <MenuItem value={KELVIN}>{"K"}</MenuItem>
                    <MenuItem value={FAHRENHEIT}>{"°F"}</MenuItem>
                  </Select>
                </Box>
                {!disabled && (
                  <>
                    <Grid container direction="row" spacing={1}>
                      <Grid size={6}>
                        <NumericTextField
                          value={minField}
                          onChange={handleMinFieldChange}
                          variant="outlined"
                          size="small"
                          error={!isValidTemperature({ numericValue: min, unitId })}
                          fullWidth
                          slotProps={{
                            htmlInput: {
                              "aria-label": t("sample.fields.storageTemperature.min"),
                              "aria-describedby": hasError ? errorId : undefined,
                            },
                            input: {
                              startAdornment: (
                                <InputAdornment position="start">
                                  {t("sample.fields.storageTemperature.min")}
                                </InputAdornment>
                              ),
                            },
                          }}
                        />
                      </Grid>
                      <Grid size={6}>
                        <NumericTextField
                          value={maxField}
                          onChange={handleMaxFieldChange}
                          variant="outlined"
                          size="small"
                          error={!isValidTemperature({ numericValue: max, unitId })}
                          fullWidth
                          slotProps={{
                            htmlInput: {
                              "aria-label": t("sample.fields.storageTemperature.max"),
                              "aria-describedby": hasError ? errorId : undefined,
                            },
                            input: {
                              startAdornment: (
                                <InputAdornment position="start">
                                  {t("sample.fields.storageTemperature.max")}
                                </InputAdornment>
                              ),
                            },
                          }}
                        />
                      </Grid>
                    </Grid>
                    <Grid container direction="row" spacing={1}>
                      <TemperatureButton
                        label={t("sample.fields.storageTemperature.presets.ambient")}
                        onClick={() => {
                          handleButtonPressed(
                            temperatureFromTo(CELSIUS, unitId, 15),
                            temperatureFromTo(CELSIUS, unitId, 30),
                          );
                        }}
                      />
                      <TemperatureButton
                        label={t("sample.fields.storageTemperature.presets.refrigerated")}
                        onClick={() => {
                          handleButtonPressed(
                            temperatureFromTo(CELSIUS, unitId, 3),
                            temperatureFromTo(CELSIUS, unitId, 5),
                          );
                        }}
                      />
                      <TemperatureButton
                        label={t("sample.fields.storageTemperature.presets.frozen")}
                        onClick={() => {
                          handleButtonPressed(
                            temperatureFromTo(CELSIUS, unitId, -30),
                            temperatureFromTo(CELSIUS, unitId, -18),
                          );
                        }}
                      />
                      <TemperatureButton
                        label={t("sample.fields.storageTemperature.presets.ultFrozen")}
                        onClick={() => {
                          handleButtonPressed(
                            temperatureFromTo(CELSIUS, unitId, -80),
                            temperatureFromTo(CELSIUS, unitId, -70),
                          );
                        }}
                      />
                      <TemperatureButton
                        wide
                        label={t("sample.fields.storageTemperature.presets.liquidNitrogen")}
                        onClick={() => {
                          handleButtonPressed(
                            temperatureFromTo(CELSIUS, unitId, LIQUID_NITROGEN),
                            temperatureFromTo(CELSIUS, unitId, LIQUID_NITROGEN),
                          );
                        }}
                      />
                    </Grid>
                  </>
                )}
              </Stack>
            </Box>
          )}
        </>
      )}
    />
  );
}

export default observer(SpecifiedStorageTemperature);
