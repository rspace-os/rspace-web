package com.researchspace.netfiles.samba;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hierynomus.msdtyp.FileTime;
import com.hierynomus.msfscc.fileinformation.FileAllInformation;
import com.hierynomus.msfscc.fileinformation.FileIdBothDirectoryInformation;
import com.hierynomus.msfscc.fileinformation.FileStandardInformation;
import com.hierynomus.smbj.share.DiskShare;
import com.researchspace.netfiles.NfsFileTreeNode;
import com.researchspace.netfiles.NfsTarget;
import com.researchspace.testutils.RSpaceTestUtils;
import java.io.IOException;
import java.net.MalformedURLException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

public class SmbjClientTest {

  @Test
  public void clientCanBeSerialized() throws MalformedURLException {
    SmbjClient smbjClient =
        new SmbjClient(
            "testUsername", "testPassword", "testDomain", "smb://test", "testShare", false);
    RSpaceTestUtils.assertObjectSerializable(smbjClient);
  }

  @Test
  public void nullShareNameValueAllowed() throws MalformedURLException {
    SmbjClient smbjClient =
        new SmbjClient("testUsername", "testPassword", "testDomain", "smb://test", null, false);
    assertEquals("", smbjClient.getShareName());
  }

  @Test
  public void sambaClientAuthenticatesWithCorrectUsernameAndDomain() {
    SmbjClient smbjClient =
        new SmbjClient(
            "testUsername", "testPassword", "testDomain", "smb://test", "testShare", false);
    assertEquals(
        "testUsername",
        smbjClient.getAuthContext().getUsername(),
        "samba client should authenticate with provided the username");
    assertEquals(
        "testDomain",
        smbjClient.getAuthContext().getDomain(),
        "samba client should authenticate with provided domain");
  }

  @Test
  public void longServerUrlPathParsedCorrectly() {

    String manchesterURL = "smb://nasr.man.ac.uk/flsrss$/snapped/replicated/Rspace";
    String manchesterShareName = "/flsrss$";

    SmbjClient manchesterClient =
        new SmbjClient(
            "testUsername",
            "testPassword",
            "testDomain",
            manchesterURL,
            manchesterShareName,
            false);
    assertEquals("nasr.man.ac.uk", manchesterClient.getSambaHost());
    assertEquals("flsrss$", manchesterClient.getShareName());
    assertEquals("\\snapped\\replicated\\Rspace", manchesterClient.getAfterShareNamePath());

    String pangolinURL = "smb://pangolin.researchspace.com";
    String pangolinShareName = "/samba-folder";

    SmbjClient pangolinClient = new SmbjClient("", "", "", pangolinURL, pangolinShareName, false);
    assertEquals("pangolin.researchspace.com", pangolinClient.getSambaHost());
    assertEquals("samba-folder", pangolinClient.getShareName());
    assertEquals("", pangolinClient.getAfterShareNamePath());
    assertEquals("Fig4.jpg", pangolinClient.pathOnShare("/samba-folder/Fig4.jpg"));
    assertEquals("another\\Fig3.jpg", pangolinClient.pathOnShare("/samba-folder/another/Fig3.jpg"));
  }

  private static SmbjClient clientOn(String serverUrl, DiskShare share) {
    return new SmbjClient("testUsername", "testPassword", "testDomain", serverUrl, "share", false) {
      @Override
      DiskShare getConnectedDiskShare() {
        return share;
      }
    };
  }

  private static FileAllInformation itemThat(boolean isDirectory) {
    FileStandardInformation standard = mock(FileStandardInformation.class);
    when(standard.isDirectory()).thenReturn(isDirectory);
    FileAllInformation information = mock(FileAllInformation.class);
    when(information.getStandardInformation()).thenReturn(standard);
    return information;
  }

  @Test
  public void isFolderAsksTheShareAboutADotFolderWithoutListingItsParent() throws IOException {
    DiskShare share = mock(DiskShare.class);
    FileAllInformation folder = itemThat(true);
    when(share.getFileInformation(".dotdir")).thenReturn(folder);

    assertTrue(clientOn("smb://samba", share).isFolder(new NfsTarget("/.dotdir")));
    verify(share, never()).list(anyString());
  }

  @Test
  public void everyItemBrowsingListsUnderAServerUrlFolderOpensForDownload() throws IOException {
    DiskShare share = mock(DiskShare.class);
    FileAllInformation folder = itemThat(true);
    when(share.getFileInformation("project")).thenReturn(folder);
    FileIdBothDirectoryInformation listed = mock(FileIdBothDirectoryInformation.class);
    when(listed.getFileName()).thenReturn("f.txt");
    when(listed.getLastWriteTime()).thenReturn(FileTime.ofEpochMillis(0));
    when(share.list("project")).thenReturn(List.of(listed));
    FileAllInformation file = itemThat(false);
    when(share.getFileInformation("project\\f.txt")).thenReturn(file);
    // a filestore at /project on smb://samba/share/project, as the file system browse offers it
    SmbjClient client = clientOn("smb://samba/share/project", share);

    NfsFileTreeNode item = client.createFileTree("/project", null, null).getNodes().get(0);

    assertEquals("project/f.txt", item.getNodePath());
    assertFalse(client.isFolder(new NfsTarget("/" + item.getNodePath())));
  }

  @ParameterizedTest
  @CsvSource({
    // the share root is read from, as browsing does, with any leading slashes
    "smb://samba/share/project, /project/f.txt, project\\f.txt",
    "smb://samba/share/project, project/sub/s.txt, project\\sub\\s.txt",
    // a folder named like the share is a folder in the share when the URL names the share
    "smb://samba/share/, share/project/report.txt, share\\project\\report.txt",
    "smb://samba/share/, //share/project/report.txt, share\\project\\report.txt",
    "smb://samba/share, /share, share",
    // a URL without the share: links made with jcifs start with the whole share name
    "smb://samba, /share/project/report.txt, project\\report.txt",
    "smb://samba, /shared-data/f.txt, shared-data\\f.txt"
  })
  public void aPathIsReadFromTheShareRoot(String url, String path, String expected) {
    assertEquals(expected, clientOn(url, mock(DiskShare.class)).pathOnShare(path));
  }
}
