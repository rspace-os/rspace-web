import { ThemeProvider } from "@mui/material/styles";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import React from "react";
import Alerts from "@/components/Alerts/Alerts";
import { LandmarksProvider } from "@/components/LandmarksContext";
import createAccentedTheme from "../../../accentedTheme";
import { ACCENT_COLOR } from "../../../assets/branding/irods";
import Result from "../../../util/result";
import type { GallerySection } from "../common";
import { Description, dummyId, Filestore, type GalleryFile } from "../useGalleryListing";
import { GallerySelection, useGallerySelection } from "../useGallerySelection";
import ActionsMenu from "./ActionsMenu";

const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      retry: false,
    },
  },
});

const nonFolderFile: GalleryFile = {
  deconstructor: () => {},
  id: dummyId(),
  globalId: "GF1",
  name: "Foo",
  extension: "txt",
  creationDate: new Date(),
  modificationDate: new Date(),
  type: "image",
  thumbnailUrl: "example.com",
  ownerId: 1,
  ownerName: "Joe Bloggs",
  ownerUsername: "joebloggs",
  description: new Description({ key: "empty" }),
  version: 1,
  size: 1024,
  path: [],
  pathAsString: () => "",
  isFolder: false,
  isSystemFolder: false,
  isSharedFolder: false,
  isImage: true,
  isSnippet: false,
  isSnippetFolder: false,
  transformFilename(f: (filename: string) => string) {
    return f("Foo");
  },
  setName: () => {},
  setDescription: () => {},
  linkedDocuments: null,
  canOpen: Result.Error([new Error("I'm not a folder")]),
  canDuplicate: Result.Ok(null),
  canDelete: Result.Ok(null),
  canRename: Result.Ok(null),
  canMoveToIrods: Result.Ok(null),
  canMoveToS3: Result.Ok(null),
  canBeExported: Result.Ok(null),
  canBeMoved: Result.Ok(null),
  canUploadNewVersion: Result.Ok(null),
  canBeLoggedOutOf: Result.Ok(null),
  canBeEdited: Result.Ok(null),
  canViewVersionHistory: Result.Ok(null),
  treeViewItemId: "GF1",
  key: "GF1",
  metadata: {},
};

const folderFile: GalleryFile = {
  deconstructor: () => {},
  id: dummyId(),
  globalId: "GF2",
  name: "Foo",
  extension: "",
  creationDate: new Date(),
  modificationDate: new Date(),
  type: "folder",
  thumbnailUrl: "example.com",
  ownerId: 1,
  ownerName: "Joe Bloggs",
  ownerUsername: "joebloggs",
  description: new Description({ key: "empty" }),
  version: 1,
  size: 1024,
  path: [],
  pathAsString: () => "",
  isFolder: true,
  isSystemFolder: false,
  isSharedFolder: false,
  isImage: false,
  isSnippet: false,
  isSnippetFolder: false,
  transformFilename(f: (filename: string) => string) {
    return f("Foo");
  },
  setName: () => {},
  setDescription: () => {},
  linkedDocuments: null,
  canOpen: Result.Ok(null),
  canDuplicate: Result.Ok(null),
  canDelete: Result.Ok(null),
  canRename: Result.Ok(null),
  canMoveToIrods: Result.Ok(null),
  canMoveToS3: Result.Ok(null),
  canBeExported: Result.Ok(null),
  canBeMoved: Result.Ok(null),
  canUploadNewVersion: Result.Ok(null),
  canBeLoggedOutOf: Result.Ok(null),
  canBeEdited: Result.Ok(null),
  canViewVersionHistory: Result.Error([new Error("Folders do not have a version history.")]),
  treeViewItemId: "GF2",
  key: "GF2",
  metadata: {},
};

const snippetFile: GalleryFile = {
  deconstructor: () => {},
  id: dummyId(),
  globalId: "GF3",
  name: "My Snippet",
  extension: "txt",
  creationDate: new Date(),
  modificationDate: new Date(),
  type: "Snippet",
  thumbnailUrl: "example.com",
  ownerId: 1,
  ownerName: "Joe Bloggs",
  ownerUsername: "joebloggs",
  description: new Description({ key: "empty" }),
  version: 1,
  size: 512,
  path: [],
  pathAsString: () => "",
  isFolder: false,
  isSystemFolder: false,
  isSharedFolder: false,
  isImage: false,
  isSnippet: true,
  isSnippetFolder: false,
  transformFilename(f: (filename: string) => string) {
    return f("My Snippet");
  },
  setName: () => {},
  setDescription: () => {},
  linkedDocuments: null,
  canOpen: Result.Error([new Error("I'm not a folder")]),
  canDuplicate: Result.Ok(null),
  canDelete: Result.Ok(null),
  canRename: Result.Ok(null),
  canMoveToIrods: Result.Ok(null),
  canMoveToS3: Result.Ok(null),
  canBeExported: Result.Ok(null),
  canBeMoved: Result.Ok(null),
  canUploadNewVersion: Result.Ok(null),
  canBeLoggedOutOf: Result.Ok(null),
  canBeEdited: Result.Ok(null),
  canViewVersionHistory: Result.Error([new Error("Snippets do not have a version history.")]),
  treeViewItemId: "GF3",
  key: "GF3",
  metadata: {},
};

function sharedFolderInPath({
  id,
  isSystemFolder = false,
}: {
  id: ReturnType<typeof dummyId>;
  isSystemFolder?: boolean;
}): GalleryFile {
  return {
    ...folderFile,
    id,
    globalId: `SHARED_${id}`,
    key: `SHARED_${id}`,
    name: isSystemFolder ? "Shared root" : "Shared folder",
    isSystemFolder,
    isSharedFolder: true,
  };
}

function renderWithProviders(
  files: Array<GalleryFile>,
  opts?: { path?: ReadonlyArray<GalleryFile>; section?: GallerySection },
) {
  return (
    <QueryClientProvider client={queryClient}>
      <React.Suspense fallback={null}>
        <ThemeProvider theme={createAccentedTheme(ACCENT_COLOR)}>
          <Alerts>
            <LandmarksProvider>
              <GallerySelection>
                <ActionsMenuWrapper files={files} path={opts?.path ?? null} section={opts?.section ?? "Images"} />
              </GallerySelection>
            </LandmarksProvider>
          </Alerts>
        </ThemeProvider>
      </React.Suspense>
    </QueryClientProvider>
  );
}

function ActionsMenuWrapper({
  files,
  path,
  section,
  refreshListing = () => Promise.reject(new Error("not implemented")),
}: {
  files: Array<GalleryFile>;
  path: ReadonlyArray<GalleryFile> | null;
  section: GallerySection;
  refreshListing?: () => Promise<void>;
}) {
  const selection = useGallerySelection();
  React.useEffect(() => {
    selection.clear();
    for (const file of files) {
      selection.append(file);
    }
  }, []);
  return (
    <ActionsMenu
      refreshListing={refreshListing}
      section={section}
      folderId={{ tag: "success", value: -1 }}
      path={path}
    />
  );
}

const writableS3Filestore = new Filestore({
  id: dummyId(),
  name: "lrz-rs-experiments",
  filesystemId: 1,
  filesystemName: "LRZ filestore",
  filesystemType: "S3",
  canWrite: true,
  ownerName: "Joe Bloggs",
});

export function ActionsMenuInWritableS3Filestore() {
  return renderWithProviders([], { path: [writableS3Filestore], section: "NetworkFiles" });
}

export function ActionsMenuWithNoSelection() {
  return renderWithProviders([]);
}

export function ActionsMenuWithNonFolder() {
  return renderWithProviders([nonFolderFile]);
}

/** An image whose download fails the way axios fails a blob request: the reason is in a JSON blob. */
export function ActionsMenuWithImageThatCannotBeOpened({ reason }: { reason: string }) {
  return renderWithProviders([
    {
      ...nonFolderFile,
      downloadHref: () =>
        Promise.reject(
          Object.assign(new Error("Request failed with status code 500"), {
            response: { data: new Blob([JSON.stringify({ message: reason })], { type: "application/json" }) },
          }),
        ),
    },
  ]);
}

const otherImageFile: GalleryFile = {
  ...nonFolderFile,
  id: dummyId(),
  globalId: "GF9",
  key: "GF9",
  treeViewItemId: "GF9",
  name: "Bar",
  transformFilename(f: (filename: string) => string) {
    return f("Bar");
  },
};

/**
 * An editable image, plus a button that replaces the selection with another
 * image, for checking that saving an edit uses the image that was opened.
 */
export function ActionsMenuWithEditableImageAndOtherImage() {
  return (
    <QueryClientProvider client={queryClient}>
      <React.Suspense fallback={null}>
        <ThemeProvider theme={createAccentedTheme(ACCENT_COLOR)}>
          <Alerts>
            <LandmarksProvider>
              <GallerySelection>
                <ActionsMenuWrapper
                  files={[{ ...nonFolderFile, downloadHref: () => Promise.resolve("https://example.com/image.png") }]}
                  path={null}
                  section="Images"
                  refreshListing={() => Promise.resolve()}
                />
                <SelectOtherImageButton />
              </GallerySelection>
            </LandmarksProvider>
          </Alerts>
        </ThemeProvider>
      </React.Suspense>
    </QueryClientProvider>
  );
}

function SelectOtherImageButton() {
  const selection = useGallerySelection();
  return (
    <button
      type="button"
      aria-label="Select other image"
      onClick={() => {
        selection.clear();
        selection.append(otherImageFile);
      }}
    />
  );
}

export function ActionsMenuWithFolder() {
  return renderWithProviders([folderFile]);
}

export function ActionsMenuWithMultipleFiles() {
  return renderWithProviders([folderFile, { ...folderFile, globalId: "GF4", key: "GF4" }]);
}

export function ActionsMenuWithSnippet() {
  return renderWithProviders([snippetFile]);
}

export function ActionsMenuWithMixedSelection() {
  return renderWithProviders([snippetFile, nonFolderFile]);
}

export function ActionsMenuWithMultipleSnippets() {
  return renderWithProviders([
    snippetFile,
    {
      ...snippetFile,
      globalId: "GF5",
      key: "GF5",
      id: dummyId(),
      name: "My Second Snippet",
    },
  ]);
}

export function ActionsMenuWithSnippetMissingGlobalId() {
  return renderWithProviders([
    {
      ...snippetFile,
      globalId: undefined,
      key: "GF_MISSING",
      id: dummyId(),
      name: "Snippet Missing Global ID",
    },
  ]);
}

export function ActionsMenuWithSnippetInSharedFolderOwnedBySelf() {
  return renderWithProviders([
    {
      ...snippetFile,
      id: dummyId(),
      globalId: "GF_SHARED_SELF",
      key: "GF_SHARED_SELF",
      name: "My Shared Snippet",
      ownerId: 1,
      path: [sharedFolderInPath({ id: dummyId() })],
    },
  ]);
}

export function ActionsMenuWithSnippetInSharedFolderOwnedByOther() {
  return renderWithProviders([
    {
      ...snippetFile,
      id: dummyId(),
      globalId: "GF_SHARED_OTHER",
      key: "GF_SHARED_OTHER",
      name: "Someone Else's Shared Snippet",
      ownerId: 99,
      ownerName: "Other User",
      ownerUsername: "otheruser",
      path: [sharedFolderInPath({ id: dummyId() })],
    },
  ]);
}

export function ActionsMenuWithSnippetInSystemSharedFolder() {
  return renderWithProviders([
    {
      ...snippetFile,
      id: dummyId(),
      globalId: "GF_SHARED_SYSTEM",
      key: "GF_SHARED_SYSTEM",
      name: "System Shared Snippet",
      ownerId: 99,
      ownerName: "Other User",
      ownerUsername: "otheruser",
      path: [sharedFolderInPath({ id: dummyId(), isSystemFolder: true })],
    },
  ]);
}
