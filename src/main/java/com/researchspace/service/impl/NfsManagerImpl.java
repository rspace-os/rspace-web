package com.researchspace.service.impl;

import com.researchspace.api.v1.model.ApiExternalStorageOperationResult;
import com.researchspace.dao.NfsDao;
import com.researchspace.files.service.FileStore;
import com.researchspace.model.EcatMediaFile;
import com.researchspace.model.User;
import com.researchspace.model.field.LocalizedException;
import com.researchspace.model.netfiles.NfsFileStore;
import com.researchspace.model.netfiles.NfsFileStoreInfo;
import com.researchspace.model.netfiles.NfsFileSystem;
import com.researchspace.model.netfiles.NfsFileSystemInfo;
import com.researchspace.model.netfiles.NfsUserPermissions;
import com.researchspace.netfiles.NfsAuthException;
import com.researchspace.netfiles.NfsAuthentication;
import com.researchspace.netfiles.NfsClient;
import com.researchspace.netfiles.NfsException;
import com.researchspace.netfiles.NfsFactory;
import com.researchspace.netfiles.WritableNfsClient;
import com.researchspace.netfiles.WriteAttribution;
import com.researchspace.netfiles.irods.IrodsHttpApi;
import com.researchspace.service.FilestoreAclChecker;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.NfsManager;
import com.researchspace.service.SystemPropertyName;
import com.researchspace.service.SystemPropertyPermissionManager;
import java.io.File;
import java.io.IOException;
import java.net.MalformedURLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.Setter;
import org.jsoup.Jsoup;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/** Implementation of NfsManager interface. */
@Service("nfsManager")
public class NfsManagerImpl implements NfsManager {

  protected final Logger log = LoggerFactory.getLogger(NfsManagerImpl.class);

  private @Autowired NfsDao nfsDao;
  private @Autowired @Setter NfsFactory nfsFactory;
  private @Autowired @Setter FilestoreAclChecker aclChecker;
  private @Autowired MessageSourceUtils messages;
  private @Autowired SystemPropertyPermissionManager systemPropertyPermissionManager;

  @Value("${netfilestores.irods.httpApi.allowHttp}")
  private boolean irodsHttpApiAllowHttp;

  @Autowired
  @Setter
  private @Qualifier("compositeFileStore") FileStore fileStore;

  @Override
  public NfsFileStore getNfsFileStore(Long id) {
    return nfsDao.getNfsFileStore(id);
  }

  @Override
  public void saveNfsFileStore(NfsFileStore fileStore) {
    if (fileStore.getFileSystem() == null) {
      throw new IllegalArgumentException("file system can't be null");
    }
    nfsDao.saveNfsFileStore(fileStore);
  }

  @Override
  public NfsFileStore createAndSaveNewFileStore(
      Long fileSystemId, String fileStoreName, String fileStorePath, User user) {

    NfsFileSystem fileSystem = getFileSystem(fileSystemId);
    String pathToSave = fileStorePath;
    String nfsServerUrl = fileSystem.getUrl();
    int serverUrlIdxInPath = pathToSave.indexOf(nfsServerUrl);
    int serverUrlLength = nfsServerUrl.length();
    if (serverUrlIdxInPath >= 0 && pathToSave.length() > serverUrlLength) {
      pathToSave = pathToSave.substring(serverUrlIdxInPath + serverUrlLength);
    }
    pathToSave = NfsFileStore.validateTargetPath(pathToSave);

    NfsFileStore userStore = new NfsFileStore();
    userStore.setUser(user);
    userStore.setName(fileStoreName);
    userStore.setPath(pathToSave);
    userStore.setFileSystem(fileSystem);
    saveNfsFileStore(userStore);
    return userStore;
  }

  @Override
  public void markFileStoreAsDeleted(NfsFileStore fileStore) {
    fileStore.setDeleted(true);
    nfsDao.saveNfsFileStore(fileStore);
  }

  @Override
  public List<NfsFileStoreInfo> getFileStoreInfosForUser(User user) {
    List<NfsFileStore> userStores = nfsDao.getUserFileStores(user.getId());
    List<NfsFileStoreInfo> userStoreInfos = new ArrayList<>();
    for (NfsFileStore us : userStores) {
      NfsFileStoreInfo info = us.toFileStoreInfo();
      info.setUserPermissions(buildPermissions(user, us.getFileSystem()));
      userStoreInfos.add(info);
    }
    return userStoreInfos;
  }

  @Override
  public boolean verifyFileStoreNameUniqueForUser(String fileStoreName, User user) {
    List<NfsFileStoreInfo> userFileStores = getFileStoreInfosForUser(user);
    return userFileStores.stream()
        .map(NfsFileStoreInfo::getName)
        .noneMatch(fileStoreName::equalsIgnoreCase);
  }

  @Override
  public List<NfsFileSystemInfo> getActiveFileSystemInfos(User user) {
    List<NfsFileSystemInfo> activeSystemInfos = new ArrayList<>();
    for (NfsFileSystem as : getActiveFileSystems()) {
      NfsFileSystemInfo info = as.toFileSystemInfo();
      info.setUserPermissions(buildPermissions(user, as));
      activeSystemInfos.add(info);
    }
    return activeSystemInfos;
  }

  private NfsUserPermissions buildPermissions(User user, NfsFileSystem fs) {
    if (user == null) {
      return null;
    }
    return new NfsUserPermissions(aclChecker.canRead(user, fs), aclChecker.canWrite(user, fs));
  }

  /*
   * Methods for managing network file systems created by sysadmin
   */
  @Override
  public NfsFileSystem getFileSystem(Long id) {
    NfsFileSystem fileSystem = nfsDao.getNfsFileSystem(id);
    if (fileSystem == null || fileSystem.isDisabled()) {
      throw new IllegalStateException(
          messages.getMessage("netFileStores.errors.fileSystemNotActive", new Object[] {id}));
    }
    return fileSystem;
  }

  @Override
  public List<NfsFileSystem> getFileSystems() {
    return nfsDao.getFileSystems();
  }

  @Override
  public List<NfsFileSystem> getActiveFileSystems() {
    return nfsDao.getActiveFileSystems();
  }

  @Override
  public void saveNfsFileSystem(NfsFileSystem fileSystem) {
    Long id = fileSystem.getId();
    NfsFileSystem stored = id == null ? null : nfsDao.getNfsFileSystem(id);
    if (id != null && stored == null) {
      throw new IllegalArgumentException(
          messages.getMessage("netFileStores.errors.fileSystemNotFound", new Object[] {id}));
    }
    // read before the save: the DAO merges the incoming state onto the stored instance
    if (stored != null && stored.usesIrodsHttpApi() != fileSystem.usesIrodsHttpApi()) {
      throw new IllegalArgumentException(
          messages.getMessage("netFileStores.irods.connectorLocked"));
    }
    // gates adding only: file systems that already use the HTTP connector keep working
    if (stored == null
        && fileSystem.usesIrodsHttpApi()
        && !systemPropertyPermissionManager.isPropertyAllowed(
            (User) null, SystemPropertyName.IRODS_HTTP_AVAILABLE)) {
      throw new IllegalArgumentException(
          messages.getMessage("netFileStores.irods.httpConnectorOff"));
    }
    if (fileSystem.usesIrodsHttpApi()
        && !IrodsHttpApi.isAcceptableUrl(fileSystem.getUrl(), irodsHttpApiAllowHttp)) {
      throw new IllegalArgumentException(
          messages.getMessage("netFileStores.irods.httpApi.urlNotHttps"));
    }
    nfsDao.saveNfsFileSystem(fileSystem);
  }

  @Override
  public void disableNfsFileSystem(Long id) {
    if (!nfsDao.disableNfsFileSystem(id)) {
      throw new IllegalArgumentException(
          messages.getMessage("netFileStores.errors.fileSystemNotFound", new Object[] {id}));
    }
  }

  @Override
  public boolean deleteNfsFileSystem(Long id) {
    return nfsDao.deleteNfsFileSystem(id);
  }

  /*
   * Methods for logging in/out of file systems
   */

  @Override
  public String loginToNfs(
      Long fileSystemId,
      String nfsusername,
      String nfspassword,
      Map<Long, NfsClient> nfsClients,
      User user,
      String targetDir) {

    // check if required credentials provided
    NfsAuthentication nfsAuthentication =
        nfsFactory.getNfsAuthentication(getFileSystem(fileSystemId));
    String errorCode = nfsAuthentication.validateCredentials(nfsusername, nfspassword, user);
    if (errorCode != null) {
      return errorCode;
    }

    // try to log in with provided credentials
    NfsClient nfsClient =
        nfsAuthentication.login(nfsusername, nfspassword, getFileSystem(fileSystemId), user);
    nfsClients.put(fileSystemId, nfsClient);

    String connectionResult = null;
    if (checkIfUserLoggedIn(fileSystemId, nfsClients, user)) {
      connectionResult =
          testConnectionToTarget(targetDir != null ? targetDir : "", fileSystemId, nfsClient);
    }
    if (connectionResult == null || !connectionResult.startsWith(NfsManager.LOGGED_AS_MSG)) {
      logoutFromNfs(fileSystemId, nfsClients);
    }
    return connectionResult;
  }

  @Override
  public String testConnectionToTarget(String target, Long fileSystemId, NfsClient nfsClient) {

    String result;
    try {
      // Some data in NFSFileStore table was html encoded by Jquery
      // eg & encoded to &amp;
      // this will unencode that data. Data that was not html encoded
      // by JQuery will be untouched.
      nfsClient.tryConnectAndReadTarget(Jsoup.parse(target).text());
      result = NfsManager.LOGGED_AS_MSG + nfsClient.getUsername();

    } catch (MalformedURLException e) {
      result = "netFileStores.errors.invalidUrl";
      log.warn(result, e);
    } catch (NfsAuthException authException) {
      NfsAuthentication nfsAuthentication =
          nfsFactory.getNfsAuthentication(getFileSystem(fileSystemId));
      String errorMsgCode = nfsAuthentication.getMessageCodeForAuthException(authException);
      result = errorMsgCode;
      log.warn(result);
    } catch (NfsException e) {
      // the code alone: the controller resolves it without arguments
      result =
          e.getCause() instanceof LocalizedException coded
              ? coded.resolve((code, args) -> code)
              : "netFileStores.errors.connection";
      log.warn(result, e);
    }
    return result;
  }

  @Override
  public boolean checkIfUserLoggedIn(
      Long fileSystemId, Map<Long, NfsClient> nfsClients, User user) {

    NfsClient nfsClient = getNfsClientForFileSystemAndUser(fileSystemId, user, nfsClients);
    if (nfsClient != null && nfsClient.isUserLoggedIn()) {
      /* authentication principal is marked as transient so will not be present after serialization.
       * user should be informed that their credentials expired and they need to re-log */
      return nfsClient.isUserLoggedIn();
    }
    return false;
  }

  @Override
  public String getLoggedAsUsernameIfUserLoggedIn(
      Long fileSystemId, Map<Long, NfsClient> nfsClients, User user) {
    NfsClient nfsClient = getNfsClientForFileSystemAndUser(fileSystemId, user, nfsClients);
    if (nfsClient != null && nfsClient.isUserLoggedIn()) {
      String loggedInUsername = nfsClient.getUsername();
      return loggedInUsername != null ? loggedInUsername : "(unknown)";
    }
    return null;
  }

  private NfsClient getNfsClientForFileSystemAndUser(
      Long fileSystemId, User user, Map<Long, NfsClient> nfsClients) {
    NfsClient nfsClient = nfsClients.get(fileSystemId);

    // it may be possible to auto-login, without credentials
    if (nfsClient == null) {
      log.debug(
          "user " + user.getUsername() + " doesn't have nfsClient for system: " + fileSystemId);

      try {
        String autoLoginResult = loginToNfs(fileSystemId, null, null, nfsClients, user, null);
        if (autoLoginResult.startsWith(NfsManager.LOGGED_AS_MSG)) {
          log.debug("auto login success for user: " + user.getUsername());
          nfsClient = nfsClients.get(fileSystemId);
        }
      } catch (RuntimeException e) {
        /* auto-login is a helper functionality so let's not rethrow */
        log.info("auto login failed with exception: " + e.getMessage());
      }
    }
    return nfsClient;
  }

  @Override
  public void logoutFromNfs(Long fileSystemId, Map<Long, NfsClient> nfsClients) {
    NfsClient client = nfsClients.get(fileSystemId);
    if (client != null) {
      client.closeSession();
      nfsClients.remove(fileSystemId);
    }
  }

  @Override
  public ApiExternalStorageOperationResult uploadFilesToNfs(
      Collection<EcatMediaFile> listRecordToMove, String path, WritableNfsClient nfsClient)
      throws IOException, UnsupportedOperationException {
    return uploadFilesToNfs(listRecordToMove, path, nfsClient, null);
  }

  @Override
  public ApiExternalStorageOperationResult uploadFilesToNfs(
      Collection<EcatMediaFile> listRecordToMove,
      String path,
      WritableNfsClient nfsClient,
      WriteAttribution attribution)
      throws IOException, UnsupportedOperationException {
    Map<Long, File> mapRecordIdToFile = new LinkedHashMap<>();
    for (EcatMediaFile currentRecordToUpload : listRecordToMove) {
      mapRecordIdToFile.put(
          currentRecordToUpload.getId(),
          fileStore.findFile(currentRecordToUpload.getFileProperty()));
    }
    return nfsClient.uploadFilesToNfs(path, mapRecordIdToFile, attribution);
  }
}
