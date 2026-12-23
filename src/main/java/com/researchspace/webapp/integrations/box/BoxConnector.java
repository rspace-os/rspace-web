package com.researchspace.webapp.integrations.box;

import com.box.sdk.BoxAPIConnection;
import com.box.sdk.BoxAPIException;
import com.box.sdk.BoxAPIRequest;
import com.box.sdk.BoxAPIResponse;
import com.box.sdk.BoxFile;
import com.box.sdk.BoxFileVersion;
import com.box.sdk.BoxFolder;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Collection;

/** The class is collecting methods making real calls to Box API, to facilitate testing. */
public class BoxConnector {

  private static final String[] FILE_FILEDS =
      new String[] {
        "id", "name", "description", "shared_link", "owned_by",
        "sha1", "size", "created_at", "file_version", "version_number"
      };
  private static final String[] FOLDER_FIELDS =
      new String[] {"id", "name", "description", "shared_link", "owned_by"};

  public com.box.sdk.BoxFile.Info getBoxFileInfo(BoxAPIConnection apiConnection, String boxId)
      throws BoxAPIException {
    BoxFile boxFile = new BoxFile(apiConnection, boxId);
    return boxFile.getInfo(FILE_FILEDS);
  }

  public com.box.sdk.BoxFolder.Info getBoxFolderInfo(BoxAPIConnection apiConnection, String boxId)
      throws BoxAPIException {
    BoxFolder boxFolder = new BoxFolder(apiConnection, boxId);
    return boxFolder.getInfo(FOLDER_FIELDS);
  }

  public Collection<BoxFileVersion> getBoxFileVersionHistory(BoxFile boxFile)
      throws BoxAPIException {
    return boxFile.getVersions();
  }

  /**
   * Copies the content of exactly this file version to {@code out}. The upstream body is closed on
   * success and on any read or write failure, so a client that aborts a download does not leave the
   * Box connection open. {@link BoxFileVersion#download} leaves it open when {@code out} fails, and
   * {@link BoxAPIResponse#disconnect()} would read the rest of the file before closing.
   *
   * @throws FileNotReadyException if Box answers 202 because the file is still being prepared;
   *     nothing has been written to {@code out}
   * @throws BoxAPIException if the request fails or the content cannot be copied to {@code out}
   */
  public void downloadFileVersion(BoxFileVersion version, OutputStream out) throws BoxAPIException {
    BoxAPIConnection api = version.getAPI();
    URL url =
        BoxFileVersion.CONTENT_URL_TEMPLATE.build(
            api.getBaseURL(), version.getFileID(), version.getID());
    BoxAPIResponse content = new BoxAPIRequest(api, url, "GET").send();
    try (InputStream body = content.getBody()) {
      // the SDK treats any 2xx as success, but a 202 carries no content yet
      if (content.getResponseCode() == HttpURLConnection.HTTP_ACCEPTED) {
        throw new FileNotReadyException(content.getHeaderField("Retry-After"));
      }
      body.transferTo(out);
    } catch (IOException e) {
      throw new BoxAPIException("Couldn't copy the Box file version content.", e);
    }
  }

  /** Box accepted a download request but the file content is not available yet. */
  public static class FileNotReadyException extends BoxAPIException {
    private final String retryAfter;

    FileNotReadyException(String retryAfter) {
      super("The Box file is not ready for download yet.");
      this.retryAfter = retryAfter;
    }

    /** The Retry-After value Box sent, in seconds, or null if it sent none. */
    public String getRetryAfter() {
      return retryAfter;
    }
  }

  public BoxAPIConnection createBoxAPIConnection(
      String clientId, String clientSecret, String authorizationCode) throws BoxAPIException {
    return new BoxAPIConnection(clientId, clientSecret, authorizationCode);
  }

  public BoxAPIConnection restoreBoxAPIConnection(
      String clientId, String clientSecret, String apiConnectionState) {
    return BoxAPIConnection.restore(clientId, clientSecret, apiConnectionState);
  }

  public boolean testBoxConnection(BoxAPIConnection apiConnection) throws BoxAPIException {
    BoxFolder rootFolder = BoxFolder.getRootFolder(apiConnection);
    rootFolder.getInfo().getName();
    return true;
  }
}
