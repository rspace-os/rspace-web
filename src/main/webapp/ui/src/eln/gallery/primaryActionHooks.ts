import { useDeploymentProperty } from "../../hooks/api/useDeploymentProperty";
import * as FetchingData from "../../util/fetchingData";
import * as Parsers from "../../util/parsers";
import Result from "../../util/result";
import type { URL } from "../../util/types";
import { supportedAsposeFile } from "./components/CallableAsposePreview";
import useCollabora from "./useCollabora";
import { chemistryFilePreview, type GalleryFile } from "./useGalleryListing";
import useOfficeOnline from "./useOfficeOnline";

const dnaFileExtensions = ["fa", "gb", "gbk", "fasta", "fa", "dna", "seq", "sbd", "embl", "ab1"];

/**
 * Aspose, `/molbiol/dna/png` and the chemistry preview URL are all keyed on the live record, so a
 * pinned file gets no preview rather than the wrong one, as its thumbnail already does. Images and
 * PDFs are exempt: they resolve through the version-aware `downloadHref`.
 */
function previewCanAddressTheVersion(file: GalleryFile): Result<null> {
  if (typeof file.pinnedVersion !== "number") return Result.Ok(null);
  return Result.Error([new Error("A past version of this file cannot be previewed.")]);
}

/**
 * Hook that provides a function that can be used to check if a file can be
 * previewed as a DNA sequence in SnapGene. If it can, then a function that
 * returns null is returned.
 */
export function useSnapGenePreviewOfGalleryFile(): (file: GalleryFile) => Result<null> {
  const snapGeneEnabled = useDeploymentProperty("snapgene.available");
  return (file) => {
    if (!file.extension) return Result.Error([new Error("File extension is missing")]);
    if (!dnaFileExtensions.includes(file.extension)) return Result.Error([new Error("The file is not a DNA file")]);
    return previewCanAddressTheVersion(file)
      .flatMap(() => FetchingData.getSuccessValue(snapGeneEnabled))
      .flatMap(Parsers.isString)
      .flatMap((str) =>
        str === "ALLOWED"
          ? Result.Ok(null)
          : Result.Error([new Error("The system admin has not made SnapGene available")]),
      );
  };
}

/**
 * Hook that provides a function that can be used to check if a file can be
 * previewed as an image. If it can, then a function that produces a URL to
 * image file of such a preview is returned.
 */
export function useImagePreviewOfGalleryFile(): (file: GalleryFile) => Result<() => Promise<URL>> {
  return (file) => {
    if (file.isImage && file.downloadHref) return Result.Ok(file.downloadHref);
    return previewCanAddressTheVersion(file)
      .flatMap(() => chemistryFilePreview(file))
      .map((url) => () => Promise.resolve(url))
      .mapError(() => new Error("The file is not an image"));
  };
}

/**
 * Hook that provides a function that can be used to check if a file can be
 * edited with Collabora. If it can, then a URL to the collabora instance where
 * the document can be edited it returned.
 */
export function useCollaboraEdit(): (file: GalleryFile) => Result<string> {
  const collaboraEnabled = useDeploymentProperty("collabora.wopi.enabled");
  const { supportedExts: supportedCollaboraExts } = useCollabora({
    enabled: FetchingData.getSuccessValue(collaboraEnabled).flatMap(Parsers.isBoolean).orElse(false),
  });
  return (file) => {
    /*
     * canBeEdited is enforced here, not just in the Actions menu: this opens the live document,
     * addressed by an unversioned globalId, and usePrimaryAction is the other route to an editor
     * (tile double-click, the InfoPanel button, the tree and the carousel).
     */
    return FetchingData.getSuccessValue(collaboraEnabled)
      .flatMap(Parsers.isBoolean)
      .flatMap(Parsers.isTrue)
      .mapError(() => new Error("Collabora is not enabled"))
      .flatMap(() => file.canBeEdited)
      .flatMap(() => Parsers.isNotNull(file.extension))
      .flatMap((extension) =>
        supportedCollaboraExts.has(extension)
          ? Result.Ok(null)
          : Result.Error([new Error("Selected file's extension is not supported by collabora")]),
      )
      .map(() => file.globalId)
      .flatMap(Parsers.isNotBottom)
      .map((globalId) => {
        return `/collaboraOnline/${globalId}/edit`;
      });
  };
}

/**
 * Hook that provides a function that can be used to check if a file can be
 * edited with Office Online. If it can, then a URL to the collabora instance
 * where the document can be edited it returned.
 */
export function useOfficeOnlineEdit(): (file: GalleryFile) => Result<string> {
  const officeOnlineEnabled = useDeploymentProperty("msoffice.wopi.enabled");
  const { supportedExts: supportedOfficeOnlineExts } = useOfficeOnline({
    enabled: FetchingData.getSuccessValue(officeOnlineEnabled).flatMap(Parsers.isBoolean).orElse(false),
  });
  return (file) => {
    // as for Collabora above: this opens the live document, so a past version must be refused
    return FetchingData.getSuccessValue(officeOnlineEnabled)
      .flatMap(Parsers.isBoolean)
      .flatMap(Parsers.isTrue)
      .mapError(() => new Error("Office Online is not enabled"))
      .flatMap(() => file.canBeEdited)
      .flatMap(() => Parsers.isNotNull(file.extension))
      .flatMap((extension) =>
        supportedOfficeOnlineExts.has(extension)
          ? Result.Ok(null)
          : Result.Error([new Error("Selected file's extension is not supported by office online")]),
      )
      .map(() => file.globalId)
      .flatMap(Parsers.isNotBottom)
      .map((globalId) => {
        return `/officeOnline/${globalId}/view`;
      });
  };
}

/**
 * Hook that returns a function that can be used to check if a file is a PDF.
 * If it is, then a function that produces a URL to the PDF file is returned.
 */
export function usePdfPreviewOfGalleryFile(): (file: GalleryFile) => Result<() => Promise<URL>> {
  return (file) => {
    if (file.extension !== "pdf") return Result.Error([new Error("The file is not a PDF")]);
    if (!file.downloadHref) return Result.Error([new Error("URL to download is missing")]);
    return Result.Ok(file.downloadHref);
  };
}

/**
 * Hook that returns a function that can be used to check if a file can be
 * previewed by having Aspose generate a PDF.
 */
export function useAsposePreviewOfGalleryFile(): (file: GalleryFile) => Result<null> {
  const asposeEnabled = useDeploymentProperty("aspose.enabled");
  return (file) => {
    return FetchingData.getSuccessValue(asposeEnabled)
      .flatMap(Parsers.isBoolean)
      .flatMap(Parsers.isTrue)
      .mapError(() => new Error("Aspose is not enabled"))
      .flatMap(() => previewCanAddressTheVersion(file))
      .flatMap(() => supportedAsposeFile(file));
  };
}

export function useShowSnippet(): (file: GalleryFile) => Result<null> {
  return (file) => {
    if (file.isSnippet) return Result.Ok(null);
    return Result.Error([new Error("The file is not a snippet")]);
  };
}

/**
 * A hook that returns a function that can be used to determine what primary
 * action should be presented to the user given a particular file. This will
 * depend on the file type and what services as available.
 */
export default function usePrimaryAction(): (file: GalleryFile) => Result<
  | { tag: "open" }
  | {
      tag: "image";
      downloadHref: () => Promise<URL>;
      caption: ReadonlyArray<string>;
    }
  | { tag: "collabora"; url: string }
  | { tag: "officeonline"; url: string }
  | { tag: "pdf"; downloadHref: () => Promise<URL> }
  | { tag: "aspose" }
  | { tag: "snapgene"; file: GalleryFile }
  | { tag: "snippet" }
> {
  const canPreviewAsImage = useImagePreviewOfGalleryFile();
  const canEditWithCollabora = useCollaboraEdit();
  const canEditWithOfficeOnline = useOfficeOnlineEdit();
  const canPreviewAsPdf = usePdfPreviewOfGalleryFile();
  const canPreviewWithAspose = useAsposePreviewOfGalleryFile();
  const canPreviewWithSnapGene = useSnapGenePreviewOfGalleryFile();
  const canShowSnippet = useShowSnippet();

  return (file) =>
    file.canOpen
      .map(() => ({ tag: "open" as const }))
      .orElseTry(() =>
        canPreviewAsImage(file).map((downloadHref) => ({
          tag: "image" as const,
          downloadHref,
          caption: [
            file.description.match({
              missing: () => "",
              empty: () => "",
              present: (desc) => desc,
            }),
            file.name,
          ],
        })),
      )
      .orElseTry(() => canShowSnippet(file).map(() => ({ tag: "snippet" as const })))
      .orElseTry(() =>
        canEditWithCollabora(file).map((url) => ({
          tag: "collabora" as const,
          url,
        })),
      )
      .orElseTry(() =>
        canEditWithOfficeOnline(file).map((url) => ({
          tag: "officeonline" as const,
          url,
        })),
      )
      .orElseTry(() =>
        canPreviewAsPdf(file).map((downloadHref) => ({
          tag: "pdf" as const,
          downloadHref,
        })),
      )
      .orElseTry(() =>
        canPreviewWithSnapGene(file).map(() => ({
          tag: "snapgene" as const,
          file,
        })),
      )
      .orElseTry(() => canPreviewWithAspose(file).map(() => ({ tag: "aspose" as const })));
}
