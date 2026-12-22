package com.researchspace.api.v1.controller;

import com.researchspace.api.v1.model.NfsUserFileSystem;
import com.researchspace.model.User;
import com.researchspace.model.netfiles.NfsFileSystem;
import com.researchspace.netfiles.ApiNfsCredentials;
import com.researchspace.netfiles.NfsAuthentication;
import com.researchspace.netfiles.NfsClient;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import org.apache.commons.lang3.StringUtils;
import org.jetbrains.annotations.NotNull;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.validation.BindException;
import org.springframework.validation.BindingResult;
import org.springframework.validation.ObjectError;

@Service
public class GalleryFilestoresCredentialsStore {

  @Getter(AccessLevel.PROTECTED)
  private Map<NfsUserFileSystem, ApiNfsCredentials> credentialsMapCache = new ConcurrentHashMap<>();

  @Setter(AccessLevel.PROTECTED)
  private NfsAuthentication nfsAuthentication;

  public GalleryFilestoresCredentialsStore(
      @Autowired @Qualifier("nfsUserPasswordAuthentication") NfsAuthentication nfsAuthentication) {
    this.nfsAuthentication = nfsAuthentication;
  }

  @NotNull
  public NfsClient validateCredentialsAndLoginNfs(
      ApiNfsCredentials credentials,
      BindingResult errors,
      User user,
      NfsFileSystem currentFileSystem)
      throws BindException {

    // add login for the filestore into the Map
    NfsUserFileSystem currentUserFilesystemPair =
        new NfsUserFileSystem(user, currentFileSystem.getId());
    ApiNfsCredentials login = credentialsMapCache.get(currentUserFilesystemPair);
    if (credentials == null && login == null) {
      throw notLoggedIn(currentFileSystem);
    }
    if (login == null
        || (credentials != null
            && StringUtils.isNotBlank(credentials.getUsername())
            && StringUtils.isNotBlank(credentials.getPassword()))) {
      login = new ApiNfsCredentials(user, credentials.getUsername(), credentials.getPassword());
      credentialsMapCache.put(currentUserFilesystemPair, login);
    }

    String credentialValidationError =
        nfsAuthentication.validateCredentials(
            login.getUsername(), login.getPassword(), login.getUser());

    if (credentialValidationError != null) {
      errors.addError(new ObjectError("credentials", credentialValidationError));
      throwBindExceptionIfErrors(errors);
    }

    NfsClient nfsClient = getNfsClientWithStoredCredentials(user, currentFileSystem);
    if (!nfsClient.isUserLoggedIn()) {
      errors.addError(
          new ObjectError(
              "nfsClient", new String[] {"netFileStores.errors.userNotLoggedIn"}, null, null));
      throwBindExceptionIfErrors(errors);
    }
    return nfsClient;
  }

  public NfsClient getNfsClientWithStoredCredentials(User user, NfsFileSystem filesystem) {

    ApiNfsCredentials login =
        credentialsMapCache.get(new NfsUserFileSystem(user, filesystem.getId()));
    if (login == null) {
      throw notLoggedIn(filesystem);
    }
    return nfsAuthentication.login(login.getUsername(), login.getPassword(), filesystem, user);
  }

  private static ExternalApiAuthorizationException notLoggedIn(NfsFileSystem filesystem) {
    return new ExternalApiAuthorizationException(
        "User not logged to filesystem ["
            + filesystem.getName()
            + "]. Call '/login' endpoint first?");
  }

  void throwBindExceptionIfErrors(BindingResult errors) throws BindException {
    if (errors.hasErrors()) {
      throw new BindException(errors);
    }
  }

  public void removeUserCredentialsForFilesystem(User user, Long fileSystemId) {
    credentialsMapCache.remove(new NfsUserFileSystem(user, fileSystemId));
  }

  /** Forgets every user's login to the file system. */
  public void removeCredentialsForFilesystem(Long fileSystemId) {
    credentialsMapCache.keySet().removeIf(key -> fileSystemId.equals(key.getNfsFileSystemId()));
  }

  public void removeAllCachedCredentials() {
    credentialsMapCache.clear();
  }
}
