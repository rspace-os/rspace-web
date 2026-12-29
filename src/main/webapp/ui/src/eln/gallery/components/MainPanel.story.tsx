import CssBaseline from "@mui/material/CssBaseline";
import { ThemeProvider } from "@mui/material/styles";
import StyledEngineProvider from "@mui/styled-engine/StyledEngineProvider";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import React from "react";
import { BrowserRouter } from "react-router";
import createAccentedTheme from "@/accentedTheme";
import Alerts from "@/components/Alerts/Alerts";
import Analytics from "@/components/Analytics";
import ErrorBoundary from "@/components/ErrorBoundary";
import { LandmarksProvider } from "@/components/LandmarksContext";
import { UiPreferences } from "@/hooks/api/useUiPreference";
import { DisableDragAndDropByDefault } from "@/hooks/ui/useFileImportDragAndDrop";
import { incrementForever, take } from "@/util/iterators";
import { Optional } from "@/util/optional";
import { ACCENT_COLOR } from "../../../assets/branding/rspace/gallery";
import { Description, LocalGalleryFile } from "../useGalleryListing";
import { GallerySelection } from "../useGallerySelection";
import MainPanel from "./MainPanel";
import OpenFolderProvider from "./OpenFolderProvider";

const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });

export function mkStoryImage(
  i: number,
  { name, folder = false }: { name?: string; folder?: boolean } = {},
): LocalGalleryFile {
  return new LocalGalleryFile({
    id: i,
    globalId: `GF${i}`,
    name: name ?? (folder ? `Folder${i}` : `Image${i}.jpg`),
    extension: folder ? null : "jpg",
    creationDate: new Date("2023-01-01T00:00:00Z"),
    modificationDate: new Date("2023-01-01T00:00:00Z"),
    description: Description.Empty(),
    type: folder ? "Folder" : "Image",
    isSystemFolder: false,
    isSharedFolder: false,
    ownerId: 1,
    ownerName: "user1",
    ownerUsername: "user1",
    path: [],
    gallerySection: "Images",
    size: 0,
    version: 1,
    thumbnailId: null,
    originalImageId: null,
    metadata: {},
    token: "",
  });
}

/**
 * Lets a test replace the listing after mount, as a refresh or a newly loaded
 * page would, without re-rendering the providers above the panel (a new
 * GallerySelection would drop the selection).
 */
export type StoryListingController = {
  list: ReadonlyArray<LocalGalleryFile>;
  setList: (list: ReadonlyArray<LocalGalleryFile>) => void;
};

function ControlledMainPanel({
  initialList,
  controller,
}: {
  initialList: ReadonlyArray<LocalGalleryFile>;
  controller?: StoryListingController;
}): React.ReactNode {
  const [list, setList] = React.useState(initialList);
  React.useEffect(() => {
    if (!controller) return;
    controller.list = list;
    controller.setList = setList;
  }, [controller, list]);
  const galleryListing = React.useMemo(
    () => ({
      tag: "success" as const,
      value: {
        tag: "list" as const,
        list,
        totalHits: list.length,
        loadMore: Optional.empty<() => Promise<void>>(),
        refreshing: false,
      },
    }),
    [list],
  );
  return (
    <MainPanel
      selectedSection="Images"
      path={[]}
      setSelectedSection={() => {}}
      galleryListing={galleryListing}
      folderId={{ tag: "success", value: -1 }}
      refreshListing={async () => {}}
      sortOrder="ASC"
      orderBy="name"
      setSortOrder={() => {}}
      setOrderBy={() => {}}
      appliedSearchTerm=""
      setAppliedSearchTerm={() => {}}
    />
  );
}

/**
 * An example gallery listing with just a bunch of images. With `folderAt`, the
 * files at those indexes are folders instead, which gives drag tests drop
 * targets.
 */
export function BunchOfImages({
  count = 8,
  folderAt,
  controller,
}: {
  count?: number;
  folderAt?: number | ReadonlyArray<number>;
  controller?: StoryListingController;
} = {}): React.ReactNode {
  const folders = typeof folderAt === "number" ? [folderAt] : (folderAt ?? []);
  const [initialList] = React.useState(() =>
    [...take(incrementForever(), count)].map((i) => mkStoryImage(i, { folder: folders.includes(i) })),
  );

  return (
    <React.StrictMode>
      <QueryClientProvider client={queryClient}>
        <ErrorBoundary>
          <BrowserRouter>
            <StyledEngineProvider injectFirst>
              <CssBaseline />
              <ThemeProvider theme={createAccentedTheme(ACCENT_COLOR)}>
                <Analytics>
                  <UiPreferences>
                    <DisableDragAndDropByDefault>
                      <Alerts>
                        <LandmarksProvider>
                          <GallerySelection>
                            <OpenFolderProvider setPath={() => {}}>
                              <ControlledMainPanel initialList={initialList} controller={controller} />
                            </OpenFolderProvider>
                          </GallerySelection>
                        </LandmarksProvider>
                      </Alerts>
                    </DisableDragAndDropByDefault>
                  </UiPreferences>
                </Analytics>
              </ThemeProvider>
            </StyledEngineProvider>
          </BrowserRouter>
        </ErrorBoundary>
      </QueryClientProvider>
    </React.StrictMode>
  );
}

/**
 * A gallery listing with nested folders:
 * - Root contains "Outer folder"
 * - "Outer folder" contains "Inner folder"
 * - "Inner folder" contains "Some image"
 */
export function NestedFoldersWithImageFile(): React.ReactNode {
  const MOCK_ROOT_WITH_OUTER_FOLDER = {
    tag: "success" as const,
    value: {
      tag: "list" as const,
      list: [
        new LocalGalleryFile({
          id: 1,
          globalId: "GF1",
          name: "Outer folder",
          extension: null,
          creationDate: new Date("2023-01-01T00:00:00Z"),
          modificationDate: new Date("2023-01-01T00:00:00Z"),
          description: Description.Empty(),
          type: "Folder",
          isSystemFolder: false,
          isSharedFolder: false,
          ownerId: 1,
          ownerName: "user1",
          ownerUsername: "user1",
          path: [],
          gallerySection: "Images",
          size: 0,
          version: 1,
          thumbnailId: null,
          originalImageId: null,
          metadata: {},
          token: "",
        }),
      ],
      totalHits: 1,
      loadMore: Optional.empty<() => Promise<void>>(),
      refreshing: false,
    },
  };

  const MOCK_OUTER_FOLDER_LISTING = {
    tag: "success" as const,
    value: {
      tag: "list" as const,
      list: [
        new LocalGalleryFile({
          id: 2,
          globalId: "GF2",
          name: "Inner folder",
          extension: null,
          creationDate: new Date("2023-01-01T00:00:00Z"),
          modificationDate: new Date("2023-01-01T00:00:00Z"),
          description: Description.Empty(),
          type: "Folder",
          isSystemFolder: false,
          isSharedFolder: false,
          ownerId: 1,
          ownerName: "user1",
          ownerUsername: "user1",
          path: [MOCK_ROOT_WITH_OUTER_FOLDER.value.list[0]],
          gallerySection: "Images",
          size: 0,
          version: 1,
          thumbnailId: null,
          originalImageId: null,
          metadata: {},
          token: "",
        }),
      ],
      totalHits: 1,
      loadMore: Optional.empty<() => Promise<void>>(),
      refreshing: false,
    },
  };

  const MOCK_INNER_FOLDER_LISTING = {
    tag: "success" as const,
    value: {
      tag: "list" as const,
      list: [
        new LocalGalleryFile({
          id: 3,
          globalId: "GL3",
          name: "Some image",
          extension: "png",
          creationDate: new Date("2023-01-01T00:00:00Z"),
          modificationDate: new Date("2023-01-01T00:00:00Z"),
          description: Description.Empty(),
          type: "Image",
          isSystemFolder: false,
          isSharedFolder: false,
          ownerId: 1,
          ownerName: "user1",
          ownerUsername: "user1",
          path: [MOCK_ROOT_WITH_OUTER_FOLDER.value.list[0], MOCK_OUTER_FOLDER_LISTING.value.list[0]],
          gallerySection: "Images",
          size: 0,
          version: 1,
          thumbnailId: null,
          originalImageId: null,
          metadata: {},
          token: "",
        }),
      ],
      totalHits: 1,
      loadMore: Optional.empty<() => Promise<void>>(),
      refreshing: false,
    },
  };
  const [galleryListing, setGalleryListing] =
    React.useState<React.ComponentProps<typeof MainPanel>["galleryListing"]>(MOCK_ROOT_WITH_OUTER_FOLDER);
  const [path, setPath] = React.useState<React.ComponentProps<typeof MainPanel>["path"]>([]);

  return (
    <React.StrictMode>
      <QueryClientProvider client={queryClient}>
        <ErrorBoundary>
          <BrowserRouter>
            <StyledEngineProvider injectFirst>
              <CssBaseline />
              <ThemeProvider theme={createAccentedTheme(ACCENT_COLOR)}>
                <Analytics>
                  <UiPreferences>
                    <DisableDragAndDropByDefault>
                      <Alerts>
                        <LandmarksProvider>
                          <GallerySelection>
                            <OpenFolderProvider
                              setPath={(newPath) => {
                                if (newPath.length === 0) {
                                  setGalleryListing(MOCK_ROOT_WITH_OUTER_FOLDER);
                                  setPath([]);
                                } else if (newPath.length === 1) {
                                  setGalleryListing(MOCK_OUTER_FOLDER_LISTING);
                                  setPath([MOCK_ROOT_WITH_OUTER_FOLDER.value.list[0]]);
                                } else if (newPath.length === 2) {
                                  setGalleryListing(MOCK_INNER_FOLDER_LISTING);
                                  setPath([
                                    MOCK_ROOT_WITH_OUTER_FOLDER.value.list[0],
                                    MOCK_OUTER_FOLDER_LISTING.value.list[0],
                                  ]);
                                }
                              }}
                            >
                              <MainPanel
                                selectedSection="Images"
                                path={path}
                                setSelectedSection={() => {
                                  setGalleryListing(MOCK_ROOT_WITH_OUTER_FOLDER);
                                  setPath([]);
                                }}
                                galleryListing={galleryListing}
                                folderId={{ tag: "success", value: -1 }}
                                refreshListing={async () => {}}
                                sortOrder="ASC"
                                orderBy="name"
                                setSortOrder={() => {}}
                                setOrderBy={() => {}}
                                appliedSearchTerm=""
                                setAppliedSearchTerm={() => {}}
                              />
                            </OpenFolderProvider>
                          </GallerySelection>
                        </LandmarksProvider>
                      </Alerts>
                    </DisableDragAndDropByDefault>
                  </UiPreferences>
                </Analytics>
              </ThemeProvider>
            </StyledEngineProvider>
          </BrowserRouter>
        </ErrorBoundary>
      </QueryClientProvider>
    </React.StrictMode>
  );
}
