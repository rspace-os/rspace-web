import fc from "fast-check";
import { describe, expect, test } from "vitest";
import type { Tag } from "../../../stores/definitions/Tag";
import { Optional } from "../../../util/optional";
import { encodeTags, parseEncodedTags } from "../ParseEncodedTagStrings";

const plainTag = (value: string): Tag => ({
  value,
  uri: Optional.empty(),
  vocabulary: Optional.empty(),
  version: Optional.empty(),
});

const toPlainObject = (tag: Tag) => ({
  value: tag.value,
  uri: tag.uri.orElse(null),
  vocabulary: tag.vocabulary.orElse(null),
  version: tag.version.orElse(null),
});

describe("ParseEncodedTagStrings", () => {
  describe("encodeTags", () => {
    test("Empty array should return empty string.", () => {
      expect(encodeTags([]).isEqual(Optional.present(""))).toBe(true);
    });
    test("Single simple tag should simply be outputted.", () => {
      expect(
        encodeTags([
          {
            value: "foo",
            uri: Optional.empty(),
            vocabulary: Optional.empty(),
            version: Optional.empty(),
          },
        ]).isEqual(Optional.present("foo")),
      ).toBe(true);
    });
    test("Single controlled vocabulary tag should be encoded correctly.", () => {
      expect(
        encodeTags([
          {
            value: "value",
            uri: Optional.present("uri"),
            vocabulary: Optional.present("voc"),
            version: Optional.present("ver"),
          },
        ]).isEqual(
          Optional.present(
            `value__RSP_EXTONT_URL_DELIM__uri__RSP_EXTONT_NAME_DELIM__voc__RSP_EXTONT_VERSION_DELIM__ver`,
          ),
        ),
      ).toBe(true);
    });
    test("Multiple tags should be delimited by commas.", () => {
      expect(
        encodeTags([
          {
            value: "foo",
            uri: Optional.empty(),
            vocabulary: Optional.empty(),
            version: Optional.empty(),
          },
          {
            value: "bar",
            uri: Optional.empty(),
            vocabulary: Optional.empty(),
            version: Optional.empty(),
          },
        ]).isEqual(Optional.present("foo,bar")),
      ).toBe(true);
    });
    test("Invalid tag will result in Optional.empty.", () => {
      expect(
        encodeTags([
          {
            value: "foo",
            uri: Optional.present("bar"),
            vocabulary: Optional.empty(),
            version: Optional.empty(),
          },
        ]).isEqual(Optional.empty()),
      ).toBe(true);
    });
    test("Simple tags have their slashes and commas encoded.", () => {
      expect(encodeTags([plainTag("x/y"), plainTag("a,b")]).orElse(null)).toBe(
        "x__rspactags_forsl__y,a__rspactags_comma__b",
      );
    });
  });

  describe("parseEncodedTags", () => {
    test("Simple tags have their slashes and commas decoded.", () => {
      expect(parseEncodedTags(["x__rspactags_forsl__y", "a__rspactags_comma__b"]).map(toPlainObject)).toEqual([
        toPlainObject(plainTag("x/y")),
        toPlainObject(plainTag("a,b")),
      ]);
    });

    test("A value containing the escape text does not survive encoding and parsing.", () => {
      const parsed = parseEncodedTags((encodeTags([plainTag("x__rspactags_forsl__y")]).orElse(null) ?? "").split(","));
      expect(parsed.map((tag) => tag.value)).toEqual(["x/y"]);
    });

    test('Parsing reverses encoding for tags made of letters, spaces, "-", "_", "/" and ",".', () => {
      const text = (minLength: number) =>
        fc.string({ unit: fc.constantFrom("a", "b", " ", "-", "_", "/", ","), minLength });
      const tag = fc.oneof(
        text(1).map(plainTag),
        fc.record({
          value: text(1),
          uri: text(0).map((s) => Optional.present(s)),
          vocabulary: text(0).map((s) => Optional.present(s)),
          version: text(0).map((s) => Optional.present(s)),
        }),
      );
      fc.assert(
        fc.property(fc.array(tag), (tags) => {
          const encoded = encodeTags(tags).orElse(null);
          expect(encoded).not.toBeNull();
          expect(parseEncodedTags((encoded ?? "").split(",")).map(toPlainObject)).toEqual(tags.map(toPlainObject));
        }),
      );
    });
  });
});
