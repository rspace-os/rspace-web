import { truncateIsoTimestamp } from "../../../stores/definitions/Units";

const FILTER_KEYS = [
  "sharedFilter",
  "favoritesFilter",
  "viewableItemsFilter",
  "templatesFilter",
  "ontologiesFilter",
] as const;

export type FilterKey = (typeof FILTER_KEYS)[number];

const SEARCH_OPTIONS = [
  "global",
  "fullText",
  "tag",
  "name",
  "created",
  "lastModified",
  "form",
  "template",
  "attachment",
  "owner",
  "records",
] as const;

// The server reports this sort field, descending, on a restored search even when none was chosen
const SERVER_DEFAULT_ORDER_BY = "modificationDateMillis";

// The sort fields the Workspace listing offers
const ORDER_BY_FIELDS = ["name", SERVER_DEFAULT_ORDER_BY, "creationDateMillis"];

export type SearchOption = (typeof SEARCH_OPTIONS)[number];

export type WorkspaceSearchState = {
  options: ReadonlyArray<string>;
  terms: ReadonlyArray<string>;
  advancedSearch: boolean;
  operator: string;
  orderBy: string | null;
  sortOrder: string;
} & Record<FilterKey, boolean>;

/**
 * The canonical query string for a Workspace search. The key order is fixed so
 * that two equal searches always give the same string.
 */
export function toSearchQuery(settings: WorkspaceSearchState): string {
  const params = new URLSearchParams();
  for (const option of settings.options) params.append("options[]", option);
  for (const term of settings.terms) params.append("terms[]", term);
  params.append("advancedSearch", String(settings.advancedSearch));
  params.append("operator", settings.operator);
  for (const key of FILTER_KEYS) {
    if (settings[key]) params.append(key, "true");
  }
  const isServerDefaultSort = settings.orderBy === SERVER_DEFAULT_ORDER_BY && settings.sortOrder === "DESC";
  if (settings.orderBy && !isServerDefaultSort) params.append("orderBy", settings.orderBy);
  params.append("sortOrder", settings.sortOrder);
  return params.toString();
}

/** The words and the word order for a summary, so that this module holds no text or punctuation of its own. */
export type SummaryLabels = {
  options: Record<SearchOption, string>;
  filters: Record<FilterKey, string>;
  dateRange: (from: string | null, to: string | null) => string;
  /** A search option with its term. */
  criterion: (label: string, term: string) => string;
  /** The criteria so far and the next one, joined by the search's operator. */
  joined: (left: string, right: string, operator: "AND" | "OR") => string;
  /** Several values or filters as one list. */
  list: (items: Array<string>) => string;
  /** The criteria followed by the active filters. */
  withFilters: (criteria: string, filters: string) => string;
};

// The stored separators between owners and between tags
const TERM_SEPARATORS = /<<>>|__rspactags_comma__/;

function summariseTerm(option: string, term: string, labels: SummaryLabels): string {
  if (option === "created" || option === "lastModified") {
    const [from, to] = term
      .split("; ")
      .map((date) => (!date || date === "null" ? null : truncateIsoTimestamp(date, "date").orElse(date)));
    return labels.dateRange(from ?? null, to ?? null);
  }
  return labels.list(term.split(TERM_SEPARATORS));
}

/**
 * Plain text describing a search, for a tooltip. Render it as a text node.
 */
export function summariseSearch(state: WorkspaceSearchState, labels: SummaryLabels): string {
  const operator = state.operator === "OR" ? "OR" : "AND";
  const [first = "", ...rest] = state.options.map((option, i) =>
    labels.criterion(
      labels.options[option as SearchOption] ?? option,
      summariseTerm(option, state.terms[i] ?? "", labels),
    ),
  );
  const criteria = rest.reduce((left, right) => labels.joined(left, right, operator), first);
  const filters = FILTER_KEYS.filter((key) => state[key]).map((key) => labels.filters[key]);
  return filters.length > 0 ? labels.withFilters(criteria, labels.list(filters)) : criteria;
}

export type ParsedSearchQuery =
  | { kind: "none" }
  | { kind: "invalid" }
  | { kind: "search"; state: WorkspaceSearchState };

export function parseSearchQuery(search: string): ParsedSearchQuery {
  const params = new URLSearchParams(search);
  const options = params.getAll("options[]");
  const terms = params.getAll("terms[]");
  if (options.length === 0 && terms.length === 0) return { kind: "none" };
  if (
    options.length !== terms.length ||
    terms.some((term) => term.trim() === "") ||
    !options.every((option) => (SEARCH_OPTIONS as ReadonlyArray<string>).includes(option))
  ) {
    return { kind: "invalid" };
  }
  const operator = params.get("operator");
  const sortOrder = params.get("sortOrder");
  const orderBy = params.get("orderBy");
  const isAbsentOrOneOf = (value: string | null, allowed: ReadonlyArray<string>) =>
    value === null || allowed.includes(value);
  if (
    !isAbsentOrOneOf(operator, ["AND", "OR"]) ||
    !isAbsentOrOneOf(sortOrder, ["ASC", "DESC"]) ||
    !isAbsentOrOneOf(orderBy, ORDER_BY_FIELDS) ||
    !["advancedSearch", ...FILTER_KEYS].every((key) => isAbsentOrOneOf(params.get(key), ["true", "false"]))
  ) {
    return { kind: "invalid" };
  }
  return {
    kind: "search",
    state: {
      options,
      terms,
      advancedSearch: params.get("advancedSearch") === "true",
      operator: operator === "OR" ? "OR" : "AND",
      ...(Object.fromEntries(FILTER_KEYS.map((key) => [key, params.get(key) === "true"])) as Record<
        FilterKey,
        boolean
      >),
      orderBy,
      sortOrder: sortOrder === "ASC" ? "ASC" : "DESC",
    },
  };
}
