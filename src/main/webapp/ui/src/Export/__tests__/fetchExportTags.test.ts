import { describe, expect, test } from "vitest";
import { parseExportTags } from "../fetchExportTags";

const BT20_CELL =
  "BT-20 cell__RSP_EXTONT_URL_DELIM__http:__rspactags_forsl____rspactags_forsl__purl.obolibrary.org__rspactags_forsl__obo__rspactags_forsl__BTO_0001466__RSP_EXTONT_NAME_DELIM__test__RSP_EXTONT_VERSION_DELIM__1";

describe("parseExportTags", () => {
  test("Only the tags from a controlled vocabulary are kept, including those joined by commas.", () => {
    expect(parseExportTags({ data: [`plain,${BT20_CELL}`, "another plain tag"] }).elseThrow()).toEqual([
      { value: "BT-20 cell", vocabulary: "test", uri: "http://purl.obolibrary.org/obo/BTO_0001466", version: "1" },
    ]);
  });
  test("A body without a list of tag strings is an error.", () => {
    expect(parseExportTags({ data: [1] }).isError).toBe(true);
    expect(parseExportTags({ success: false }).isError).toBe(true);
  });
});
