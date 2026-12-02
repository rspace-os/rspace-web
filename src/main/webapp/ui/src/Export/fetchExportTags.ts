import axios from "@/common/axios";
import { parseEncodedTags } from "../components/Tags/ParseEncodedTagStrings";
import * as ArrayUtils from "../util/ArrayUtils";
import { lift3 } from "../util/optional";
import * as Parsers from "../util/parsers";
import Result from "../util/result";
import type { ArchiveType } from "./FormatChoice";
import type { Tag } from "./repositories/Tags";

/**
 * Reads the record tags from the body of a response to one of the export
 * tags endpoints, keeping only the tags that come from a controlled
 * vocabulary.
 *
 * @param body The response body, whose `data` is a list of encoded tag strings.
 */
export function parseExportTags(body: unknown): Result<Array<Tag>> {
  return Parsers.isObject(body)
    .flatMap(Parsers.isNotNull)
    .flatMap(Parsers.getValueWithKey("data"))
    .flatMap(Parsers.isArray)
    .flatMap((dataArray) => Result.all(...dataArray.map(Parsers.isString)))
    .map((dataStrings) =>
      // parse the tag strings and only keep those with metadata
      ArrayUtils.mapOptional(
        (tag) =>
          lift3(
            (vocabulary, uri, version) => ({
              value: tag.value,
              vocabulary,
              uri,
              version,
            }),
            tag.vocabulary,
            tag.uri,
            tag.version,
          ),
        parseEncodedTags(dataStrings.flatMap((str) => str.split(","))),
      ),
    );
}

/**
 * Fetches the record tags of the documents being exported, for suggesting as
 * the tags of a repository deposit.
 *
 * @param archiveType The chosen format, which decides the endpoint.
 * @param exportRequest The export request, without a repository configuration.
 * @return The tags.
 * @throws If the tags could not be fetched or read.
 */
export async function fetchExportTags(archiveType: ArchiveType | "", exportRequest: object): Promise<Array<Tag>> {
  const url =
    archiveType === "html" || archiveType === "xml"
      ? "/export/ajax/exportRecordTagsArchive"
      : "/export/ajax/exportRecordTagsPdfsAndDocs";

  const response = await axios.post<unknown>(url, exportRequest);
  return (
    parseExportTags(response.data)
      .mapError(([e]) => {
        console.error(e);
        return e;
      })
      // an unreadable response is a failure too, so that the repository pane tries again on its next visit
      .elseThrow()
  );
}
