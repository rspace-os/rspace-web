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
import { GallerySelection, useGallerySelection } from "../useGallerySelection";
import MainPanel from "./MainPanel";
import OpenFolderProvider from "./OpenFolderProvider";

const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });

/**
 * The stories swap in mock listings, so this clears the selection on opening a folder as `useGalleryListing` does
 * when it fetches the new listing.
 */
function MockListingOpenFolderProvider({
  setPath,
  children,
}: React.ComponentProps<typeof OpenFolderProvider>): React.ReactNode {
  const selection = useGallerySelection();
  return (
    <OpenFolderProvider
      setPath={(newPath) => {
        selection.clear();
        setPath(newPath);
      }}
    >
      {children}
    </OpenFolderProvider>
  );
}

/**
 * An example gallery listing with just a bunch of images and no folders.
 */
export function BunchOfImages(): React.ReactNode {
  const MOCK_ROOT_WITH_IMAGES = {
    tag: "success" as const,
    value: {
      tag: "list" as const,
      list: [
        ...[...take(incrementForever(), 8)].map(
          (i) =>
            new LocalGalleryFile({
              id: i,
              globalId: `GF${i}`,
              name: `Image${i}.jpg`,
              extension: "jpg",
              creationDate: new Date("2023-01-01T00:00:00Z"),
              modificationDate: new Date("2023-01-01T00:00:00Z"),
              description: Description.Empty(),
              type: "Image",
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
        ),
      ],
      totalHits: 8,
      loadMore: Optional.empty<() => Promise<void>>(),
      refreshing: false,
    },
  };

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
                              <MainPanel
                                selectedSection="Images"
                                path={[]}
                                setSelectedSection={() => {}}
                                galleryListing={MOCK_ROOT_WITH_IMAGES}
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
                            <MockListingOpenFolderProvider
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
                            </MockListingOpenFolderProvider>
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
