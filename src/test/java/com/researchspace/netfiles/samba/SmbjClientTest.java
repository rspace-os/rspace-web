package com.researchspace.netfiles.samba;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.hierynomus.msfscc.fileinformation.FileAllInformation;
import com.hierynomus.msfscc.fileinformation.FileStandardInformation;
import com.hierynomus.mssmb2.SMBApiException;
import com.hierynomus.smbj.share.DiskShare;
import com.researchspace.netfiles.NfsTarget;
import com.researchspace.testutils.RSpaceTestUtils;
import java.io.IOException;
import java.net.MalformedURLException;
import org.junit.jupiter.api.Test;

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
    assertEquals(
        "snapped\\replicated\\Rspace\\Nigel_Goddard_Test\\small.txt",
        manchesterClient.getRemotePathWithoutShareName("/Nigel_Goddard_Test/small.txt"));

    String pangolinURL = "smb://pangolin.researchspace.com";
    String pangolinShareName = "/samba-folder";

    SmbjClient pangolinClient = new SmbjClient("", "", "", pangolinURL, pangolinShareName, false);
    assertEquals("pangolin.researchspace.com", pangolinClient.getSambaHost());
    assertEquals("samba-folder", pangolinClient.getShareName());
    assertEquals("", pangolinClient.getAfterShareNamePath());
    assertEquals(
        "Fig4.jpg", pangolinClient.getRemotePathWithoutShareName("/samba-folder/Fig4.jpg"));
    assertEquals(
        "another\\Fig3.jpg",
        pangolinClient.getRemotePathWithoutShareName("/samba-folder/another/Fig3.jpg"));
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
  public void isFolderReadsTheItemADownloadOpensUnderAServerUrlFolder() throws IOException {
    DiskShare share = mock(DiskShare.class);
    FileAllInformation file = itemThat(false);
    // a path without a slash is glued to the URL's folder, as a download opens it
    when(share.getFileInformation("projectreport.txt")).thenReturn(file);
    SmbjClient client = clientOn("smb://samba/share/project", share);

    assertFalse(client.isFolder(new NfsTarget("report.txt")));
    assertEquals("projectreport.txt", client.getRemotePathWithoutShareName("report.txt"));
    verify(share).getFileInformation("projectreport.txt");
    verifyNoMoreInteractions(share);
  }

  @Test
  public void isFolderRefusesAnItemADownloadWouldNotFind() {
    DiskShare share = mock(DiskShare.class);
    when(share.getFileInformation("projectreport.txt")).thenThrow(SMBApiException.class);
    SmbjClient client = clientOn("smb://samba/share/project", share);

    assertThrows(IOException.class, () -> client.isFolder(new NfsTarget("report.txt")));
    // a folder named report.txt in the URL's folder or at the share root is never asked about
    verify(share).getFileInformation("projectreport.txt");
    verifyNoMoreInteractions(share);
  }
}
