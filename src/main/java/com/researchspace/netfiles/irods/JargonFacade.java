package com.researchspace.netfiles.irods;

import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.irods.jargon.core.connection.IRODSAccount;
import org.irods.jargon.core.connection.auth.AuthResponse;
import org.irods.jargon.core.exception.JargonException;
import org.irods.jargon.core.pub.CollectionAO;
import org.irods.jargon.core.pub.CollectionAndDataObjectListAndSearchAO;
import org.irods.jargon.core.pub.DataObjectAO;
import org.irods.jargon.core.pub.DataTransferOperations;
import org.irods.jargon.core.pub.IRODSAccessObjectFactory;
import org.irods.jargon.core.pub.IRODSFileSystem;
import org.irods.jargon.core.pub.domain.Collection;
import org.irods.jargon.core.pub.domain.DataObject;
import org.irods.jargon.core.pub.io.IRODSFile;
import org.irods.jargon.core.pub.io.IRODSFileFactory;
import org.irods.jargon.core.pub.io.IRODSFileInputStream;
import org.irods.jargon.core.query.CollectionAndDataObjectListingEntry;

/**
 * This facade provides a simplified interface with the Jargon(iRODS) library needed for the {@link
 * IRODSClient} class
 */
@Slf4j
public class JargonFacade {

  private IRODSAccessObjectFactory accessObjectFactory;
  public IRODSFileSystem iRODSFs;

  private enum IRODSFileSystemSingletonHolder {
    INSTANCE();
    IRODSFileSystem irodsFileSystem;

    IRODSFileSystemSingletonHolder() {
      try {
        irodsFileSystem = IRODSFileSystem.instance();
      } catch (JargonException je) {
        log.error("Error Creating IRODSFileSystem Instance");
      }
    }

    public IRODSFileSystem getIRodFileSystem() {
      return irodsFileSystem;
    }
  }

  public JargonFacade() {
    try {
      this.iRODSFs = IRODSFileSystemSingletonHolder.INSTANCE.getIRodFileSystem();
      this.accessObjectFactory = iRODSFs.getIRODSAccessObjectFactory();
    } catch (JargonException e) {
      log.error("Error Constructing JargonFacade: ", e);
    }
  }

  public void tryConnectAndReadTarget(String target, IRODSAccount irodsAccount)
      throws JargonException {
    AuthResponse authResponse = accessObjectFactory.authenticateIRODSAccount(irodsAccount);
    if (authResponse.isSuccessful()) {
      getListAllDataObjectsAndCollectionsUnderPath(target, irodsAccount);
    }
  }

  public List<CollectionAndDataObjectListingEntry> getListAllDataObjectsAndCollectionsUnderPath(
      String path, IRODSAccount irodsAccount) throws JargonException {
    path = getAbsoluteIrodsPath(path, irodsAccount);
    CollectionAndDataObjectListAndSearchAO ao =
        accessObjectFactory.getCollectionAndDataObjectListAndSearchAO(irodsAccount);
    return ao.listAllDataObjectsAndCollectionsUnderPath(path);
  }

  public IRODSFile getIRODSFileById(Long id, IRODSAccount irodsAccount) throws JargonException {
    DataObject dataObject = getIRODSDataObjectById(id, irodsAccount);
    IRODSFileFactory fileFactory = accessObjectFactory.getIRODSFileFactory(irodsAccount);
    return fileFactory.instanceIRODSFile(dataObject.getAbsolutePath());
  }

  public IRODSFileInputStream getIRODSFileInputStreamById(Long id, IRODSAccount irodsAccount)
      throws JargonException {
    IRODSFileFactory fileFactory = accessObjectFactory.getIRODSFileFactory(irodsAccount);
    IRODSFile file = getIRODSFileById(id, irodsAccount);
    return fileFactory.instanceSessionClosingIRODSFileInputStream(file);
  }

  public DataObject getIRODSDataObjectByPath(String path, IRODSAccount irodsAccount)
      throws JargonException {
    path = getAbsoluteIrodsPath(path, irodsAccount);
    DataObjectAO ao = accessObjectFactory.getDataObjectAO(irodsAccount);
    return ao.findByAbsolutePath(path);
  }

  public DataObject getIRODSDataObjectById(Long id, IRODSAccount irodsAccount)
      throws JargonException {
    DataObjectAO ao = accessObjectFactory.getDataObjectAO(irodsAccount);
    return ao.findById(Math.toIntExact(id));
  }

  public Collection getIRODSCollectionByPath(String path, IRODSAccount irodsAccount)
      throws JargonException {
    path = getAbsoluteIrodsPath(path, irodsAccount);
    CollectionAO ao = accessObjectFactory.getCollectionAO(irodsAccount);
    return ao.findByAbsolutePath(path);
  }

  public Collection getIRODSCollectionById(Long id, IRODSAccount irodsAccount)
      throws JargonException {
    CollectionAO ao = accessObjectFactory.getCollectionAO(irodsAccount);
    return ao.findById(Math.toIntExact(id));
  }

  /**
   * Whether the path, read as a download reads it, names a collection; false when nothing is there.
   */
  public boolean isCollection(String path, IRODSAccount irodsAccount) throws JargonException {
    return accessObjectFactory
        .getIRODSFileFactory(irodsAccount)
        .instanceIRODSFile(getAbsoluteIrodsPath(path, irodsAccount))
        .isDirectory();
  }

  public DataTransferOperations getDataTransferOperations(IRODSAccount iRodsAccount)
      throws JargonException {
    return accessObjectFactory.getDataTransferOperations(iRodsAccount);
  }

  private String getAbsoluteIrodsPath(String path, IRODSAccount irodsAccount) {
    return absoluteIrodsPath(path, irodsAccount.getHomeDirectory());
  }

  /**
   * The absolute iRODS path that a filesystem path names, for browsing, downloads and lookups
   * alike. Leading slashes are optional and count as one. A path within the home (the home folder
   * as a whole, not just a name that starts like it) is read as it is; any other path, and the
   * root, is read from the home.
   */
  public static String absoluteIrodsPath(String path, String homeDirectory) {
    String absolute = "/" + StringUtils.stripStart(StringUtils.defaultString(path), "/");
    String home = StringUtils.stripEnd(StringUtils.defaultString(homeDirectory), "/");
    if (home.isEmpty() || absolute.equals(home) || absolute.startsWith(home + "/")) {
      return absolute;
    }
    return absolute.equals("/") ? home : home + absolute;
  }
}
