package com.researchspace.webapp.integrations.box;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.box.sdk.BoxAPIConnection;
import com.box.sdk.BoxAPIException;
import com.box.sdk.BoxFile;
import com.box.sdk.BoxFile.Info;
import com.box.sdk.BoxFileVersion;
import com.researchspace.service.MessageSourceUtils;
import com.sun.management.ThreadMXBean;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.WriteListener;
import jakarta.servlet.http.HttpServletResponse;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.management.ManagementFactory;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.stubbing.Answer;
import org.springframework.mock.web.MockHttpSession;

@ExtendWith(MockitoExtension.class)
class BoxControllerDownloadTest {

  private static final String FILE_ID = "1234";
  private static final String CURRENT_VERSION_ID = "222";
  private static final String OLD_VERSION_ID = "111";
  private static final String SESSION_STATE = "box-state";
  private static final String DOWNLOAD_ERROR = "download failed";

  @Mock private BoxConnector boxConnector;
  @Mock private MessageSourceUtils messages;
  @Mock private BoxAPIConnection apiConnection;
  @Mock private HttpServletResponse response;
  @Mock private Info info;
  @Mock private BoxFile boxFile;
  @Mock private BoxFileVersion currentVersion;
  @Mock private BoxFileVersion oldVersion;
  @InjectMocks private BoxController controller;

  private final MockHttpSession session = new MockHttpSession();
  private final CountingOutputStream out = new CountingOutputStream();

  @BeforeEach
  void setUp() {
    controller.setBoxConnector(boxConnector);
    session.setAttribute(BoxController.SESSION_BOX_API_CONNECTION, SESSION_STATE);
    when(boxConnector.restoreBoxAPIConnection(any(), any(), eq(SESSION_STATE)))
        .thenReturn(apiConnection);
    when(boxConnector.getBoxFileInfo(apiConnection, FILE_ID)).thenReturn(info);
    when(info.getVersion()).thenReturn(currentVersion);
    when(currentVersion.getID()).thenReturn(CURRENT_VERSION_ID);
  }

  @Test
  void downloadDoesNotBufferWholeFile() throws Exception {
    long total = 64L * 1024 * 1024;
    stubOldVersionResolution(total);
    doAnswer(writeBytes(total))
        .when(boxConnector)
        .downloadFileVersion(eq(oldVersion), any(OutputStream.class));
    when(response.getOutputStream()).thenReturn(out);
    ThreadMXBean threads = (ThreadMXBean) ManagementFactory.getThreadMXBean();

    long before = threads.getCurrentThreadAllocatedBytes();
    download(OLD_VERSION_ID);
    long allocated = threads.getCurrentThreadAllocatedBytes() - before;

    assertEquals(total, out.count);
    assertTrue(allocated < 8L * 1024 * 1024, "allocated " + allocated + " bytes");
  }

  @Test
  void currentVersionDownloadsPinnedVersion() throws Exception {
    when(info.getSize()).thenReturn(5L);
    doAnswer(writeBytes(5))
        .when(boxConnector)
        .downloadFileVersion(eq(currentVersion), any(OutputStream.class));
    when(response.getOutputStream()).thenReturn(out);

    download(CURRENT_VERSION_ID);

    verify(boxConnector).downloadFileVersion(currentVersion, out);
    verify(response).setContentLengthLong(5L);
    verify(response)
        .setHeader(
            "Content-Disposition",
            "attachment; filename=\"=?UTF-8?Q?report.pdf?=\"; filename*=UTF-8''report.pdf");
    assertEquals(5, out.count);
  }

  @Test
  void historicalVersionDownloadsThatVersion() throws Exception {
    stubOldVersionResolution(7L);
    doAnswer(writeBytes(7))
        .when(boxConnector)
        .downloadFileVersion(eq(oldVersion), any(OutputStream.class));
    when(response.getOutputStream()).thenReturn(out);

    download(OLD_VERSION_ID);

    verify(boxConnector).downloadFileVersion(oldVersion, out);
    verify(boxConnector, never()).downloadFileVersion(eq(currentVersion), any(OutputStream.class));
    verify(response).setContentLengthLong(7L);
    assertEquals(7, out.count);
  }

  @Test
  void setsLongContentLengthAbove2GB() throws Exception {
    when(info.getSize()).thenReturn(3_000_000_000L);
    when(response.getOutputStream()).thenReturn(out);

    download(CURRENT_VERSION_ID);

    verify(response).setContentLengthLong(3_000_000_000L);
  }

  @Test
  void zeroLengthFileSetsZeroContentLength() throws Exception {
    when(info.getSize()).thenReturn(0L);
    when(response.getOutputStream()).thenReturn(out);

    download(CURRENT_VERSION_ID);

    verify(boxConnector).downloadFileVersion(currentVersion, out);
    verify(response).setContentLengthLong(0L);
    verify(response, never()).getWriter();
    assertNotNull(session.getAttribute(BoxController.SESSION_BOX_API_CONNECTION));
  }

  @Test
  void failureAfterCommitDoesNotThrowOrResetSession() throws Exception {
    when(info.getSize()).thenReturn(100L);
    doAnswer(
            invocation -> {
              invocation.getArgument(1, OutputStream.class).write(new byte[10]);
              throw new BoxAPIException("Couldn't connect to the Box API");
            })
        .when(boxConnector)
        .downloadFileVersion(eq(currentVersion), any(OutputStream.class));
    when(response.getOutputStream()).thenReturn(out);
    when(response.isCommitted()).thenReturn(true);

    download(CURRENT_VERSION_ID);

    assertEquals(10, out.count);
    verify(response, never()).getWriter();
    verify(response, never()).reset();
    assertNotNull(session.getAttribute(BoxController.SESSION_BOX_API_CONNECTION));
  }

  @Test
  void failureBeforeCommitResetsResponseAndPrintsError() throws Exception {
    when(info.getSize()).thenReturn(100L);
    doThrow(new BoxAPIException("Box error"))
        .when(boxConnector)
        .downloadFileVersion(eq(currentVersion), any(OutputStream.class));
    when(response.getOutputStream()).thenReturn(out);
    StringWriter body = stubErrorBody();

    download(CURRENT_VERSION_ID);

    verify(response).reset();
    assertEquals(DOWNLOAD_ERROR, body.toString());
    assertNull(session.getAttribute(BoxController.SESSION_BOX_API_CONNECTION));
  }

  @Test
  void fileNotReadyPrintsErrorKeepsSessionAndPassesRetryAfter() throws Exception {
    when(info.getSize()).thenReturn(100L);
    doThrow(new BoxConnector.FileNotReadyException("5"))
        .when(boxConnector)
        .downloadFileVersion(eq(currentVersion), any(OutputStream.class));
    when(response.getOutputStream()).thenReturn(out);
    StringWriter body = stubErrorBody();

    download(CURRENT_VERSION_ID);

    verify(response).reset();
    verify(response).setHeader("Retry-After", "5");
    assertEquals(DOWNLOAD_ERROR, body.toString());
    assertEquals(0, out.count);
    assertNotNull(session.getAttribute(BoxController.SESSION_BOX_API_CONNECTION));
  }

  @Test
  void unknownVersionPrintsErrorAndKeepsSession() throws Exception {
    when(info.getResource()).thenReturn(boxFile);
    when(boxConnector.getBoxFileVersionHistory(boxFile)).thenReturn(List.of(oldVersion));
    when(oldVersion.getVersionID()).thenReturn(OLD_VERSION_ID);
    StringWriter body = stubErrorBody();

    download("999");

    assertEquals(DOWNLOAD_ERROR, body.toString());
    verify(response, never()).getOutputStream();
    assertNotNull(session.getAttribute(BoxController.SESSION_BOX_API_CONNECTION));
  }

  private void download(String versionId) throws Exception {
    controller.downloadBoxFile(FILE_ID, versionId, "report.pdf", session, response);
  }

  private void stubOldVersionResolution(long size) {
    when(info.getResource()).thenReturn(boxFile);
    when(boxConnector.getBoxFileVersionHistory(boxFile)).thenReturn(List.of(oldVersion));
    when(oldVersion.getVersionID()).thenReturn(OLD_VERSION_ID);
    when(oldVersion.getSize()).thenReturn(size);
  }

  private StringWriter stubErrorBody() throws Exception {
    StringWriter body = new StringWriter();
    when(response.getWriter()).thenReturn(new PrintWriter(body, true));
    when(messages.getMessage("apps.box.errors.download")).thenReturn(DOWNLOAD_ERROR);
    return body;
  }

  private static Answer<Void> writeBytes(long total) {
    return invocation -> {
      OutputStream target = invocation.getArgument(1);
      byte[] chunk = new byte[64 * 1024];
      long remaining = total;
      while (remaining > 0) {
        int len = (int) Math.min(chunk.length, remaining);
        target.write(chunk, 0, len);
        remaining -= len;
      }
      return null;
    };
  }

  private static class CountingOutputStream extends ServletOutputStream {
    private long count;

    @Override
    public void write(int b) {
      count++;
    }

    @Override
    public void write(byte[] b, int off, int len) {
      count += len;
    }

    @Override
    public boolean isReady() {
      return true;
    }

    @Override
    public void setWriteListener(WriteListener writeListener) {}
  }
}
