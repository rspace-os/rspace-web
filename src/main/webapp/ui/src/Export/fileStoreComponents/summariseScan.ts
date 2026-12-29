import { sum } from "../../util/iterators";
import { Optional } from "../../util/optional";
import RsSet, { flattenWithUnion } from "../../util/set";
import type { FileLink, FileSystem, FolderLink, MixedLink } from "../common";

/**
 * What a full scan of the export plan found.
 */
export type ScanResultsSummary = {
  // the number of files that will be included, counting those inside included folders
  availableCount: number;
  // the combined size, in bytes, of the files that will be included
  totalFileSize: number;
  // the number of links that will be omitted
  omittedCount: number;
};

/**
 * Summarises the filestores checked by a full scan of the export plan.
 */
export function summariseScan(foundFileSystems: ReadonlyArray<FileSystem>): ScanResultsSummary {
  const fileSystems: RsSet<FileSystem> = new RsSet(foundFileSystems);

  const omittedCount = sum(
    fileSystems.map(
      // checkedNfsLinkMessages will contain an error message for each link that is to be omitted
      (fileSystem) => Object.keys(fileSystem.checkedNfsLinkMessages).length,
    ),
  );

  const isFile = (link: MixedLink): link is FileLink => link.type === "file";
  const isFolder = (link: MixedLink): link is FolderLink => link.type === "folder";

  // FileSystem is bundled with each link for further filtering
  const links: RsSet<{ fs: FileSystem; link: MixedLink }> = flattenWithUnion(
    fileSystems.map((fs) =>
      new RsSet(fs.checkedNfsLinks).mapOptional((link) => (link ? Optional.present({ fs, link }) : Optional.empty())),
    ),
  );

  const includedLinks: RsSet<MixedLink> = links
    .filter(
      // again, checkedNfsLinkMessages contains an error for each omitted link
      ({ fs, link }) => !fs.checkedNfsLinkMessages[link.fileSystemFullPath],
    )
    .map(({ link }) => link);

  const rootFileLinks: RsSet<FileLink> = includedLinks.mapOptional((link) =>
    isFile(link) ? Optional.present(link) : Optional.empty(),
  );
  const rootFolderLinks: RsSet<FolderLink> = includedLinks.mapOptional((link) =>
    isFolder(link) ? Optional.present(link) : Optional.empty(),
  );

  const linksToFilesInsideAFolder: RsSet<FileLink> = flattenWithUnion(
    rootFolderLinks.map((link) =>
      new RsSet(link.content).mapOptional((link) => (isFile(link) ? Optional.present(link) : Optional.empty())),
    ),
  );
  const fileLinks: RsSet<FileLink> = rootFileLinks.union(linksToFilesInsideAFolder);

  return {
    availableCount: fileLinks.size,
    totalFileSize: sum(fileLinks.map((link) => link.size)),
    omittedCount,
  };
}
