import { describe, expect, test } from "vitest";
import type { FileLink, FileSystem } from "../common";
import { summariseScan } from "../fileStoreComponents/summariseScan";

const file = (fileSystemFullPath: string, size: number): FileLink => ({
  type: "file",
  size,
  fileSystemFullPath,
  path: fileSystemFullPath,
});

const fileSystem = (
  checkedNfsLinks: FileSystem["checkedNfsLinks"],
  checkedNfsLinkMessages: FileSystem["checkedNfsLinkMessages"] = {},
): FileSystem => ({
  id: "1",
  name: "samba-folder",
  foundNfsLinks: [],
  loggedAs: "sambatest",
  checkedNfsLinks,
  checkedNfsLinkMessages,
});

describe("summariseScan", () => {
  test("Files inside included folders are counted with the linked files, and links with an issue are omitted.", () => {
    const summary = summariseScan([
      fileSystem(
        [
          file("/a.txt", 8),
          null,
          { type: "folder", fileSystemFullPath: "/folder", size: null, content: [file("/folder/b.txt", 4)] },
          file("/missing.txt", 100),
        ],
        { "/missing.txt": "File not found" },
      ),
      fileSystem([file("/c.txt", 16)]),
    ]);
    expect(summary).toEqual({ availableCount: 3, totalFileSize: 28, omittedCount: 1 });
  });
  test("Nothing is included when every link has an issue.", () => {
    const summary = summariseScan([
      fileSystem([file("/a.txt", 8), file("/b.txt", 4)], { "/a.txt": "Too large", "/b.txt": "Excluded extension" }),
    ]);
    expect(summary).toEqual({ availableCount: 0, totalFileSize: 0, omittedCount: 2 });
  });
});
