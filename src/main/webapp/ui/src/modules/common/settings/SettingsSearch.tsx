import { Autocomplete } from "@base-ui/react/autocomplete";
import { SearchIcon } from "lucide-react";
import { useRef, useState } from "react";
import { useTranslation } from "react-i18next";
import { InputGroup, InputGroupAddon, InputGroupInput } from "@/modules/common/ui/input-group";
import { type SettingsEntry, type SettingsSection, searchSettings } from "./settingsSearch";

/** Lists the settings that match the typed words; choosing one reports it and keeps the words for another look. */
export function SettingsSearch({
  entries,
  sections,
  isBlocked,
  onChoose,
}: {
  entries: readonly SettingsEntry[];
  sections: readonly SettingsSection[];
  /** Whether the setting that an entry requires is hiding or disabling it. Asked as the list opens and changes. */
  isBlocked: (entry: SettingsEntry) => boolean;
  onChoose: (entry: SettingsEntry) => void;
}) {
  const { t } = useTranslation("common");
  const [query, setQuery] = useState("");
  const [open, setOpen] = useState(false);
  const [blocked, setBlocked] = useState<readonly SettingsEntry[]>([]);
  // The popup renders next to the input, not in <body>, so it keeps its styles inside a shadow root.
  const container = useRef<HTMLDivElement>(null);
  const results = searchSettings(query, entries, sections);
  const searching = query.trim() !== "";
  return (
    <div ref={container}>
      <Autocomplete.Root
        items={entries}
        filteredItems={results}
        itemToStringValue={(entry: SettingsEntry) => entry.label}
        value={query}
        onValueChange={(value, { reason }) => {
          if (reason === "item-press") return;
          setQuery(value);
          setBlocked(entries.filter(isBlocked));
        }}
        open={open && searching}
        onOpenChange={(nextOpen) => {
          setOpen(nextOpen);
          if (nextOpen) setBlocked(entries.filter(isBlocked));
        }}
        openOnInputClick
        autoHighlight="always"
      >
        <InputGroup>
          <InputGroupAddon>
            <SearchIcon aria-hidden="true" />
          </InputGroupAddon>
          <Autocomplete.Input
            render={<InputGroupInput type="search" />}
            aria-label={t("settingsPage.search")}
            placeholder={t("settingsPage.search")}
          />
        </InputGroup>
        <Autocomplete.Portal container={container}>
          <Autocomplete.Positioner anchor={container} align="start" sideOffset={6} className="isolate z-50">
            <Autocomplete.Popup className="max-h-[min(20rem,var(--available-height))] w-80 max-w-(--available-width) min-w-(--anchor-width) overflow-y-auto overscroll-contain rounded-sm bg-popover text-popover-foreground shadow-lg ring-1 ring-foreground/10 forced-colors:border">
              <Autocomplete.Status className="sr-only">
                {results.length > 0 ? t("settingsPage.results", { count: results.length }) : null}
              </Autocomplete.Status>
              <Autocomplete.Empty>
                <p className="px-4 py-3 text-sm text-muted-foreground">
                  {t("settingsPage.noResults", { query: query.trim() })}
                </p>
              </Autocomplete.Empty>
              <Autocomplete.List className="scroll-py-1 p-1 data-empty:p-0">
                {(entry: SettingsEntry) => {
                  const section = sections.find(({ id }) => id === entry.section)?.title;
                  return (
                    <Autocomplete.Item
                      key={entry.id}
                      value={entry}
                      onClick={() => onChoose(entry)}
                      className="cursor-default rounded-sm px-3 py-2 text-sm outline-none select-none data-highlighted:bg-muted forced-colors:data-highlighted:outline-2 forced-colors:data-highlighted:-outline-offset-2"
                    >
                      <span className="block font-medium">{entry.label}</span>
                      {section && section !== entry.label ? (
                        <span className="block text-xs text-muted-foreground">{section}</span>
                      ) : null}
                      {entry.requires && blocked.includes(entry) ? (
                        <span className="block text-xs text-muted-foreground italic">{entry.requires.hint}</span>
                      ) : null}
                    </Autocomplete.Item>
                  );
                }}
              </Autocomplete.List>
            </Autocomplete.Popup>
          </Autocomplete.Positioner>
        </Autocomplete.Portal>
      </Autocomplete.Root>
    </div>
  );
}
