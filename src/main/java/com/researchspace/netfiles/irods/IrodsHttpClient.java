// Developed with funding from the Digital Research Alliance of Canada
package com.researchspace.netfiles.irods;

import com.researchspace.api.v1.model.ApiExternalStorageOperationInfo;
import com.researchspace.api.v1.model.ApiExternalStorageOperationResult;
import com.researchspace.model.field.LocalizedIOException;
import com.researchspace.model.field.LocalizedUnsupportedOperationException;
import com.researchspace.model.netfiles.NfsFileStore;
import com.researchspace.netfiles.NfsAbstractClient;
import com.researchspace.netfiles.NfsAuthException;
import com.researchspace.netfiles.NfsException;
import com.researchspace.netfiles.NfsFileDetails;
import com.researchspace.netfiles.NfsFileTreeNode;
import com.researchspace.netfiles.NfsFileTreeOrderType;
import com.researchspace.netfiles.NfsFolderDetails;
import com.researchspace.netfiles.NfsResourceDetails;
import com.researchspace.netfiles.NfsTarget;
import com.researchspace.netfiles.WritableNfsClient;
import com.researchspace.service.MessageSourceUtils;
import java.io.File;
import java.io.IOException;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;

/**
 * An iRODS file system reached through the zone's iRODS HTTP API server. Returns the same shapes as
 * {@link IRODSClient}, so the rest of RSpace cannot tell the two connectors apart.
 */
@Slf4j
public class IrodsHttpClient extends NfsAbstractClient implements WritableNfsClient {

  private static final long serialVersionUID = 6043215337401987021L;

  private static final String PLUS_IN_PATH = "netFileStores.irods.httpApi.plusInPath";
  private static final String FILE_NOT_FOUND = "netFileStores.irods.httpApi.fileNotFound";
  private static final String FOLDER_NOT_FOUND = "netFileStores.irods.httpApi.folderNotFound";
  private static final String AUTH_FAILED = "netFileStores.irods.httpApi.authFailed";
  private static final String NOT_FOUND = "netFileStores.irods.httpApi.notFound";

  // RSpace runs as one application server, so this process sees every move
  private static final Set<String> MOVES_IN_FLIGHT = ConcurrentHashMap.newKeySet();

  private final String homeDirectory;

  // the api holds the password and the token: a client restored from a session has neither
  private final transient IrodsHttpApi api;
  private final transient MessageSourceUtils messages;

  public IrodsHttpClient(
      String username, String homeDirectory, IrodsHttpApi api, MessageSourceUtils messages) {
    super(username);
    this.homeDirectory = homeDirectory;
    this.api = api;
    this.messages = messages;
  }

  /**
   * The path as this connector sends it: the home rule Jargon applies, one slash for a run, no
   * trailing slash. The same expression as {@code NfsFactory.spellingsOfTheSameFile}, so a lookup
   * and a download resolve a path alike.
   */
  static String absolutePath(String path, String homeDirectory) {
    String absolute =
        StringUtils.removeEnd(
            JargonFacade.absoluteIrodsPath(path, homeDirectory).replaceAll("/+", "/"), "/");
    // the zone root keeps its slash
    return absolute.isEmpty() ? "/" : absolute;
  }

  // version 0.7.0 of the HTTP API reads a + in any parameter as a space, so it would reach another
  // item or none
  private String resolve(String path) throws LocalizedIOException {
    String absolute = absolutePath(path, homeDirectory);
    refusePlus(absolute);
    return absolute;
  }

  private static void refusePlus(String absolutePath) throws LocalizedIOException {
    if (absolutePath.contains("+")) {
      throw new LocalizedIOException(PLUS_IN_PATH);
    }
  }

  @Override
  public boolean isUserLoggedIn() {
    return api != null;
  }

  @Override
  public void tryConnectAndReadTarget(String target) throws NfsException {
    try {
      api.login();
      String path = resolve(target);
      if (!api.isCollection(path) && !hasVisibleItems(path)) {
        throw new NfsException(
            "The iRODS HTTP API target is not a readable folder",
            new LocalizedIOException("netFileStores.irods.httpApi.targetNotReadable"));
      }
    } catch (NfsException e) {
      throw e;
    } catch (IOException e) {
      throw new NfsException("Error connecting to the iRODS HTTP API", e);
    }
  }

  private boolean hasVisibleItems(String path) throws IOException {
    return !api.subCollections(path).isEmpty() || !api.dataObjects(path).isEmpty();
  }

  @Override
  public NfsFileTreeNode createFileTree(
      String target, String nfsOrder, NfsFileStore selectedUserFolder) throws IOException {
    if (target == null || target.isEmpty()) {
      target = homeDirectory;
    } else if (!target.startsWith("/")) {
      target = "/" + target;
    }
    String path = resolve(target);
    List<IrodsHttpApi.Collection> folders = api.subCollections(path);
    List<IrodsHttpApi.DataObject> files = api.dataObjects(path);
    // the HTTP API lists an unreadable folder as an empty one, so an empty listing is an error
    // unless the folder is there; a folder the user cannot stat, like the zone's home, may still
    // hold items they can see
    if (folders.isEmpty() && files.isEmpty() && !api.isCollection(path)) {
      throw new LocalizedIOException(FOLDER_NOT_FOUND);
    }
    NfsFileTreeNode rootNode = new NfsFileTreeNode();
    rootNode.setOrderType(NfsFileTreeOrderType.parseOrderTypeString(nfsOrder));
    rootNode.setNodePath(target);
    for (IrodsHttpApi.Collection collection : folders) {
      NfsFileTreeNode node = new NfsFileTreeNode();
      node.calculateLogicPath(collection.path(), selectedUserFolder);
      node.calculateFileName(StringUtils.substringAfterLast(collection.path(), "/"));
      node.setNodePath(collection.path());
      node.setIsFolder(true);
      setDetails(node, collection.id(), 0L, collection.modifiedAtMillis());
      rootNode.addNode(node);
    }
    for (IrodsHttpApi.DataObject object : files) {
      NfsFileTreeNode node = new NfsFileTreeNode();
      node.calculateLogicPath(object.path(), selectedUserFolder);
      node.calculateFileName(object.name());
      node.setNodePath(object.name());
      node.setIsFolder(false);
      setDetails(node, object.id(), object.size(), object.modifiedAtMillis());
      rootNode.addNode(node);
    }
    return rootNode;
  }

  private static void setDetails(NfsFileTreeNode node, long id, long size, long modifiedAtMillis) {
    // never null: ordering by date compares it
    node.setFileDate(String.valueOf(new Date(modifiedAtMillis)));
    node.setModificationDateMillis(modifiedAtMillis);
    node.setFileSizeBytes(size);
    node.setNfsId(id);
  }

  private Optional<IrodsHttpApi.DataObject> dataObject(NfsTarget target) throws IOException {
    return target.getNfsId() != null
        ? api.dataObjectById(target.getNfsId())
        : api.dataObjectByPath(resolve(target.getPath()));
  }

  private static NfsFileDetails fileDetails(IrodsHttpApi.DataObject object) {
    NfsFileDetails details = new NfsFileDetails(object.name());
    details.setFileSystemParentPath(object.collection());
    details.setFileSystemFullPath(object.path());
    details.setSize(object.size());
    details.setNfsId(object.id());
    return details;
  }

  @Override
  public NfsFileDetails queryForNfsFile(NfsTarget nfsTarget) {
    try {
      return dataObject(nfsTarget).map(IrodsHttpClient::fileDetails).orElse(null);
    } catch (IOException e) {
      log.warn(
          "Error querying the iRODS HTTP API for file {} with id {}",
          nfsTarget.getPath(),
          nfsTarget.getNfsId(),
          e);
      return null;
    }
  }

  @Override
  public NfsFileDetails queryNfsFileForDownload(NfsTarget nfsTarget) throws IOException {
    IrodsHttpApi.DataObject object =
        dataObject(nfsTarget).orElseThrow(() -> new LocalizedIOException(FILE_NOT_FOUND));
    refusePlus(object.path());
    NfsFileDetails details = fileDetails(object);
    details.setRemoteInputStream(api.read(object));
    return details;
  }

  @Override
  public NfsFolderDetails queryForNfsFolder(NfsTarget nfsTarget) throws IOException {
    IrodsHttpApi.Collection folder =
        (nfsTarget.getNfsId() != null
                ? api.collectionById(nfsTarget.getNfsId())
                : api.collectionByPath(resolve(nfsTarget.getPath())))
            .orElseThrow(() -> new LocalizedIOException(FOLDER_NOT_FOUND));
    refusePlus(folder.path());
    NfsFolderDetails details = new NfsFolderDetails(folder.path());
    details.setFileSystemFullPath(folder.path());
    details.setFileSystemParentPath(folder.parentPath());
    details.setNfsId(folder.id());
    for (IrodsHttpApi.Collection child : api.subCollections(folder.path())) {
      addChild(details, new NfsFolderDetails(child.path()), child.id(), child.path());
    }
    for (IrodsHttpApi.DataObject child : api.dataObjects(folder.path())) {
      NfsFileDetails file = new NfsFileDetails(child.name());
      file.setSize(child.size());
      addChild(details, file, child.id(), child.name());
    }
    return details;
  }

  private static void addChild(
      NfsFolderDetails folder, NfsResourceDetails child, long id, String fullPath) {
    child.setNfsId(id);
    child.setFileSystemFullPath(fullPath);
    child.setFileSystemParentPath(folder.getFileSystemFullPath());
    folder.getContent().add(child);
  }

  @Override
  public boolean isFolder(NfsTarget nfsTarget) throws IOException {
    return api.isCollection(resolve(nfsTarget.getPath()));
  }

  @Override
  public String uploadFile(File source, String destDirectoryPath) {
    throw new UnsupportedOperationException("iRODS single-file upload is not supported");
  }

  @Override
  public void deleteFile(String absolutePath) {
    throw new UnsupportedOperationException("iRODS delete is not supported");
  }

  @Override
  public String copyObject(
      String sourceAbsolutePath, WritableNfsClient destClient, String destAbsolutePath) {
    throw new UnsupportedOperationException("iRODS cross-filestore copy is not supported");
  }

  /**
   * Stores each file in turn as a partial file in the destination folder, checks its size (the HTTP
   * API can cut a slow upload and still mark it good), then renames it into place. iRODS refuses
   * the rename when the name exists, so a move never replaces a file, and a failed move removes
   * only its own partial file. Where the user would not own what they create (inheritance on and no
   * own), they could neither rename nor remove a partial file: there each file is written straight
   * to its name, as before, and nothing is ever removed.
   */
  @Override
  public ApiExternalStorageOperationResult uploadFilesToNfs(
      String absoluteDestinationPath, Map<Long, File> mapRecordIdToFile) {
    try {
      api.login();
    } catch (NfsAuthException e) {
      throw new LocalizedUnsupportedOperationException(AUTH_FAILED);
    } catch (LocalizedIOException e) {
      throw new LocalizedUnsupportedOperationException(e.resolve((code, args) -> code));
    } catch (IOException e) {
      throw new LocalizedUnsupportedOperationException(NOT_FOUND);
    }
    ApiExternalStorageOperationResult result = new ApiExternalStorageOperationResult();
    DestinationCheck check =
        new DestinationCheck(absolutePath(absoluteDestinationPath, homeDirectory));
    for (Map.Entry<Long, File> recordFile : mapRecordIdToFile.entrySet()) {
      result.add(
          upload(recordFile.getKey(), recordFile.getValue(), absoluteDestinationPath, check));
    }
    return result;
  }

  /** Whether the user owns what they create in the destination, asked once per request. */
  private final class DestinationCheck {
    private final String collection;
    private Boolean owns;
    private IOException failure;

    private DestinationCheck(String collection) {
      this.collection = collection;
    }

    boolean ownsWhatItCreates() throws IOException {
      if (owns == null && failure == null) {
        try {
          owns = api.ownsWhatItCreatesIn(collection);
        } catch (IOException e) {
          failure = e;
        }
      }
      if (failure != null) {
        throw failure;
      }
      return owns;
    }
  }

  private ApiExternalStorageOperationInfo upload(
      Long recordId, File file, String destination, DestinationCheck check) {
    String target = absolutePath(destination + "/" + file.getName(), homeDirectory);
    if (target.contains("+")) {
      return failed(recordId, file, "plusInUploadPath");
    }
    // clients are built per request, so two moves of one file (two tabs, two users) only meet here.
    // With a partial file the second would upload everything only to have its rename refused; where
    // files are written straight to their name, this is all that keeps two moves apart
    String move = api.serverKey() + "\n" + target;
    if (!MOVES_IN_FLIGHT.add(move)) {
      return failed(recordId, file, "moveInProgress");
    }
    try {
      return uploadToFreeTarget(recordId, file, target, check);
    } finally {
      MOVES_IN_FLIGHT.remove(move);
    }
  }

  private ApiExternalStorageOperationInfo uploadToFreeTarget(
      Long recordId, File file, String target, DestinationCheck check) {
    try {
      // an early refusal before any byte is sent; the rename is what keeps an existing file safe.
      // The stat honours groups but also answers "free" when it failed; the catalog misses objects
      // reached only through a group before iRODS 4.3.5. A move starts only when both say free.
      if (!api.isFreeForNewDataObject(target) || api.dataObjectByPath(target).isPresent()) {
        return failed(recordId, file, "alreadyExists");
      }
    } catch (IOException e) {
      log.warn("Could not check whether iRODS already has {}", target, e);
      return failed(recordId, file, "writeFailed");
    }
    boolean ownsWhatItCreates;
    try {
      ownsWhatItCreates = check.ownsWhatItCreates();
    } catch (IOException e) {
      log.warn("Could not check the permissions of the folder of {}", target, e);
      return failed(recordId, file, "writeFailed");
    }
    return ownsWhatItCreates
        ? writeThroughPartialFile(recordId, file, target)
        : writeDirectly(recordId, file, target);
  }

  // the user could neither rename nor remove a partial file here: the file goes straight to its
  // name, and nothing is removed, since without a confirmed id it could be another client's file
  private ApiExternalStorageOperationInfo writeDirectly(Long recordId, File file, String target) {
    IrodsHttpApi.DataObject stored;
    try {
      stored = api.write(file, target);
    } catch (IrodsHttpApi.IncompleteWriteException e) {
      log.warn("iRODS stored {} incompletely", target, e);
      return failed(recordId, file, "incompleteAtDestination", nameOf(target));
    } catch (IrodsHttpApi.UnconfirmedWriteException e) {
      // iRODS accepted at least one chunk but what it holds is unknown: the file may even be
      // complete
      log.warn("Could not confirm what iRODS stored at {}", target, e);
      return failed(recordId, file, "moveUnconfirmed", nameOf(target));
    } catch (IOException e) {
      log.warn("iRODS did not store {}", target, e);
      return failed(recordId, file, "writeFailed");
    }
    if (stored.size() != file.length()) {
      return failed(recordId, file, "incompleteAtDestination", nameOf(target));
    }
    return new ApiExternalStorageOperationInfo(recordId, stored.id(), file.getName(), true);
  }

  private ApiExternalStorageOperationInfo writeThroughPartialFile(
      Long recordId, File file, String target) {
    String partial = partialPath(target);
    IrodsHttpApi.DataObject stored;
    try {
      stored = api.write(file, partial);
    } catch (IrodsHttpApi.IncompleteWriteException e) {
      log.warn("iRODS stored {} incompletely", partial, e);
      return failed(recordId, file, "incompleteUpload", partial, e.id());
    } catch (IrodsHttpApi.PartlyWrittenException e) {
      log.warn("iRODS did not store all of {}", partial, e);
      return failed(recordId, file, "writeFailed", partial, e.id());
    } catch (IOException e) {
      log.warn("iRODS did not store {}", partial, e);
      return failed(recordId, file, "writeFailed", partial, null);
    }
    // write checks every chunk; this catches a local file that changed size during the upload
    if (stored.size() != file.length()) {
      return failed(recordId, file, "incompleteUpload", partial, stored.id());
    }
    try {
      api.rename(partial, target);
    } catch (IrodsHttpApi.NameTakenException e) {
      log.warn("iRODS refused to rename {} to {}, a name that is now taken", partial, target);
      return failed(recordId, file, "alreadyExists", partial, stored.id());
    } catch (IOException e) {
      // the answer can be lost although iRODS renamed: the lookup by id decides
      log.warn("iRODS did not confirm the rename of {} to {}", partial, target, e);
    }
    try {
      // the rename keeps the id; an answer of status 0 alone is no proof the file is at its name
      Optional<IrodsHttpApi.DataObject> moved = api.dataObjectById(stored.id());
      if (moved.isPresent() && moved.get().path().equals(target)) {
        if (moved.get().size() == file.length()) {
          return new ApiExternalStorageOperationInfo(recordId, stored.id(), file.getName(), true);
        }
        // cut after the size check; the destination name is never removed, so it is named instead
        log.warn("iRODS holds {} of {} bytes at {}", moved.get().size(), file.length(), target);
        return failed(recordId, file, "incompleteAtDestination", nameOf(target));
      }
    } catch (IOException e) {
      log.warn("Could not find {} again after renaming it to {}", partial, target, e);
      return failed(recordId, file, "moveUnconfirmed", partial, stored.id(), nameOf(target));
    }
    return failed(recordId, file, "writeFailed", partial, stored.id());
  }

  // nothing of the file's own name: the partial file must never be mistaken for a moved file
  private static String partialPath(String target) {
    return target.substring(0, target.lastIndexOf('/') + 1)
        + "rspace-move-"
        + UUID.randomUUID().toString().replace("-", "")
        + ".part";
  }

  // remove deletes for good, so it is sent only for this move's partial file, and only when a
  // lookup has just found it with the move's own id (unknown when the write failed before any
  // chunk was confirmed). True when
  // nothing of the move is left.
  private boolean removePartialFile(String partial, Long id) {
    try {
      Optional<IrodsHttpApi.DataObject> left = api.dataObjectByPath(partial);
      if (left.isPresent() && (id == null || left.get().id() == id)) {
        api.remove(partial);
      }
      return true;
    } catch (IOException e) {
      log.warn("Could not remove the partial file {}", partial, e);
      return false;
    }
  }

  private ApiExternalStorageOperationInfo failed(Long recordId, File file, String reason) {
    return new ApiExternalStorageOperationInfo(recordId, file.getName(), false, message(reason));
  }

  private ApiExternalStorageOperationInfo failed(
      Long recordId, File file, String reason, String name) {
    return new ApiExternalStorageOperationInfo(
        recordId, file.getName(), false, message(reason, name));
  }

  // removes the move's partial file first, and names it when it may still be there
  private ApiExternalStorageOperationInfo failed(
      Long recordId, File file, String reason, String partial, Long id, String... name) {
    String message = message(reason, (Object[]) name);
    if (!removePartialFile(partial, id)) {
      message += " " + message("partialFileLeft", nameOf(partial));
    }
    return new ApiExternalStorageOperationInfo(recordId, file.getName(), false, message);
  }

  private String message(String reason, Object... args) {
    String key = "netFileStores.irods.httpApi." + reason;
    return args.length == 0 ? messages.getMessage(key) : messages.getMessage(key, args);
  }

  private static String nameOf(String path) {
    return path.substring(path.lastIndexOf('/') + 1);
  }
}
