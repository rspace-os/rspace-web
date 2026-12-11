import { action, makeObservable, observable } from "mobx";
import React from "react";
import { useTranslation } from "react-i18next";
import axios from "@/common/axios";
import useOauthToken from "../../hooks/auth/useOauthToken";
import AlertContext, { mkAlert } from "../../stores/contexts/Alert";
import { getErrorMessage } from "../../util/error";
import * as FetchingData from "../../util/fetchingData";
import { filenameExceptExtension, justFilenameExtension } from "../../util/files";
import { Optional } from "../../util/optional";
import * as Parsers from "../../util/parsers";
import Result from "../../util/result";
import type { URL as UrlType } from "../../util/types";
import { GALLERY_SECTION, type GallerySection, gallerySectionCollectiveNoun, parseGallerySection } from "./common";
import { useFilestoreLogin } from "./components/FilestoreLoginDialog";
import { FilestoreLinkedDocumentsPanel, LinkedDocumentsPanel } from "./components/LinkedDocumentsPanel";
import { FilestoreReferencingInventoryItemsPanel } from "./components/ReferencingInventoryItemsPanel";
import EXT_BY_TYPE from "./fileExtensionsByType.json";
import { useGallerySelection } from "./useGallerySelection";

/**
 * The Id of a Gallery file. It may be null if the filesystem being accessed
 * does not support ids. It is an opaque alias because all other modules should
 * either use the `key` attribute to get a globally unique string, or use the
 * `idToString` function to get a string representation of the Id, with
 * explicit handling for the case where there isn't an id.
 */
export type Id = number | null;

/*
 * dummyId is for use in tests ONLY. All other Ids MUST be got from API calls.
 */
let nextDummyId = 0;
/**
 * Create a new dummy Id
 */
export const dummyId: () => Id = () => {
  return nextDummyId++;
};
/**
 * Produce a string representation of the Id
 */
export function idToString(id: Id): Result<string> {
  if (id === null) return Result.Error([new Error("Id is null")]);
  return Result.Ok(`${id}`);
}

/*
 * Maps file extensions to icon files
 */
const mapToSvgImageIcon = (extensions: ReadonlyArray<string>, filename: string): ReadonlyArray<[string, string]> =>
  extensions.map((ext) => [ext, `/images/icons/${filename}.svg`]);
const fileIconMap = new Map([
  ...mapToSvgImageIcon(EXT_BY_TYPE.CHEMISTRY, "chemistry"),
  ...mapToSvgImageIcon(EXT_BY_TYPE.DNA, "dna"),
  ...mapToSvgImageIcon(EXT_BY_TYPE.AUDIO, "audio"),
  ...mapToSvgImageIcon(EXT_BY_TYPE.VIDEO, "video"),
  ...mapToSvgImageIcon(EXT_BY_TYPE.SPREADSHEET, "sheet"),
  ...mapToSvgImageIcon(EXT_BY_TYPE.IMAGES, "image"),
  ...mapToSvgImageIcon(EXT_BY_TYPE.DOCUMENTS, "document"),
  ...mapToSvgImageIcon(EXT_BY_TYPE.PRESENTATION, "presentation"),
  ...mapToSvgImageIcon(EXT_BY_TYPE.HTML, "html"),
  ...mapToSvgImageIcon(EXT_BY_TYPE.CSV, "csv"),
  ...mapToSvgImageIcon(EXT_BY_TYPE.PDF, "pdf"),
  ...mapToSvgImageIcon(EXT_BY_TYPE.XML, "xml"),
  ...mapToSvgImageIcon(EXT_BY_TYPE.ZIP, "zip"),
]);

type DescriptionInternalState = { key: "missing" } | { key: "empty" } | { key: "present"; value: string };
/**
 * All local Gallery files have a description, but this description may be
 * empty. Filestores and filestores in filestores will not have a description.
 */
export class Description {
  private readonly state: DescriptionInternalState;

  constructor(state: DescriptionInternalState) {
    this.state = state;
  }

  static Missing(): Description {
    return new Description({ key: "missing" });
  }

  static Empty(): Description {
    return new Description({ key: "empty" });
  }

  static Present(value: string): Description {
    return new Description({ key: "present", value });
  }

  toString(): Result<string> {
    return this.match({
      missing: () => Result.Error([new Error("Description is missing")]),
      empty: () => Result.Ok(""),
      present: (d) => Result.Ok(d),
    });
  }

  match<T>(opts: { missing: () => T; empty: () => T; present: (desc: string) => T }): T {
    if (this.state.key === "missing") return opts.missing();
    if (this.state.key === "empty") return opts.empty();
    return opts.present(this.state.value);
  }
}

/**
 * Objects of this shape model files and folders in the Gallery.
 */
export interface GalleryFile {
  /*
   * clean up any resources that the object may have created
   * that wont be cleaned up by the garbage collector
   */
  deconstructor(): void;

  readonly id: Id;
  readonly globalId?: string;
  name: string;

  /*
   * A string that uniquely identifies the file/folder within the gallery.
   * This will either be an id or a path depending upon the filesystem being
   * accessed, and thus how the class implements this interface.
   */
  readonly key: string;

  // null for folders, otherwise usually a non-empty string
  readonly extension: string | null;

  readonly creationDate?: Date;
  readonly modificationDate?: Date;
  readonly type?: string;
  readonly thumbnailUrl: UrlType;
  readonly ownerId: number | null;
  readonly ownerName: string;
  readonly ownerUsername: string | null;
  description: Description;

  // In bytes. Folders are always 0 bytes
  readonly size: number;

  /*
   * A positive natural number, that is incremented whenever the user uploads a
   * new version or otherwise edits the file
   */
  readonly version?: number;

  /*
   * Set only when this object is showing one past version rather than the live
   * item, in which case it holds that version. UI that has to say which version
   * is on screen, and that it is locked, keys off this.
   */
  readonly pinnedVersion?: number;

  /*
   * A versioned global Id that refers to an original image file from which
   * this image file was created.
   */
  readonly originalImageId?: string | null;

  /*
   * A list of folders from the top gallery section to the parent of this
   * file/folder
   */
  readonly path: ReadonlyArray<GalleryFile>;

  /*
   * The names of the folders that form the path, separated with forward slashes
   */
  pathAsString(): string;

  downloadHref?: () => Promise<UrlType>;

  /*
   * These predicates should be false whenever the implementing class cannot
   * be sure that the file is of the respective type.
   */
  readonly isFolder: boolean;
  readonly isSystemFolder: boolean;
  readonly isSharedFolder: boolean;
  readonly isImage: boolean;
  readonly isSnippet: boolean;
  readonly isSnippetFolder: boolean;

  /*
   * There are various places in the UI where the user applies some
   * transformation to the name of either a folder or file. Mainly the rename
   * action, but also when duplicating and in other places too. This method
   * allows the call to generate a new file name by applying a transformation
   * to the name before the extension, leaving the extension in place.
   */
  transformFilename(f: (filename: string) => string): string;

  readonly setName?: (newName: string) => void;
  readonly setDescription?: (newDescription: Description) => void;

  readonly linkedDocuments: React.ReactNode;

  readonly metadata: Record<string, string>;

  readonly canOpen: Result<null>;
  readonly canDuplicate: Result<null>;
  readonly canDelete: Result<null>;
  readonly canRename: Result<null>;
  readonly canMoveToIrods: Result<null>;
  readonly canMoveToS3: Result<null>;
  readonly canBeExported: Result<null>;
  readonly canBeMoved: Result<null>;
  readonly canUploadNewVersion: Result<null>;
  readonly canBeLoggedOutOf: Result<null>;

  /*
   * Whether this object may be edited at all. Which editor applies is decided
   * separately, from the file's type and the available integrations; this only
   * says whether editing is permissible in the first place. A past version is
   * not: Collabora and Office Online would edit the live bytes, and the image
   * editor would derive a new file from content the user is only viewing.
   */
  readonly canBeEdited: Result<null>;

  /*
   * Whether this file's version history can be listed. Only files whose bytes
   * RSpace itself stores are audited, so files held on an external filestore
   * have no history to show.
   */
  readonly canViewVersionHistory: Result<null>;

  /*
   * A unique identifier across all possible trees that this file may be
   * rendered in.
   */
  readonly treeViewItemId: string;
}

/**
 * Tries to generate a URL to an image file from the GalleryFile using the
 * chemistry service. If the file is not a chemistry file, then an error is
 * returned.
 */
export function chemistryFilePreview(file: GalleryFile): Result<string> {
  if (!file.modificationDate) return Result.Error([new Error("No modification date")]);
  const time = file.modificationDate.getTime();
  if (file.type === "Chemistry")
    return idToString(file.id).map((id) => `/gallery/getChemThumbnail/${id}/${Math.floor(time / 1000)}`);
  return Result.Error([new Error("Not a chemistry file")]);
}

/**
 * The stock icon standing for all files of a type, used when no thumbnail of
 * the content itself is available.
 */
export function iconForExtension(extension: string | null): UrlType {
  if (extension === null) return "/images/icons/unknown.svg";
  return fileIconMap.get(extension) ?? "/images/icons/unknown.svg";
}

/**
 * For some file types we generate thumbnails of the content. For others we
 * have thumbnails to represent all files of that type.
 */
function generateIconSrc(
  _name: string,
  type: string,
  extension: string | null,
  thumbnailId: number | null,
  id: Id,
  isFolder: boolean,
  isSystemFolder: boolean,
  file: GalleryFile,
  section: GallerySection,
) {
  if (isFolder) {
    if (isSystemFolder) return "/images/icons/system_folder.svg";
    return "/images/icons/folder.svg";
  }
  if (section === GALLERY_SECTION.DMPS) {
    return "/images/icons/dmp.svg";
  }
  if (file.isSnippet) return "/images/icons/snippet.svg";
  return idToString(id)
    .flatMap((idStr) => {
      if (type === "Image") {
        const time = file.modificationDate ? Math.floor(file.modificationDate.getTime() / 1000) : 0;
        return Result.Ok(`/gallery/getThumbnail/${idStr}/${time}`);
      }
      if ((type === "Documents" || type === "PdfDocuments") && thumbnailId !== null)
        return Result.Ok(`/image/docThumbnail/${idStr}/${thumbnailId}`);
      return Result.Error<string>([new Error("No pre-computed thumbnail")]);
    })
    .orElseTry(() => chemistryFilePreview(file))
    .orElseGet(() => iconForExtension(extension));
}

/**
 * These are files that are stored and managed by the RSpace system. They are
 * accessible across all sections of the Gallery with the exception of the
 * filestores section.
 */
export class LocalGalleryFile implements GalleryFile {
  readonly id: Id;
  readonly globalId: string;
  name: string;
  readonly extension: string | null;
  readonly creationDate: Date;
  readonly modificationDate: Date;
  description: Description;
  readonly type: string;
  readonly isSystemFolder: boolean;
  readonly isSharedFolder: boolean;
  readonly ownerId: number | null;
  readonly ownerName: string;
  readonly ownerUsername: string | null;
  readonly gallerySection: GallerySection;
  readonly size: number;
  readonly version: number;
  readonly thumbnailId: number | null;
  downloadHref?: () => Promise<UrlType>;
  private cachedDownloadHref?: UrlType;
  readonly originalImageId: string | null;

  // this will only ever actually be an array of LocalGalleryFile,
  // but getting the types correct here is tricky
  readonly path: ReadonlyArray<GalleryFile>;

  readonly setName: (newName: string) => void;
  readonly setDescription: (newDescription: Description) => void;

  /*
   * Gallery files of various types can each have metadata,
   * which we model as a generic key-value store.
   */
  readonly metadata: Record<string, string>;

  constructor({
    id,
    globalId,
    name,
    extension,
    creationDate,
    modificationDate,
    description,
    type,
    isSystemFolder,
    isSharedFolder,
    ownerId,
    ownerName,
    ownerUsername,
    path,
    gallerySection,
    size,
    version,
    thumbnailId,
    originalImageId,
    metadata,
    token,
  }: {
    id: Id;
    globalId: string;
    name: string;
    extension: string | null;
    creationDate: Date;
    modificationDate: Date;
    description: Description;
    type: string;
    isSystemFolder: boolean;
    isSharedFolder: boolean;
    ownerId: number | null;
    ownerName: string;
    ownerUsername: string | null;
    path: ReadonlyArray<GalleryFile>;
    gallerySection: GallerySection;
    size: number;
    version: number;
    thumbnailId: number | null;
    originalImageId: string | null;
    metadata: Record<string, string>;
    token: string;
  }) {
    makeObservable(this, {
      name: observable,
      description: observable,
    });
    this.id = id;
    this.globalId = globalId;
    this.name = name;
    this.extension = extension;
    this.creationDate = creationDate;
    this.modificationDate = modificationDate;
    this.description = description;
    this.type = type;
    this.isSystemFolder = isSystemFolder;
    this.isSharedFolder = isSharedFolder;
    this.ownerId = ownerId;
    this.ownerName = ownerName;
    this.ownerUsername = ownerUsername;
    this.path = path;
    this.gallerySection = gallerySection;
    this.size = size;
    this.version = version;
    this.thumbnailId = thumbnailId;
    this.setName = action((newName) => {
      this.name = newName;
    });
    this.setDescription = action((newDescription) => {
      this.description = newDescription;
    });
    if (!this.isFolder) {
      this.downloadHref = async () => {
        if (this.cachedDownloadHref) return this.cachedDownloadHref;
        const { data: blob } = await axios.get<Blob>(`/api/v1/files/${idToString(this.id).elseThrow()}/file`, {
          responseType: "blob",
          headers: {
            Authorization: `Bearer ${token}`,
          },
        });
        const url = URL.createObjectURL(blob);
        this.cachedDownloadHref = url;
        return url;
      };
    }
    this.originalImageId = originalImageId;
    this.metadata = metadata;
  }

  get key(): string {
    return idToString(this.id).elseThrow();
  }

  deconstructor() {
    if (this.cachedDownloadHref) URL.revokeObjectURL(this.cachedDownloadHref);
  }

  get isFolder(): boolean {
    return /Folder/.test(this.type);
  }

  get isImage(): boolean {
    return /Image/.test(this.type);
  }

  get isSnippet(): boolean {
    return /Snippet/.test(this.type);
  }

  get isSnippetFolder(): boolean {
    return this.isSystemFolder && /SNIPPETS/.test(this.name);
  }

  pathAsString(): string {
    return `/${[this.gallerySection, ...this.path.map(({ name }) => name), this.name].join("/")}/`;
  }

  get thumbnailUrl(): string {
    return generateIconSrc(
      this.name,
      this.type,
      this.extension,
      this.thumbnailId,
      this.id,
      this.isFolder,
      this.isSystemFolder,
      this,
      this.gallerySection,
    );
  }

  transformFilename(f: (filename: string) => string): string {
    if (this.isFolder || this.isSnippet || filenameExceptExtension(this.name) === this.name) return f(this.name);
    return `${f(filenameExceptExtension(this.name))}.${justFilenameExtension(this.name)}`;
  }

  get linkedDocuments(): React.ReactNode {
    return <LinkedDocumentsPanel file={this} />;
  }

  get canOpen(): Result<null> {
    if (this.isFolder) return Result.Ok(null);
    return Result.Error([new Error("Only folders can be opened.")]);
  }

  get canDuplicate(): Result<null> {
    if (this.isSystemFolder) return Result.Error([new Error("Cannot duplicate system folders.")]);
    return Result.Ok(null);
  }

  get canDelete(): Result<null> {
    if (this.isSystemFolder) return Result.Error([new Error("Cannot delete system folders.")]);
    return Result.Ok(null);
  }

  get canRename(): Result<null> {
    if (this.isSystemFolder) return Result.Error([new Error("Cannot rename system folders.")]);
    return Result.Ok(null);
  }

  get canMoveToIrods(): Result<null> {
    if (this.isFolder) return Result.Error([new Error("Cannot move folders to iRODS.")]);
    return Result.Ok(null);
  }

  get canMoveToS3(): Result<null> {
    if (this.isFolder) return Result.Error([new Error("Cannot move folders to S3.")]);
    return Result.Ok(null);
  }

  get canBeExported(): Result<null> {
    return Result.Ok(null);
  }

  get canBeMoved(): Result<null> {
    return Result.Ok(null);
  }

  get canUploadNewVersion(): Result<null> {
    if (this.isFolder) return Result.Error([new Error("Cannot upload new version of folders.")]);
    if (!this.extension)
      return Result.Error([new Error("An extension is required to be able to update the file with a new version.")]);
    return Result.Ok(null);
  }

  get canViewVersionHistory(): Result<null> {
    // deliberately not requiring an extension, unlike canUploadNewVersion: an
    // extensionless file that has been versioned still has a history to show
    if (this.isFolder) return Result.Error([new Error("Folders do not have a version history.")]);
    /*
     * A snippet is a Record rather than an EcatMediaFile, so no path gives it a
     * new version and the endpoint, which audits EcatMediaFile, cannot report on
     * it. The extension check in canUploadNewVersion happens to exclude snippets
     * because they carry no extension; this has to say so explicitly.
     */
    if (this.isSnippet) return Result.Error([new Error("Snippets do not have a version history.")]);
    return Result.Ok(null);
  }

  get canBeLoggedOutOf(): Result<null> {
    return Result.Error([new Error("Cannot log out of local files and folders.")]);
  }

  get canBeEdited(): Result<null> {
    return Result.Ok(null);
  }

  get treeViewItemId(): string {
    return `LOCAL_${idToString(this.id).elseThrow()}`;
  }
}

/**
 * Filestores are remote filesystems (e.g. iRODS, SAMBA, SFTP) that the
 * sysadmin has configured and the user has set up. They can then reference the
 * files in those filestores as if they were stored locally in the RSpace
 * instance.
 */
export class Filestore implements GalleryFile {
  id: Id;
  filesystemId: number;
  filesystemName: string;
  filesystemType: string;
  name: string;
  description: Description;
  readonly isFolder: boolean;
  readonly size: number;
  readonly path: ReadonlyArray<GalleryFile>;
  readonly metadata: Record<string, string>;
  // Per-user write permission from the filestore's userPermissions snapshot.
  // Defaults to true when the backend supplies no snapshot (see Filestore parsing).
  readonly canWrite: boolean;
  readonly ownerName: string;

  constructor({
    id,
    name,
    filesystemId,
    filesystemName,
    filesystemType,
    canWrite,
    ownerName,
  }: {
    id: Id;
    name: string;
    filesystemId: number;
    filesystemName: string;
    filesystemType: string;
    canWrite: boolean;
    ownerName: string;
  }) {
    this.id = id;
    this.name = name;
    this.description = Description.Missing();
    this.isFolder = true;
    this.size = 0;
    this.filesystemId = filesystemId;
    this.filesystemName = filesystemName;
    this.filesystemType = filesystemType;
    this.canWrite = canWrite;
    this.ownerName = ownerName;
    this.path = [];
    this.metadata = {};
  }

  deconstructor() {}

  get key(): string {
    return idToString(this.id).elseThrow();
  }

  get extension(): string | null {
    return null;
  }

  get thumbnailUrl(): string {
    return "/images/icons/filestore.svg";
  }

  get ownerId(): number | null {
    return null;
  }

  get ownerUsername(): string | null {
    return null;
  }

  pathAsString(): string {
    return "/";
  }

  get isSystemFolder(): boolean {
    return false;
  }

  get isSharedFolder(): boolean {
    return true;
  }

  get isImage(): boolean {
    return false;
  }

  get isSnippet(): boolean {
    return false;
  }

  get isSnippetFolder(): boolean {
    return false;
  }

  transformFilename(f: (filename: string) => string): string {
    return f(this.name);
  }

  get linkedDocuments(): React.ReactNode {
    return null;
  }

  get canOpen(): Result<null> {
    return Result.Ok(null);
  }

  get canDuplicate(): Result<null> {
    return Result.Error([new Error("Cannot duplicate filestores.")]);
  }

  get canDelete(): Result<null> {
    return Result.Ok(null);
  }

  get canRename(): Result<null> {
    return Result.Error([new Error("Cannot rename filestores.")]);
  }

  get canMoveToIrods(): Result<null> {
    return Result.Error([new Error("Cannot move filestores to iRODS.")]);
  }

  get canMoveToS3(): Result<null> {
    return Result.Error([new Error("Cannot move filestores to S3.")]);
  }

  get canBeExported(): Result<null> {
    return Result.Error([new Error("Filestores cannot be exported.")]);
  }

  get canBeMoved(): Result<null> {
    return Result.Error([new Error("Filestores cannot be moved.")]);
  }

  get canUploadNewVersion(): Result<null> {
    return Result.Error([new Error("Filestores cannot be updated by uploading new versions.")]);
  }

  get canViewVersionHistory(): Result<null> {
    return Result.Error([new Error("Filestores do not have a version history.")]);
  }

  get canBeLoggedOutOf(): Result<null> {
    return Result.Ok(null);
  }

  get canBeEdited(): Result<null> {
    return Result.Error([new Error("Cannot edit a filestore.")]);
  }

  get treeViewItemId(): string {
    return `FILESTORE_${idToString(this.id).elseThrow()}`;
  }
}

export class RemoteFile implements GalleryFile {
  readonly nfsId: number | null;
  name: string;
  description: Description;
  readonly isFolder: boolean;
  readonly size: number;
  readonly modificationDate: Date | undefined;
  readonly path: ReadonlyArray<GalleryFile>;
  downloadHref?: () => Promise<UrlType>;
  logicPath: string;
  remotePath: string;
  private cachedDownloadHref?: UrlType;
  readonly extension: string | null;
  readonly metadata: Record<string, string>;
  readonly ownerName: string;

  constructor({
    nfsId,
    name,
    folder,
    fileSize,
    modificationDate,
    path,
    logicPath,
    token,
    ownerName,
  }: {
    nfsId: number | null;
    name: string;
    folder: boolean;
    fileSize: number;
    modificationDate: Date | undefined;
    path: ReadonlyArray<GalleryFile>;
    logicPath: string;
    token: string;
    ownerName: string;
  }) {
    this.nfsId = nfsId;
    this.name = name;
    this.description = Description.Missing();
    this.isFolder = folder;
    this.size = fileSize;
    this.modificationDate = modificationDate;
    this.path = path;
    this.logicPath = logicPath;
    this.ownerName = ownerName;
    this.remotePath = logicPath.split(":").slice(1).join(":");
    this.metadata = {};
    if (!this.isFolder) {
      const filestoreId = path[0].id;
      this.downloadHref = async () => {
        if (this.cachedDownloadHref) return this.cachedDownloadHref;
        const urlSearchParams = new URLSearchParams();
        idToString(this.id).do((id) => {
          urlSearchParams.append("remoteId", id);
        });
        urlSearchParams.append("remotePath", this.remotePath);
        const { data: blob } = await axios.get<Blob>(
          `/api/v1/gallery/filestores/${idToString(filestoreId).elseThrow()}/download`,
          {
            params: urlSearchParams,
            responseType: "blob",
            headers: {
              Authorization: `Bearer ${token}`,
            },
          },
        );
        const url = URL.createObjectURL(blob);
        this.cachedDownloadHref = url;
        return url;
      };
      this.extension = justFilenameExtension(this.name);
    } else {
      this.extension = null;
    }
  }

  deconstructor() {
    if (this.cachedDownloadHref) URL.revokeObjectURL(this.cachedDownloadHref);
  }

  get id(): Id {
    return this.nfsId;
  }

  get key(): string {
    return this.logicPath;
  }

  get thumbnailUrl(): string {
    return generateIconSrc(
      this.name,
      "",
      justFilenameExtension(this.name),
      null,
      -1,
      this.isFolder,
      false,
      this,
      GALLERY_SECTION.NETWORKFILES,
    );
  }

  get ownerId(): number | null {
    return null;
  }

  get ownerUsername(): string | null {
    return null;
  }

  pathAsString(): string {
    const parent = Result.fromNullable(
      this.path.at(-1),
      new Error("Remote file path should never be empty."),
    ).elseThrow();
    return `${parent.pathAsString()}${this.name}/`;
  }

  get isSystemFolder(): boolean {
    return false;
  }

  get isSharedFolder(): boolean {
    return true;
  }

  get isImage(): boolean {
    return this.extension === "png" || this.extension === "jpg";
  }

  get isSnippet(): boolean {
    return false;
  }

  get isSnippetFolder(): boolean {
    return false;
  }

  transformFilename(f: (filename: string) => string): string {
    if (this.isFolder) return f(this.name);
    return `${f(filenameExceptExtension(this.name))}.${justFilenameExtension(this.name)}`;
  }

  get linkedDocuments(): React.ReactNode {
    return (
      <>
        <FilestoreLinkedDocumentsPanel file={this} />
        <FilestoreReferencingInventoryItemsPanel file={this} />
      </>
    );
  }

  get canOpen(): Result<null> {
    if (this.isFolder) return Result.Ok(null);
    return Result.Error([new Error("Only folders can be opened.")]);
  }

  get canDuplicate(): Result<null> {
    return Result.Error([new Error(`Cannot duplicate ${this.isFolder ? "folders" : "files"} stored in filestores.`)]);
  }

  /**
   * Gate for write operations (delete, move-within) on this item. Ok only when the parent filestore
   * is a writable S3 filestore; those are the only filestores whose contents RSpace can mutate. The
   * backend additionally enforces a per-object creator/age gate on delete, so a permitted action here
   * may still be rejected server-side and surfaced as an alert.
   */
  private get s3WriteGate(): Result<null> {
    const parentFilestore = this.path[0];
    if (
      !(parentFilestore instanceof Filestore) ||
      parentFilestore.filesystemType !== "S3" ||
      parentFilestore.id === null
    ) {
      return Result.Error([new Error("Only items stored in an S3 filestore can be changed from RSpace.")]);
    }
    if (!parentFilestore.canWrite) {
      return Result.Error([new Error("You do not have write access to this filestore.")]);
    }
    return Result.Ok(null);
  }

  get canDelete(): Result<null> {
    return this.s3WriteGate;
  }

  get canRename(): Result<null> {
    return Result.Error([new Error(`Cannot rename ${this.isFolder ? "folders" : "files"} stored in filestores.`)]);
  }

  get canMoveToIrods(): Result<null> {
    return Result.Error([
      new Error(`Cannot move ${this.isFolder ? "folders" : "files"} stored in filestores to iRODS.`),
    ]);
  }

  get canMoveToS3(): Result<null> {
    if (this.isFolder) {
      return Result.Error([new Error("Cannot transfer folders to S3.")]);
    }
    const parentFilestore = this.path[0];
    if (
      parentFilestore instanceof Filestore &&
      parentFilestore.filesystemType === "S3" &&
      parentFilestore.id !== null
    ) {
      return Result.Ok(null);
    }
    return Result.Error([new Error("Can only transfer files stored in an S3 filestore.")]);
  }

  get canBeExported(): Result<null> {
    return Result.Error([new Error("Contents of filestores cannot be exported.")]);
  }

  get canBeMoved(): Result<null> {
    return this.s3WriteGate;
  }

  get canUploadNewVersion(): Result<null> {
    return Result.Error([new Error("Contents of filestores cannot be updated by uploading new versions.")]);
  }

  get canViewVersionHistory(): Result<null> {
    // RSpace only references these bytes, it never recorded their changes
    return Result.Error([new Error("Files stored in filestores do not have a version history.")]);
  }

  get canBeLoggedOutOf(): Result<null> {
    return Result.Error([new Error("Cannot log out of files stored in filestores.")]);
  }

  /* Left to the editor-specific checks, as for a local file. */
  get canBeEdited(): Result<null> {
    return Result.Ok(null);
  }

  get treeViewItemId(): string {
    const filestoreId = this.path[0].id;
    return `REMOTE_FILE_${idToString(filestoreId).elseThrow()}_${this.logicPath}`;
  }
}

/**
 * Returns `candidate` as a {@link Filestore} when it is a writable S3 filestore -- the only
 * filestores whose contents RSpace can create/move/delete -- otherwise null. Used to gate the
 * S3-only write actions.
 */
export function asWritableS3Filestore(candidate: GalleryFile | undefined): Filestore | null {
  return candidate instanceof Filestore &&
    candidate.filesystemType === "S3" &&
    candidate.id !== null &&
    candidate.canWrite
    ? candidate
    : null;
}

export type GalleryListing =
  | { tag: "empty"; reason: string; refreshing: boolean }
  | {
      tag: "list";
      totalHits: number;
      list: ReadonlyArray<GalleryFile>;
      loadMore: Optional<() => Promise<void>>;
      loadPrevious: Optional<() => Promise<void>>;
      firstItemIndex: number;
      refreshing: boolean;
    };

/**
 * Hook that gets a listing of Gallery files, for displaying in the UI.
 */
export function useGalleryListing({
  listingOf,
  searchTerm,
  sortOrder,
  orderBy,
  foldersOnly,
  withoutCreateMenu,
  pageContaining,
}: {
  /**
   * The location within the Gallery that this listing should show. A location
   * in the Gallery can be defined in one of two ways:
   *   - Either as a path down from the root of a section of the Gallery
   *   - Or as a specific folder
   */
  listingOf:
    | {
        tag: "section";
        section: GallerySection;
        path: ReadonlyArray<GalleryFile>;
      }
    | { tag: "folder"; folderId: number };

  /**
   * The contents of folders within the local sections of the Gallery can be
   * filtered based on a search term. Do note that this does not search the
   * entire Gallery nor the whole section, but rather just the current folder.
   * It is not available at all when `section` is "NetworkFiles" and the
   * listing is of remote files.
   */
  searchTerm: string;

  /**
   * When viewing a listing of a local section, the listing can be sorted.
   */
  sortOrder: "DESC" | "ASC";
  orderBy: "name" | "modificationDate";

  /**
   * When viewing a listing of a local section, the listing can be filtered to
   * only return folders. This is so that pagination works correctly within the
   * move dialog where only folders are shown.
   */
  foldersOnly?: boolean;

  /**
   * The listing is shown without the Create menu, as in a picker limited to one
   * section, so an empty Filestores section points to the Gallery's menu instead.
   */
  withoutCreateMenu?: boolean;

  /**
   * The id of a record whose page the listing should open on, such as the item
   * a Gallery link names. Each load of the first page sends it until a response
   * that carried it succeeds; after that, reloads start at the first page until
   * a different id is passed.
   */
  pageContaining?: number;
}): {
  galleryListing: FetchingData.Fetched<GalleryListing>;
  refreshListing: () => Promise<void>;
  path: FetchingData.Fetched<ReadonlyArray<GalleryFile>>;
  folderId: FetchingData.Fetched<Id>;
  selectedSection: FetchingData.Fetched<GallerySection>;
} {
  const { getToken } = useOauthToken();
  const { addAlert } = React.useContext(AlertContext);
  const { t } = useTranslation(["gallery", "common"]);

  const parseGalleryFileFromFolderApiResponse = (
    obj: object,
    path: ReadonlyArray<GalleryFile>,
  ): Result<LocalGalleryFile> => {
    try {
      const id = Parsers.getValueWithKey("id")(obj).flatMap(Parsers.isNumber).elseThrow();
      const globalId = Parsers.getValueWithKey("globalId")(obj).flatMap(Parsers.isString).elseThrow();
      const name = Parsers.getValueWithKey("name")(obj).flatMap(Parsers.isString).elseThrow();
      const creationDate = Parsers.getValueWithKey("created")(obj)
        .flatMap(Parsers.isString)
        .flatMap(Parsers.parseDate)
        .elseThrow();
      const modificationDate = Parsers.getValueWithKey("lastModified")(obj)
        .flatMap(Parsers.isString)
        .flatMap(Parsers.parseDate)
        .elseThrow();
      const mediaType = Parsers.getValueWithKey("mediaType")(obj)
        .flatMap(Parsers.isString)
        .flatMap(parseGallerySection)
        .elseThrow();
      const isSystemFolder = Parsers.getValueWithKey("systemFolder")(obj).flatMap(Parsers.isBoolean).elseThrow();
      const isSharedFolder = Parsers.getValueWithKey("sharedFolder")(obj).flatMap(Parsers.isBoolean).elseThrow();

      return Result.Ok(
        new LocalGalleryFile({
          id,
          globalId,
          name,
          extension: null,
          creationDate,
          modificationDate,
          description: Description.Missing(),
          type: "Folder",
          isSystemFolder,
          isSharedFolder,
          ownerId: null,
          ownerName: t("unknownOwner"),
          ownerUsername: null,
          path,
          gallerySection: mediaType,
          size: 0,
          version: 1,
          thumbnailId: null,
          originalImageId: null,
          metadata: {},
          token: "",
        }),
      );
    } catch (e) {
      return Result.Error([e instanceof Error ? e : new Error(t("common:apiErrors.unknown"))]);
    }
  };
  const [loading, setLoading] = React.useState(true);
  const [errorState, setErrorState] = React.useState(false);
  const [refreshing, setRefreshing] = React.useState(false);
  const [galleryListing, setGalleryListing] = React.useState<ReadonlyArray<GalleryFile>>([]);
  const [api] = React.useState(() =>
    getToken().then((token) =>
      axios.create({
        baseURL: "/api/v1",
        headers: {
          Authorization: `Bearer ${token}`,
        },
      }),
    ),
  );

  /*
   * If the listing is of a section, then the path to the folder and the
   * gallery section are known directly. If the listing is of a particular
   * folder, then the path to the folder and the section need to be fetched.
   */
  const [directFolderPath, setDirectFolderPath] = React.useState<FetchingData.Fetched<ReadonlyArray<GalleryFile>>>({
    tag: "loading" as const,
  });
  const [directSection, setDirectSection] = React.useState<FetchingData.Fetched<GallerySection>>({
    tag: "loading" as const,
  });
  React.useEffect(() => {
    if (listingOf.tag === "folder") {
      void (async () => {
        try {
          const client = await api;
          const response = await client.get<unknown>(`folders/${listingOf.folderId}?includePathToRootFolder=true`);
          const data = Parsers.isObject(response.data).flatMap(Parsers.isNotNull);
          setDirectSection(
            data
              .flatMap(Parsers.getValueWithKey("mediaType"))
              .flatMap(Parsers.isString)
              .flatMap(parseGallerySection)
              .map((value) => ({ tag: "success" as const, value }))
              .elseThrow(),
          );

          const path = data
            .flatMap(Parsers.getValueWithKey("pathToRootFolder"))
            .flatMap(Parsers.isArray)
            .map((array) => array.toReversed())
            .elseThrow();

          if (path.length === 1) {
            // the folder we fetched is the gallery section root
            setDirectFolderPath({ tag: "success", value: [] });
            return;
          }

          /*
           * We drop the last two "folders" as the penultimate folder is the
           * gallery section and the last folder is the gallery itself.
           */
          const [, , ...pathToRootFolder] = path;
          const parents = pathToRootFolder.reduce(
            (p: ReadonlyArray<GalleryFile>, obj: unknown) => [
              // biome-ignore lint/performance/noAccumulatingSpread: initial biome migration
              ...p,
              Parsers.isObject(obj)
                .flatMap(Parsers.isNotNull)
                .flatMap((folderObj) => parseGalleryFileFromFolderApiResponse(folderObj, p))
                .elseThrow(),
            ],
            [],
          );
          /*
           * this code does not work when the folderId is that of the
           * root of the gallery section. This can happen when the user
           * goes to /gallery/item/<id>, where <id> is the id of a file
           * at the root of the gallery section, but in principle could
           * happen at any time when we link to the root of the section.
           *
           * When that happens, `pathToRootFolder` will only contain one
           * element
           */
          setDirectFolderPath({
            tag: "success",
            value: [
              ...parents,
              data
                .flatMap(Parsers.isObject)
                .flatMap(Parsers.isNotNull)
                .flatMap((folderObj) => parseGalleryFileFromFolderApiResponse(folderObj, parents))
                .elseThrow(),
            ],
          });
        } catch (e) {
          setLoading(false);
          setErrorState(true);
          console.error(e);
          if (!(e instanceof Error)) {
            setDirectFolderPath({ tag: "error", error: t("errors.unknownError") });
            setDirectSection({ tag: "error", error: t("errors.unknownError") });
            return;
          }
          setDirectFolderPath({ tag: "error", error: e.message });
          setDirectSection({ tag: "error", error: e.message });
        }
      })();
    }
  }, [listingOf, api]);
  const section = listingOf.tag === "section" ? { tag: "success" as const, value: listingOf.section } : directSection;
  const path = listingOf.tag === "section" ? { tag: "success" as const, value: listingOf.path } : directFolderPath;

  const [page, setPage] = React.useState(0);
  const [firstPage, setFirstPage] = React.useState(0);
  const [pageSize, setPageSize] = React.useState(0);
  const [jumpedTo, setJumpedTo] = React.useState<number>();
  const [reloadCount, setReloadCount] = React.useState(0);
  const [refreshRequest, setRefreshRequest] = React.useState(0);
  const [handledRefreshRequest, setHandledRefreshRequest] = React.useState(0);
  const unusedJump = foldersOnly || jumpedTo === pageContaining ? undefined : pageContaining;
  /*
   * The next page asked for. Nothing beyond the first page is fetched while
   * the listing (re)loads: starting a reload drops any page still on its way,
   * and a request made around the reload waits for the new first page, then
   * goes ahead only if the new listing has that page.
   */
  const [requestedPage, setRequestedPage] = React.useState<number | null>(null);
  const [totalPages, setTotalPages] = React.useState<number>(0);
  const [totalHits, setTotalHits] = React.useState<number>(0);
  const [parentId, setParentId] = React.useState<Result<Id>>(Result.Error([new Error("Parent Id is not yet known")]));
  const selection = useGallerySelection();
  const { login } = useFilestoreLogin();

  function emptyReason(): string {
    if (errorState) return t("listing.empty.errorLoadingFiles");
    return Result.lift2<ReadonlyArray<GalleryFile>, GallerySection, string>((p, s) => {
      if (p.length > 0) {
        const folderName = p[p.length - 1].name;
        if (searchTerm !== "") return t("listing.empty.folderSearch", { folderName, searchTerm });
        return t("listing.empty.folder", { folderName });
      }
      if (s === "NetworkFiles")
        return t(withoutCreateMenu ? "listing.empty.addFilestoreInGallery" : "listing.empty.addFilestore");
      if (searchTerm !== "")
        return t("listing.empty.sectionSearch", { section: gallerySectionCollectiveNoun[s], searchTerm });
      return t("listing.empty.section", { section: gallerySectionCollectiveNoun[s] });
    })(FetchingData.getSuccessValue(path), FetchingData.getSuccessValue(section)).orElse(t("listing.empty.loading"));
  }

  function clearAndSetGalleryListing(list: ReadonlyArray<GalleryFile>) {
    galleryListing.forEach((file) => {
      file.deconstructor();
    });
    setGalleryListing(list);
  }

  function parseMetadata(obj: object): Record<string, string> {
    const metadata = {} as Record<string, string>;
    Parsers.getValueWithKey("chemString")(obj).do((chemString) => {
      Parsers.isString(chemString).do((str) => {
        metadata.chemString = str;
      });
    });
    Parsers.getValueWithKey("dmpLink")(obj).do((dmpLink) => {
      Parsers.isString(dmpLink).do((str) => {
        metadata.dmpLink = str;
      });
    });
    Parsers.getValueWithKey("dmpSource")(obj).do((dmpSource) => {
      Parsers.isString(dmpSource).do((str) => {
        metadata.dmpSource = str;
      });
    });
    Parsers.getValueWithKey("doiLink")(obj).do((doiLink) => {
      Parsers.isString(doiLink).do((str) => {
        metadata.doiLink = str;
      });
    });
    return metadata;
  }

  function parseGalleryFiles(data: unknown, token: string, p: ReadonlyArray<GalleryFile>) {
    return Parsers.objectPath(["data", "items", "results"], data)
      .flatMap(Parsers.isArray)
      .map((array) => {
        return Result.all(
          ...array.map((m) =>
            Parsers.isObject(m)
              .flatMap(Parsers.isNotNull)
              .flatMap((obj) => {
                try {
                  const id = Parsers.getValueWithKey("id")(obj).flatMap(Parsers.isNumber).elseThrow();

                  const globalId = Parsers.getValueWithKey("oid")(obj)
                    .flatMap(Parsers.isObject)
                    .flatMap(Parsers.isNotNull)
                    .flatMap(Parsers.getValueWithKey("idString"))
                    .flatMap(Parsers.isString)
                    .elseThrow();

                  const name = Parsers.getValueWithKey("name")(obj).flatMap(Parsers.isString).elseThrow();

                  const ownerId = Parsers.getValueWithKey("ownerId")(obj).flatMap(Parsers.isNumber).orElse(null);

                  const ownerName = Parsers.getValueWithKey("ownerFullName")(obj)
                    .flatMap(Parsers.isString)
                    .orElse(t("unknownOwner"));

                  const ownerUsername = Parsers.getValueWithKey("ownerUsername")(obj)
                    .flatMap(Parsers.isString)
                    .orElse(null);

                  const description = Parsers.getValueWithKey("description")(obj)
                    .flatMap(Parsers.isString)
                    .map((d) => {
                      if (d === "") return Description.Empty();
                      return Description.Present(d);
                    })
                    .orElseTry(() =>
                      Parsers.getValueWithKey("description")(obj)
                        .flatMap(Parsers.isNull)
                        .map(() => Description.Empty()),
                    )
                    .orElse(Description.Missing());

                  const creationDate = Parsers.getValueWithKey("creationDate")(obj)
                    .flatMap(Parsers.isNumber)
                    .flatMap(Parsers.parseDate)
                    .elseThrow();

                  const modificationDate = Parsers.getValueWithKey("modificationDate")(obj)
                    .flatMap(Parsers.isNumber)
                    .flatMap(Parsers.parseDate)
                    .elseThrow();

                  const type = Parsers.getValueWithKey("type")(obj).flatMap(Parsers.isString).elseThrow();

                  const isSystemFolder = Parsers.getValueWithKey("systemFolder")(obj)
                    .flatMap(Parsers.isBoolean)
                    .orElse(false);

                  const isSharedFolder = Parsers.getValueWithKey("sharedFolder")(obj)
                    .flatMap(Parsers.isBoolean)
                    .orElse(false);

                  const extension = Parsers.getValueWithKey("extension")(obj)
                    .flatMap((e) => Parsers.isString(e).orElseTry(() => Parsers.isNull(e)))
                    .elseThrow();

                  const thumbnailId = Parsers.getValueWithKey("thumbnailId")(obj)
                    .flatMap((t) => Parsers.isNumber(t).orElseTry(() => Parsers.isNull(t)))
                    .elseThrow();

                  const size = Parsers.getValueWithKey("size")(obj).flatMap(Parsers.isNumber).elseThrow();

                  const version = Parsers.getValueWithKey("version")(obj).flatMap(Parsers.isNumber).elseThrow();

                  const originalImageId = Parsers.objectPath(["originalImageOid", "idString"], obj)
                    .flatMap(Parsers.isString)
                    .orElse(null);

                  return Result.Ok<GalleryFile>(
                    new LocalGalleryFile({
                      id,
                      globalId,
                      name,
                      extension,
                      creationDate,
                      modificationDate,
                      description,
                      type,
                      isSystemFolder,
                      isSharedFolder,
                      ownerId,
                      ownerName,
                      ownerUsername,
                      path: p,
                      gallerySection: FetchingData.getSuccessValue(section).elseThrow(),
                      size,
                      version,
                      thumbnailId,
                      originalImageId,
                      metadata: parseMetadata(obj),
                      token,
                    }),
                  );
                } catch (e) {
                  return Result.Error<GalleryFile>([e instanceof Error ? e : new Error(t("errors.unknownError"))]);
                }
              }),
          ),
        ).orElseGet<ReadonlyArray<GalleryFile>>((errors) => {
          addAlert(
            mkAlert({
              variant: "error",
              title: t("listing.alerts.processFailed"),
              message: t("errors.tryRefreshing"),
            }),
          );
          errors.forEach((e) => {
            console.error(e);
          });
          return [];
        });
      })
      .orElseGet(() => {
        Parsers.isObject(data)
          .flatMap(Parsers.isNotNull)
          .flatMap(Parsers.getValueWithKey("exceptionMessage"))
          .flatMap(Parsers.isString)
          .do((exceptionMessage) => {
            addAlert(
              mkAlert({
                variant: "error",
                title: t("listing.alerts.retrieveGalleryFilesFailed"),
                message: exceptionMessage,
              }),
            );
          });
        return [];
      });
  }

  async function getFilestores(isSuperseded = () => false): Promise<void> {
    selection.clear();
    clearAndSetGalleryListing([]);
    setLoading(true);
    try {
      const client = await api;
      const { data } = await client.get<unknown>("gallery/filestores");
      if (isSuperseded()) return;
      Parsers.isArray(data)
        .flatMap((array) =>
          Result.all(
            ...array.map((mixed) =>
              Parsers.isObject(mixed)
                .flatMap(Parsers.isNotNull)
                .flatMap((obj) => {
                  try {
                    const id = Parsers.getValueWithKey("id")(obj).flatMap(Parsers.isNumber).elseThrow();

                    const name = Parsers.getValueWithKey("name")(obj).flatMap(Parsers.isString).elseThrow();

                    const filesystem = Parsers.getValueWithKey("fileSystem")(obj)
                      .flatMap(Parsers.isObject)
                      .flatMap(Parsers.isNotNull)
                      .elseThrow();

                    const filesystemId = Parsers.getValueWithKey("id")(filesystem)
                      .flatMap(Parsers.isNumber)
                      .elseThrow();

                    const filesystemName = Parsers.getValueWithKey("name")(filesystem)
                      .flatMap(Parsers.isString)
                      .elseThrow();

                    const filesystemType = Parsers.getValueWithKey("clientType")(filesystem)
                      .flatMap(Parsers.isString)
                      .elseThrow();

                    // userPermissions may be absent (older backend, or non-NONE auth) —
                    // default canWrite to true so the UI stays permissive, matching useS3Filestores.
                    const canWrite = Parsers.getValueWithKey("userPermissions")(obj)
                      .flatMap(Parsers.isObject)
                      .flatMap(Parsers.isNotNull)
                      .flatMap(Parsers.getValueWithKey("canWrite"))
                      .flatMap(Parsers.isBoolean)
                      .orElse(true);

                    return Result.Ok<GalleryFile>(
                      new Filestore({
                        id,
                        name,
                        filesystemId,
                        filesystemName,
                        filesystemType,
                        canWrite,
                        ownerName: t("unknownOwner"),
                      }),
                    );
                  } catch (e) {
                    return Result.Error<GalleryFile>([e instanceof Error ? e : new Error(t("errors.unknownError"))]);
                  }
                }),
            ),
          ),
        )
        .do(clearAndSetGalleryListing);

      setParentId(Result.Error([new Error("Remote filesystems don't have parent ids")]));

      Parsers.isArray(data)
        .map((filestores) => filestores.length)
        .do(setTotalHits);

      setTotalPages(1);
    } catch (e) {
      if (isSuperseded()) return;
      setErrorState(true);
      addAlert(
        mkAlert({
          variant: "error",
          title: t("listing.alerts.retrieveFilestoresFailed"),
          message: t("errors.tryRefreshing"),
        }),
      );
      console.error(e);
    } finally {
      if (!isSuperseded()) setLoading(false);
    }
  }

  async function getRemoteFiles(
    pa: ReadonlyArray<GalleryFile>,
    { isRefresh = false, isSuperseded = () => false }: { isRefresh?: boolean; isSuperseded?: () => boolean } = {},
  ): Promise<void> {
    // On a refresh we keep the current listing and selection visible and use the soft `refreshing`
    // flag, matching the local-files refresh. A fresh navigation blanks the grid and shows loading.
    if (isRefresh) {
      setRefreshing(true);
    } else {
      selection.clear();
      clearAndSetGalleryListing([]);
      setLoading(true);
    }
    const filestore = Result.fromNullable(
      pa.at(0),
      new Error("Remote files path should never be empty. Where is the filestore?"),
    )
      .flatMap<Filestore>((p) =>
        p instanceof Filestore ? Result.Ok(p) : Result.Error([new Error("First part of path isn't a filestore")]),
      )
      .elseThrow();

    try {
      const token = await getToken();
      const client = await api;
      const { data } = await client.get<unknown>(
        `gallery/filestores/${idToString(filestore.id).elseThrow()}/browse?remotePath=${encodeURIComponent(
          Optional.fromNullable(pa.at(-1))
            .map((file) => file.pathAsString())
            .orElse("/"),
        )}`,
      );
      if (isSuperseded()) return;
      Parsers.isObject(data)
        .flatMap(Parsers.isNotNull)
        .flatMap(Parsers.getValueWithKey("content"))
        .flatMap(Parsers.isArray)
        .flatMap((array) =>
          Result.all(
            ...array.map((mixed) =>
              Parsers.isObject(mixed)
                .flatMap(Parsers.isNotNull)
                .flatMap((obj) => {
                  try {
                    const nfsId = Parsers.getValueWithKey("nfsId")(obj).flatMap(Parsers.isNumber).orElse(null);

                    const name = Parsers.getValueWithKey("name")(obj).flatMap(Parsers.isString).elseThrow();

                    const folder = Parsers.getValueWithKey("folder")(obj).flatMap(Parsers.isBoolean).elseThrow();

                    const fileSize = Parsers.getValueWithKey("fileSize")(obj).flatMap(Parsers.isNumber).elseThrow();

                    const modificationDate = Parsers.getValueWithKey("modificationDate")(obj)
                      .flatMap(Parsers.isString)
                      .flatMap(Parsers.parseDate)
                      .orElse(undefined);

                    const logicPath = Parsers.getValueWithKey("logicPath")(obj).flatMap(Parsers.isString).elseThrow();

                    return Result.Ok<GalleryFile>(
                      new RemoteFile({
                        nfsId,
                        name,
                        folder,
                        fileSize,
                        modificationDate,
                        path: pa,
                        logicPath,
                        token,
                        ownerName: t("unknownOwner"),
                      }),
                    );
                  } catch (e) {
                    return Result.Error<GalleryFile>([e instanceof Error ? e : new Error(t("errors.unknownError"))]);
                  }
                }),
            ),
          ),
        )
        .do(clearAndSetGalleryListing);

      setParentId(Result.Error([new Error("Remote filesystems don't have parent ids")]));

      Parsers.isObject(data)
        .flatMap(Parsers.isNotNull)
        .flatMap(Parsers.getValueWithKey("content"))
        .flatMap(Parsers.isArray)
        .map((filestores) => filestores.length)
        .do(setTotalHits);

      setTotalPages(1);
    } catch (e) {
      if (isSuperseded()) return;
      console.error(e);
      if (
        Parsers.objectPath(["response", "status"], e)
          .flatMap(Parsers.isNumber)
          .flatMap((status) => (status === 403 ? Result.Ok(null) : Result.Error([new Error("Not a 403")])))
          .flatMap(() =>
            Parsers.objectPath(["response", "data", "message"], e)
              .flatMap(Parsers.isString)
              .flatMap((message) =>
                /Call '\/login' endpoint first?/.test(message)
                  ? Result.Ok(true)
                  : Result.Error([new Error("Not a login error")]),
              ),
          )
          .orElse(false)
      ) {
        const loggedIn = await login({
          filesystemName: filestore.filesystemName,
          filesystemId: filestore.filesystemId,
        });
        if (isSuperseded()) return;
        if (loggedIn) {
          await getRemoteFiles(pa, { isRefresh, isSuperseded });
        } else {
          setErrorState(true);
        }
      } else {
        if (e instanceof Error) {
          addAlert(
            mkAlert({
              variant: "error",
              title: t("listing.alerts.retrieveRemoteFilesFailed"),
              message: getErrorMessage(e, e.message),
            }),
          );
          // On a refresh, keep the current listing visible (the user already saw it) rather than
          // replacing it with an error view, and don't reject — the alert is enough, and the caller
          // fires this as `void refreshListing()` so a throw would surface as an unhandled rejection.
          if (!isRefresh) {
            setErrorState(true);
            throw e;
          }
        } else if (!isRefresh) {
          throw new Error("Unexpected error");
        }
      }
    } finally {
      if (isRefresh) {
        setRefreshing(false);
      } else if (!isSuperseded()) {
        setLoading(false);
      }
    }
  }

  /*
   * A listing of a specific folder at the root of a section has an empty path,
   * so the folder's own id is needed; "0" would list the user's own section root.
   */
  function listingFolderId(p: ReadonlyArray<GalleryFile>): string {
    if (p.length > 0) return idToString(p[p.length - 1].id).elseThrow();
    return listingOf.tag === "folder" ? `${listingOf.folderId}` : "0";
  }

  function listingParams(p: ReadonlyArray<GalleryFile>, s: GallerySection, pageNumber: number): URLSearchParams {
    return new URLSearchParams({
      mediatype: s,
      currentFolderId: listingFolderId(p),
      name: searchTerm,
      pageNumber: `${pageNumber}`,
      sortOrder,
      orderBy,
      foldersOnly: foldersOnly ? "true" : "false",
    });
  }

  function throwListingError(data: unknown) {
    Parsers.objectPath(["exceptionMessage"], data)
      .flatMap(Parsers.isString)
      .do((message) => {
        throw new Error(message);
      });
  }

  async function getGalleryFiles(
    p: ReadonlyArray<GalleryFile>,
    s: GallerySection,
    isSuperseded: () => boolean,
  ): Promise<void> {
    setErrorState(false);
    setRequestedPage(null);
    if (s === "NetworkFiles" && p.length === 0) {
      return getFilestores(isSuperseded);
    }
    if (s === "NetworkFiles") {
      return getRemoteFiles(p, { isSuperseded });
    }
    selection.clear();
    clearAndSetGalleryListing([]);
    setLoading(true);
    try {
      const token = await getToken();

      const params = listingParams(p, s, 0);
      if (unusedJump !== undefined) params.set("pageContaining", `${unusedJump}`);
      const { data } = await axios.get<unknown>(`/gallery/getUploadedFiles`, { params });
      if (isSuperseded()) return;

      throwListingError(data);
      const files = parseGalleryFiles(data, token, p);
      const returnedPage = Parsers.objectPath(["data", "items", "pageNumber"], data)
        .flatMap(Parsers.isNumber)
        .orElse(0);
      setPage(returnedPage);
      setFirstPage(returnedPage);
      setPageSize(Parsers.objectPath(["data", "items", "hitsPerPage"], data).flatMap(Parsers.isNumber).orElse(0));
      if (unusedJump !== undefined) setJumpedTo(unusedJump);

      setParentId(
        Parsers.isObject(data)
          .flatMap(Parsers.isNotNull)
          .flatMap(Parsers.getValueWithKey("data"))
          .flatMap(Parsers.isObject)
          .flatMap(Parsers.isNotNull)
          .flatMap(Parsers.getValueWithKey("parentId"))
          .flatMap(Parsers.isNumber),
      );

      setTotalPages(Parsers.objectPath(["data", "items", "totalPages"], data).flatMap(Parsers.isNumber).orElse(1));

      setTotalHits(Parsers.objectPath(["data", "items", "totalHits"], data).flatMap(Parsers.isNumber).orElse(1));

      clearAndSetGalleryListing(files);
    } catch (e) {
      if (isSuperseded()) return;
      console.error(e);
      setErrorState(true);
      if (e instanceof Error) {
        addAlert(
          mkAlert({
            variant: "error",
            title: t("listing.alerts.retrieveGalleryFilesFailed"),
            message: e.message,
          }),
        );
      }
    } finally {
      if (!isSuperseded()) setLoading(false);
    }
  }

  /*
   * Load more and Show earlier items only ask for a page next to the ones
   * shown; the effect below fetches it, so asking again for a page on its way
   * changes nothing. A request is cleared once its page is added, when it
   * fails, so the button can ask again, and when the settled listing no longer
   * has that page next to it, so no later refresh can fetch it unasked. It
   * waits while the listing loads or refreshes: a refresh cancels a page on its
   * way and the request is retried once the refreshed bounds have settled. The
   * effect follows whether the page is in range rather than the page count, so
   * a refresh that changes the count does not restart a page already on its
   * way.
   */
  function loadMore(): Promise<void> {
    setRequestedPage(page + 1);
    return Promise.resolve();
  }

  function loadPrevious(): Promise<void> {
    setRequestedPage(firstPage - 1);
    return Promise.resolve();
  }

  const requestedPageInRange = requestedPage !== null && requestedPage >= 0 && requestedPage < totalPages;
  React.useEffect(() => {
    if (loading || refreshing || requestedPage === null) return;
    const prepending = requestedPage === firstPage - 1;
    if (!requestedPageInRange || (!prepending && requestedPage !== page + 1)) {
      setRequestedPage(null);
      return;
    }
    let superseded = false;
    void (async () => {
      try {
        const token = await getToken();
        const s = FetchingData.getSuccessValue(section).elseThrow();
        const p = FetchingData.getSuccessValue(path).elseThrow();
        const { data } = await axios.get<unknown>(`/gallery/getUploadedFiles`, {
          params: listingParams(p, s, requestedPage),
        });
        if (superseded) return;
        throwListingError(data);
        const files = parseGalleryFiles(data, token, p);
        if (prepending) {
          setGalleryListing((listing) => [...files, ...listing]);
          setFirstPage(requestedPage);
        } else {
          setGalleryListing((listing) => [...listing, ...files]);
          setPage(requestedPage);
        }
        setRequestedPage(null);
      } catch (e) {
        console.error(e);
        if (superseded) return;
        setRequestedPage(null);
        if (e instanceof Error) {
          addAlert(
            mkAlert({
              variant: "error",
              title: t("listing.alerts.retrieveGalleryFilesFailed"),
              message: e.message,
            }),
          );
        }
      }
    })();
    return () => {
      superseded = true;
    };
  }, [requestedPage, firstPage, page, loading, refreshing, requestedPageInRange]);

  React.useEffect(() => {
    let superseded = false;
    setRefreshing(false);
    setHandledRefreshRequest(refreshRequest);
    Result.lift2<ReadonlyArray<GalleryFile>, GallerySection, void>((p, s) => {
      setPage(0);
      setFirstPage(0);
      setTotalPages(0);
      void getGalleryFiles(p, s, () => superseded);
    })(FetchingData.getSuccessValue(path), FetchingData.getSuccessValue(section));
    return () => {
      superseded = true;
    };
  }, [searchTerm, sortOrder, orderBy, listingOf, directFolderPath, reloadCount]);

  /*
   * A refresh re-fetches the pages shown, firstPage..page, as they are when it
   * runs rather than when it was asked for: refreshListing only records the
   * request, so an action that finishes after a sort, a search or another page
   * refreshes the listing as it is then. A reload, or a newer request, cancels
   * a refresh on its way through the cleanup. The handled request is read but
   * is not a dependency, so marking it does not cancel the refresh just
   * started. A request made while the listing loads waits and then runs once,
   * since the action behind it may have finished after the load's response.
   */
  React.useEffect(() => {
    if (loading || refreshRequest === handledRefreshRequest) return;
    setHandledRefreshRequest(refreshRequest);
    if (FetchingData.getSuccessValue(section).orElse(null) === GALLERY_SECTION.NETWORKFILES) return;

    let superseded = false;
    setRefreshing(true);
    void (async () => {
      try {
        const pa = FetchingData.getSuccessValue(path).elseThrow();
        const s = FetchingData.getSuccessValue(section).elseThrow();
        const token = await getToken();
        if (superseded) return;
        const responses = await Promise.all(
          Array.from({ length: page - firstPage + 1 }, (_, index) =>
            axios.get<unknown>(`/gallery/getUploadedFiles`, {
              params: listingParams(pa, s, firstPage + index),
            }),
          ),
        );
        if (superseded) return;

        for (const { data } of responses) throwListingError(data);
        const pages = responses.map(({ data }) => parseGalleryFiles(data, token, pa));

        /*
         * An edit can move the selected linked item out of the pages shown, as
         * renaming it does under the default newest-first sort. Its page is
         * then fetched by ID, as on opening the link, so it stays in view.
         */
        const linkedId = foldersOnly || searchTerm !== "" ? undefined : pageContaining;
        if (
          linkedId !== undefined &&
          selection.asSet().some(({ id }) => id === linkedId) &&
          !pages.some((files) => files.some(({ id }) => id === linkedId))
        ) {
          const params = listingParams(pa, s, 0);
          params.set("pageContaining", `${linkedId}`);
          const { data } = await axios.get<unknown>(`/gallery/getUploadedFiles`, { params });
          if (superseded) return;
          throwListingError(data);
          const files = parseGalleryFiles(data, token, pa);
          const linked = files.find(({ id }) => id === linkedId);
          if (linked) {
            const linkedPage = Parsers.objectPath(["data", "items", "pageNumber"], data)
              .flatMap(Parsers.isNumber)
              .orElse(0);
            clearAndSetGalleryListing(files);
            setFirstPage(linkedPage);
            setPage(linkedPage);
            Parsers.objectPath(["data", "items", "totalPages"], data).flatMap(Parsers.isNumber).do(setTotalPages);
            Parsers.objectPath(["data", "items", "totalHits"], data).flatMap(Parsers.isNumber).do(setTotalHits);
            selection.clear();
            selection.append(linked);
            return;
          }
        }

        const firstResponse = responses[0].data;
        const newTotalPages = Parsers.objectPath(["data", "items", "totalPages"], firstResponse)
          .flatMap(Parsers.isNumber)
          .orElse(1);
        if (firstPage > 0 && firstPage >= newTotalPages) {
          setReloadCount((n) => n + 1);
          return;
        }

        const lastPage = Math.max(firstPage, Math.min(page, newTotalPages - 1));
        const newFiles = pages.slice(0, lastPage - firstPage + 1).flat();
        clearAndSetGalleryListing(newFiles);
        setFirstPage(firstPage);
        setPage(lastPage);
        setTotalPages(newTotalPages);
        Parsers.objectPath(["data", "items", "totalHits"], firstResponse).flatMap(Parsers.isNumber).do(setTotalHits);

        /*
         * If some of the selected files are no longer included in the listing
         * then we clear the selection as it would be quite confusing to allow
         * the user to operate on files they can no longer see. An obvious
         * example is that the user has just performed a delete action but other
         * such scenarios include when duplicating the last file in a page; the
         * selected one will become the first file of the next page that the user
         * needs to load by tapping the "Load More" button.
         *
         * This has the downside of losing the selection when the user is using
         * tree view as if the selected file is within another folder then this
         * logic will not find the whole selection in the root listing and
         * clear the selection.
         */
        const newFilesIds = new Set(newFiles.map(({ id }) => id));
        if (selection.asSet().some((f) => !newFilesIds.has(f.id))) selection.clear();
      } catch (e) {
        if (superseded || !(e instanceof Error)) return;
        /*
         * This error is thrown when the user tries to open a folder that has
         * just been deleted. We don't want to show an alert for this as the
         * tree node will be removed as soon as the parent folder is done
         * refreshing itself. We could avoid this by only refreshing folders
         * once the parent is done refreshing, propagating the refresh
         * downwards, but that would make the refreshing of deep folder
         * hierarchies substantially slower.
         */
        if (/open a deleted folder/.test(e.message)) return;

        addAlert(
          mkAlert({
            variant: "error",
            title: t("listing.alerts.refreshFailed"),
            message: e.message,
          }),
        );
      } finally {
        if (!superseded) setRefreshing(false);
      }
    })();
    return () => {
      superseded = true;
      setRefreshing(false);
    };
  }, [refreshRequest, loading]);

  if (loading)
    return {
      galleryListing: { tag: "loading" },
      path,
      folderId: { tag: "loading" },
      refreshListing: () => Promise.resolve(),
      selectedSection: section,
    };

  return {
    galleryListing: {
      tag: "success",
      value:
        galleryListing.length > 0
          ? {
              tag: "list",
              list: galleryListing,
              totalHits,
              loadMore: page + 1 < totalPages ? Optional.present(loadMore) : Optional.empty(),
              loadPrevious: firstPage > 0 ? Optional.present(loadPrevious) : Optional.empty(),
              firstItemIndex: firstPage * pageSize,
              refreshing,
            }
          : { tag: "empty", reason: emptyReason(), refreshing },
    },
    path,
    folderId: parentId
      .map((value: Id) => ({ tag: "success" as const, value }))
      .orElseGet(([error]) => ({ tag: "error", error: error.message })),
    refreshListing: async () => {
      const pa = FetchingData.getSuccessValue(path).elseThrow();
      const s = FetchingData.getSuccessValue(section).elseThrow();
      if (s === GALLERY_SECTION.NETWORKFILES) {
        if (pa.length === 0) {
          return getFilestores();
        }
        // Browsing inside a filestore: re-fetch the current folder's contents so newly created
        // (or moved/deleted) items appear without the user navigating away and back.
        return getRemoteFiles(pa, { isRefresh: true });
      }
      if (unusedJump !== undefined) {
        setReloadCount((n) => n + 1);
        return;
      }
      setRefreshRequest((n) => n + 1);
    },
    selectedSection: section,
  };
}
