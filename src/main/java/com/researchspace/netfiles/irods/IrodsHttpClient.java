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
   * Stores each file in turn, never over an existing one, and checks the stored size: the HTTP API
   * can cut a slow upload and leave a partial object marked good, which is removed again.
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
    for (Map.Entry<Long, File> recordFile : mapRecordIdToFile.entrySet()) {
      result.add(upload(recordFile.getKey(), recordFile.getValue(), absoluteDestinationPath));
    }
    return result;
  }

  private ApiExternalStorageOperationInfo upload(Long recordId, File file, String destination) {
    String target = absolutePath(destination + "/" + file.getName(), homeDirectory);
    if (target.contains("+")) {
      return failed(recordId, file, "plusInUploadPath");
    }
    // clients are built per request, so two moves of one file (two tabs, two users) only meet here;
    // both would pass the destination check, and one's clean-up would remove the other's file
    String move = api.serverKey() + "\n" + target;
    if (!MOVES_IN_FLIGHT.add(move)) {
      return failed(recordId, file, "moveInProgress");
    }
    try {
      return uploadToFreeTarget(recordId, file, target);
    } finally {
      MOVES_IN_FLIGHT.remove(move);
    }
  }

  private ApiExternalStorageOperationInfo uploadToFreeTarget(
      Long recordId, File file, String target) {
    try {
      // the HTTP API would silently truncate an existing object. The stat honours groups but also
      // answers "free" when it failed; the catalog misses objects reached only through a group
      // before iRODS 4.3.5. A move starts only when both say the name is free.
      if (!api.isFreeForNewDataObject(target) || api.dataObjectByPath(target).isPresent()) {
        return failed(recordId, file, "alreadyExists");
      }
    } catch (IOException e) {
      log.warn("Could not check whether iRODS already has {}", target, e);
      return failed(recordId, file, "writeFailed");
    }
    try {
      api.write(file, target);
    } catch (IrodsHttpApi.IncompleteWriteException e) {
      log.warn("iRODS stored {} incompletely", target, e);
      return failed(
          recordId, file, removeQuietly(target) ? "incompleteUpload" : "incompleteCopyLeft");
    } catch (IOException e) {
      log.warn("iRODS did not store {}", target, e);
      removePartialObject(target);
      return failed(recordId, file, "writeFailed");
    }
    Optional<IrodsHttpApi.DataObject> stored;
    try {
      stored = api.dataObjectByPath(target);
    } catch (IOException e) {
      // the file may be there; a retry then says it already exists
      log.warn("Could not check the size iRODS stored for {}", target, e);
      return failed(recordId, file, "writeFailed");
    }
    if (stored.isEmpty()) {
      return failed(recordId, file, "writeFailed");
    }
    if (stored.get().size() != file.length()) {
      return failed(
          recordId, file, removeQuietly(target) ? "incompleteUpload" : "incompleteCopyLeft");
    }
    return new ApiExternalStorageOperationInfo(recordId, stored.get().id(), file.getName(), true);
  }

  // remove deletes for good, so it is sent only for a data object a lookup has just found there:
  // never for a folder of the same name, and never when the lookup fails
  private void removePartialObject(String path) {
    try {
      if (api.dataObjectByPath(path).isPresent()) {
        api.remove(path);
      }
    } catch (IOException e) {
      log.warn("Could not remove a partial iRODS object at {}", path, e);
    }
  }

  private boolean removeQuietly(String path) {
    try {
      api.remove(path);
      return true;
    } catch (IOException e) {
      log.warn("Could not remove the partial iRODS object {}", path, e);
      return false;
    }
  }

  private ApiExternalStorageOperationInfo failed(Long recordId, File file, String reason) {
    return new ApiExternalStorageOperationInfo(
        recordId,
        file.getName(),
        false,
        messages.getMessage("netFileStores.irods.httpApi." + reason));
  }
}
