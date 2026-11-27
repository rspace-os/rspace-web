import { useDebouncer } from "@tanstack/react-pacer";
import { uniqBy } from "es-toolkit";
import type { TFunction } from "i18next";
import { type FocusEventHandler, type Ref, useState } from "react";
import { useTranslation } from "react-i18next";
import type { RelationshipOptionAvailabilitySource } from "@/modules/common/relationship-picker/types";
import {
  Combobox,
  ComboboxChip,
  ComboboxChips,
  ComboboxChipsInput,
  ComboboxContent,
  ComboboxEmpty,
  ComboboxInput,
  ComboboxItem,
  ComboboxList,
  ComboboxValue,
  useComboboxAnchor,
} from "@/modules/common/ui/combobox";
import { Spinner } from "@/modules/common/ui/spinner";
import { cn } from "@/modules/common/utils/cn";
import { useRelationshipOptionAvailability, useRelationshipOptions, useSelectedRelationshipOptions } from "./queries";
import type { RelationshipOptionWithSource, RelationshipSource } from "./sources";

function splitValue(value: string, sources: readonly RelationshipSource[]): readonly string[] {
  const items = value
    .split(",")
    .map((item) => item.trim())
    .filter(Boolean);
  return uniqBy(items, (item) => {
    const owner = sources.find((candidate) => candidate.ownsValue(item));
    return JSON.stringify([owner?.id ?? "unknown", owner?.normalizeValue?.(item) ?? item]);
  });
}

/** The sources that search a term: an empty term only browsable ones, any other term those whose minimum it meets. */
function searchableSources(sources: readonly RelationshipSource[], trimmedTerm: string): readonly RelationshipSource[] {
  return sources.filter((source) =>
    trimmedTerm === "" ? source.browsable === true : trimmedTerm.length >= (source.minimumSearchLength ?? 1),
  );
}

function sameOption(option: RelationshipOptionWithSource, other: RelationshipOptionWithSource) {
  return option.sourceId === other.sourceId && option.value === other.value;
}

/**
 * How optional availability shows: which options are disabled, the note under an option, and the actions for
 * unavailable options above the list.
 */
function availabilityView(
  availability: ReturnType<typeof useRelationshipOptionAvailability>,
  availabilitySource: RelationshipOptionAvailabilitySource | undefined,
  t: TFunction<"common">,
) {
  const unavailableStatus = (option: RelationshipOptionWithSource) => availability.unavailable[String(option.value)];
  const actions = (options: readonly RelationshipOptionWithSource[]) => {
    if (availabilitySource?.renderAction === undefined) return null;
    const rendered = options.flatMap((option) => {
      const status = unavailableStatus(option);
      return status === undefined
        ? []
        : [
            <div key={`${option.sourceId}:${option.value}`} className="text-xs">
              {availabilitySource.renderAction?.(option, status)}
            </div>,
          ];
    });
    return rendered.length === 0 ? null : <div className="mb-2 space-y-1">{rendered}</div>;
  };
  return {
    isDisabled: (option: RelationshipOptionWithSource) =>
      availabilitySource !== undefined &&
      (availability.checking || availability.failed || unavailableStatus(option) !== undefined),
    details: (option: RelationshipOptionWithSource) => {
      if (availability.checking) return t("relationshipPicker.availabilityChecking");
      if (availability.failed) return t("relationshipPicker.availabilityFailed");
      const status = unavailableStatus(option);
      if (status === undefined) return null;
      return availabilitySource?.renderUnavailable(option, status);
    },
    actions,
  };
}

/**
 * Selects related entities from one or more source adapters, by name or by source-owned value.
 *
 * The value is the comma-separated global ID list the REST API v2 relationship filter accepts, so
 * a caller stores and restores exactly what it sends.
 */
export function RelationshipPicker({
  sources,
  availabilitySource,
  authScope,
  value,
  onChange,
  onOptionChange,
  multiple = false,
  compact = false,
  disabled = false,
  id,
  name,
  required,
  autoFocus,
  ariaDescribedBy,
  ariaInvalid,
  ariaLabel,
  className,
  inputRef,
  onFocus,
  onBlur,
  showClear = true,
  browseEmptyMessage,
}: {
  /** Sources searched in parallel and merged in declaration order. */
  sources: readonly RelationshipSource[];
  availabilitySource?: RelationshipOptionAvailabilitySource;
  /** Caller identity used to partition cached options when permissions differ between callers. */
  authScope?: string | number;
  value: string;
  onChange: (value: string) => void;
  /** Receives the selected option for consumers that need its display metadata. */
  onOptionChange?: (option: RelationshipOptionWithSource | null) => void;
  multiple?: boolean;
  /** Shrinks the control to the h-8 / text-xs sizing a filter row uses, and lets it shrink to its column. */
  compact?: boolean;
  disabled?: boolean;
  id?: string;
  name?: string;
  required?: boolean;
  autoFocus?: boolean;
  ariaDescribedBy?: string;
  ariaInvalid?: boolean;
  ariaLabel: string;
  className?: string;
  inputRef?: Ref<HTMLInputElement>;
  onFocus?: FocusEventHandler<HTMLInputElement>;
  onBlur?: FocusEventHandler<HTMLInputElement>;
  showClear?: boolean;
  /** Replaces the generic empty text when browsing with an empty term finds no options. */
  browseEmptyMessage?: string;
}) {
  const { t } = useTranslation("common");
  const anchor = useComboboxAnchor();
  const [term, setTerm] = useState("");
  // One wait for every source, so the term searched stays stable while typing.
  const searchDebounceMs = Math.max(0, ...sources.map((source) => source.searchDebounceMs ?? 0));
  const [searchTerm, setSearchTerm] = useState("");
  const searchDebouncer = useDebouncer(setSearchTerm, { wait: searchDebounceMs });
  const debouncing = searchDebounceMs > 0 && searchTerm !== term;
  const trimmedTerm = term.trim();
  const hasSearchTerm = trimmedTerm !== "";
  const searchSources = searchableSources(sources, trimmedTerm);
  const showsOptions = searchSources.length > 0;
  const searchTooShort = hasSearchTerm && !showsOptions;
  // The shortest term a source not searched yet still needs; infinite when every source searches the term.
  const nextMinimumSearchLength = hasSearchTerm
    ? Math.min(
        ...sources.map((source) => source.minimumSearchLength ?? 1).filter((minimum) => minimum > trimmedTerm.length),
      )
    : Number.POSITIVE_INFINITY;
  const labels = {
    unavailableLabel: (value: string) => t("relationshipPicker.unavailable", { value }),
    failedLabel: (value: string) => t("relationshipPicker.restoreFailed", { value }),
    compact,
  };

  const selected = useSelectedRelationshipOptions({
    sources,
    values: splitValue(value, sources),
    authScope,
    labels,
  });
  const search = useRelationshipOptions({
    sources: searchSources,
    term: searchDebounceMs > 0 ? searchTerm : term,
    authScope,
    labels,
    // The debounced term can lag below the minimum length the typed term already passes.
    enabled: showsOptions && !debouncing,
  });
  // A disabled search still returns options cached for its term.
  const options = showsOptions ? search.options : [];
  const { failed, loading } = search;
  const availability = useRelationshipOptionAvailability({
    sourceId: sources[0]?.id ?? "none",
    options,
    availabilitySource,
    authScope,
  });
  // Keeps the selected options selectable while a fresh search is in flight, so a chip never
  // disappears from the list mid-typing.
  const items = debouncing ? [] : [...options];
  for (const option of selected) {
    if (!items.some((candidate) => sameOption(candidate, option))) items.push(option);
  }
  let emptyMessage: string;
  if (searchTooShort) {
    emptyMessage = t("relationshipPicker.searchTooShort", { count: nextMinimumSearchLength });
  } else if (!showsOptions) {
    emptyMessage = t("relationshipPicker.enterSearchTerm");
  } else if (failed) {
    emptyMessage = t("relationshipPicker.failed");
  } else if (!hasSearchTerm && browseEmptyMessage !== undefined) {
    emptyMessage = browseEmptyMessage;
  } else if (Number.isFinite(nextMinimumSearchLength)) {
    emptyMessage = t("relationshipPicker.emptySearchMore", { count: nextMinimumSearchLength });
  } else {
    emptyMessage = t("relationshipPicker.empty");
  }
  const handleInputValueChange = (nextTerm: string, { reason }: { reason: string }) => {
    const isClearAction = reason === "input-clear" || reason === "clear-press" || reason === "item-press";
    if (reason !== "input-change" && !isClearAction) return;

    const updatedTerm = isClearAction ? "" : nextTerm;
    setTerm(updatedTerm);
    if (searchDebounceMs > 0) searchDebouncer.maybeExecute(updatedTerm);
  };
  const availabilityPresentation = availabilityView(availability, availabilitySource, t);
  const optionIsDisabled = availabilityPresentation.isDisabled;
  const optionContent = (option: RelationshipOptionWithSource) => {
    const details = availabilityPresentation.details(option);
    return (
      <div className="min-w-0 flex-1">
        {option.content ?? option.label}
        {details === null ? null : <div className="mt-1 text-xs text-muted-foreground">{details}</div>}
      </div>
    );
  };
  const optionsAreLoading = loading && showsOptions;
  const optionList = (
    <>
      {optionsAreLoading ? (
        <div role="status" className="px-2 py-1 text-xs text-muted-foreground">
          {t("loading")}
        </div>
      ) : null}
      <ComboboxList>
        {(option: RelationshipOptionWithSource) => (
          <ComboboxItem
            key={`${option.sourceId}:${option.value}`}
            value={option}
            disabled={optionIsDisabled(option)}
            className="py-1.5 pr-7 pl-2"
          >
            {optionContent(option)}
          </ComboboxItem>
        )}
      </ComboboxList>
      <ComboboxEmpty>{optionsAreLoading ? null : emptyMessage}</ComboboxEmpty>
    </>
  );
  const actionRegion = availabilityPresentation.actions(options);

  const common = {
    id,
    name,
    disabled,
    required,
    autoFocus,
    "aria-describedby": ariaDescribedBy,
    "aria-invalid": ariaInvalid || undefined,
    "aria-label": ariaLabel,
    placeholder: t("relationshipPicker.search"),
    ref: inputRef,
    onFocus,
    onBlur,
  };

  const comboboxProps = {
    items,
    filter: null,
    disabled,
    onInputValueChange: handleInputValueChange,
    isItemEqualToValue: sameOption,
    itemToStringLabel: (option: RelationshipOptionWithSource) => option.label,
  };

  if (!multiple) {
    return (
      <>
        {actionRegion}
        <Combobox<RelationshipOptionWithSource>
          {...comboboxProps}
          value={selected[0] ?? null}
          onValueChange={(option: RelationshipOptionWithSource | null) => {
            if (option === null) {
              onChange("");
              onOptionChange?.(null);
            } else if (!optionIsDisabled(option)) {
              onChange(String(option.value));
              onOptionChange?.(option);
            }
          }}
        >
          <ComboboxInput
            {...common}
            size={compact ? "sm" : "default"}
            className={cn(compact && "w-full", className)}
            clearLabel={t("relationshipPicker.clear")}
            showClear={showClear}
            triggerLabel={t("relationshipPicker.openOptions")}
          />
          <ComboboxContent>{optionList}</ComboboxContent>
        </Combobox>
      </>
    );
  }

  return (
    <>
      {actionRegion}
      <Combobox<RelationshipOptionWithSource, true>
        {...comboboxProps}
        multiple
        value={selected}
        onValueChange={(next: RelationshipOptionWithSource[]) => {
          if (!next.some(optionIsDisabled)) {
            onChange(next.map((option) => String(option.value)).join(","));
          }
        }}
      >
        <ComboboxChips
          ref={anchor}
          size={compact ? "sm" : "default"}
          className={cn(compact && "max-h-24 w-full overflow-y-auto", className)}
          aria-busy={selected.some((option) => option.restoreStatus === "loading") || undefined}
        >
          <ComboboxValue>
            {(shown: RelationshipOptionWithSource[] | null) =>
              // base-ui passes null while the multiple value is empty
              (shown ?? []).map((option) => (
                <ComboboxChip
                  key={`${option.sourceId}:${option.value}`}
                  aria-invalid={option.restoreStatus === "invalid" || undefined}
                  aria-busy={option.restoreStatus === "loading" || undefined}
                  removeLabel={t("relationshipPicker.remove", { item: option.label })}
                >
                  {option.label}
                  {option.restoreStatus === "loading" ? (
                    <>
                      <span className="sr-only">{t("loading")}</span>
                      <Spinner aria-hidden="true" className="size-3" />
                    </>
                  ) : null}
                </ComboboxChip>
              ))
            }
          </ComboboxValue>
          <ComboboxChipsInput {...common} size={compact ? "sm" : "default"} />
        </ComboboxChips>
        <ComboboxContent anchor={anchor}>{optionList}</ComboboxContent>
      </Combobox>
    </>
  );
}
