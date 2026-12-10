import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import { parseSearchQuery, summariseSearch, toSearchQuery } from "../workspaceSearchUrl";

const baseSettings = {
  options: ["name"],
  terms: ["Zebrafish"],
  advancedSearch: false,
  operator: "AND",
  sharedFilter: false,
  favoritesFilter: false,
  viewableItemsFilter: false,
  templatesFilter: false,
  ontologiesFilter: false,
  orderBy: null,
  sortOrder: "DESC",
};

describe("toSearchQuery", () => {
  test("a simple search serialises with percent-encoded brackets", () => {
    expect(toSearchQuery(baseSettings)).toBe(
      "options%5B%5D=name&terms%5B%5D=Zebrafish&advancedSearch=false&operator=AND&sortOrder=DESC",
    );
  });

  test("an advanced search keeps every criterion, active filters and the sort", () => {
    expect(
      toSearchQuery({
        ...baseSettings,
        options: ["name", "tag"],
        terms: ["Zebrafish", "bkmktag"],
        advancedSearch: true,
        operator: "OR",
        favoritesFilter: true,
        ontologiesFilter: true,
        orderBy: "name",
        sortOrder: "ASC",
      }),
    ).toBe(
      "options%5B%5D=name&options%5B%5D=tag&terms%5B%5D=Zebrafish&terms%5B%5D=bkmktag" +
        "&advancedSearch=true&operator=OR&favoritesFilter=true&ontologiesFilter=true&orderBy=name&sortOrder=ASC",
    );
  });

  test("listing state that is not part of the search is left out", () => {
    const query = toSearchQuery({
      ...baseSettings,
      pageNumber: 3,
      resultsPerPage: 50,
      currentViewMode: "LIST_VIEW",
      parentFolderId: 12,
      grandparentFolderId: 4,
      settingsKey: "abc",
    } as typeof baseSettings);
    for (const key of [
      "pageNumber",
      "resultsPerPage",
      "currentViewMode",
      "parentFolderId",
      "grandparentFolderId",
      "settingsKey",
    ]) {
      expect(new URLSearchParams(query).has(key)).toBe(false);
    }
  });

  test("the default sort field is left out, as the server fills it in after a return from a document", () => {
    expect(toSearchQuery({ ...baseSettings, orderBy: "modificationDateMillis" })).toBe(toSearchQuery(baseSettings));
  });

  test("the default sort field is kept when sorting ascending", () => {
    expect(
      new URLSearchParams(toSearchQuery({ ...baseSettings, orderBy: "modificationDateMillis", sortOrder: "ASC" })).get(
        "orderBy",
      ),
    ).toBe("modificationDateMillis");
  });

  test("searches that differ only in sort order give different strings", () => {
    expect(toSearchQuery({ ...baseSettings, sortOrder: "ASC" })).not.toBe(toSearchQuery(baseSettings));
  });
});

describe("parseSearchQuery", () => {
  test("a canonical query parses back to the same query", () => {
    const query = toSearchQuery({
      ...baseSettings,
      options: ["fullText", "owner", "created"],
      terms: ['say "hi" & 1+1 <script>', "user1a<<>>user2b", "2024-01-01T00:00:00.000Z; null"],
      advancedSearch: true,
      operator: "OR",
      sharedFilter: true,
    });
    const parsed = parseSearchQuery(`?${query}`);
    if (parsed.kind !== "search") throw new Error(`expected a search, got ${parsed.kind}`);
    expect(toSearchQuery(parsed.state)).toBe(query);
  });

  test.each([
    ["a date without an end", "created", "2024-01-01T00:00:00.000Z"],
    ["non-ASCII words", "name", "日本語 café 🧪"],
  ])("%s round-trips", (_, option, term) => {
    const query = toSearchQuery({ ...baseSettings, options: [option], terms: [term] });
    const parsed = parseSearchQuery(`?${query}`);
    if (parsed.kind !== "search") throw new Error(`expected a search, got ${parsed.kind}`);
    expect(parsed.state.terms).toEqual([term]);
    expect(toSearchQuery(parsed.state)).toBe(query);
  });

  test.each(["", "?", "?settingsKey=abc", "?operator=OR&sortOrder=ASC"])("%j holds no search", (search) => {
    expect(parseSearchQuery(search)).toEqual({ kind: "none" });
  });

  test.each([
    ["more options than terms", "?options[]=name&options[]=tag&terms[]=x"],
    ["more terms than options", "?options[]=name&terms[]=x&terms[]=y"],
    ["terms with no options", "?terms[]=x"],
    ["options with no terms", "?options[]=name"],
    ["an unknown option", "?options[]=chemical&terms[]=x"],
    ["an empty term", "?options[]=name&terms[]="],
    ["a cut-off operator", "?options[]=name&terms[]=x&operator=AN"],
    ["an empty operator", "?options[]=name&terms[]=x&operator="],
    ["an unknown sort order", "?options[]=name&terms[]=x&sortOrder=up"],
    ["an empty sort order", "?options[]=name&terms[]=x&sortOrder="],
    ["an unreadable advanced flag", "?options[]=name&terms[]=x&advancedSearch=yes"],
    ["an unreadable filter", "?options[]=name&terms[]=x&sharedFilter=1"],
    ["an unknown sort field", "?options[]=name&terms[]=x&orderBy=nam"],
  ])("%s is invalid", (_, search) => {
    expect(parseSearchQuery(search)).toEqual({ kind: "invalid" });
  });

  test("absent operator, sort order, flags and sort field fall back to the defaults", () => {
    expect(parseSearchQuery("?options[]=name&terms[]=x")).toEqual({
      kind: "search",
      state: { ...baseSettings, terms: ["x"] },
    });
  });
});

describe("summariseSearch", () => {
  const labels = {
    options: {
      global: "All",
      fullText: "Text",
      tag: "Tag(s)",
      name: "Name",
      created: "Creation date",
      lastModified: "Last modified",
      form: "Form",
      template: "Template",
      attachment: "Attachment",
      owner: "Owner(s)",
      records: "Within records",
    },
    filters: {
      sharedFilter: "Shared with me",
      favoritesFilter: "Favorites",
      viewableItemsFilter: "View all",
      templatesFilter: "Templates",
      ontologiesFilter: "Ontology files",
    },
    dateRange: (from: string | null, to: string | null) => `${from ?? "any"} to ${to ?? "any"}`,
    criterion: (label: string, term: string) => `${label}: ${term}`,
    joined: (left: string, right: string, operator: "AND" | "OR") => `${left} ${operator} ${right}`,
    list: (items: Array<string>) => items.join(", "),
    withFilters: (criteria: string, filters: string) => `${criteria}; ${filters}`,
  };

  test("a simple search names its option and term", () => {
    expect(summariseSearch(baseSettings, labels)).toBe("Name: Zebrafish");
  });

  test("advanced criteria are joined by the operator", () => {
    expect(
      summariseSearch(
        { ...baseSettings, options: ["name", "tag"], terms: ["Zebrafish", "bkmktag"], operator: "OR" },
        labels,
      ),
    ).toBe("Name: Zebrafish OR Tag(s): bkmktag");
  });

  // The search box stores the start and end of the chosen local days as universal time
  const startOfDay = new Date(2024, 5, 4, 0, 0, 0).toISOString();
  const endOfDay = new Date(2024, 5, 4, 23, 59, 59).toISOString();

  test("dates show as a range of local days", () => {
    expect(
      summariseSearch({ ...baseSettings, options: ["created"], terms: [`${startOfDay}; ${endOfDay}`] }, labels),
    ).toBe("Creation date: 2024-06-04 to 2024-06-04");
  });

  test("an open start shows an open range", () => {
    expect(summariseSearch({ ...baseSettings, options: ["created"], terms: [`null; ${endOfDay}`] }, labels)).toBe(
      "Creation date: any to 2024-06-04",
    );
  });

  test("a date without an end shows an open range", () => {
    expect(summariseSearch({ ...baseSettings, options: ["created"], terms: [startOfDay] }, labels)).toBe(
      "Creation date: 2024-06-04 to any",
    );
  });

  describe("east of universal time", () => {
    beforeEach(() => {
      vi.stubEnv("TZ", "Australia/Sydney");
    });
    afterEach(() => {
      vi.unstubAllEnvs();
    });

    test("a date range shows the days chosen in the search box", () => {
      expect(
        summariseSearch(
          { ...baseSettings, options: ["created"], terms: ["2024-06-03T14:00:00.000Z; 2024-06-04T13:59:59.000Z"] },
          labels,
        ),
      ).toBe("Creation date: 2024-06-04 to 2024-06-04");
    });
  });

  test("owner and tag separators show as commas", () => {
    expect(
      summariseSearch(
        {
          ...baseSettings,
          options: ["owner", "tag"],
          terms: ["user1a<<>>user2b", "red__rspactags_comma__blue"],
        },
        labels,
      ),
    ).toBe("Owner(s): user1a, user2b AND Tag(s): red, blue");
  });

  test("active filters follow the criteria", () => {
    expect(summariseSearch({ ...baseSettings, favoritesFilter: true, sharedFilter: true }, labels)).toBe(
      "Name: Zebrafish; Shared with me, Favorites",
    );
  });
});
