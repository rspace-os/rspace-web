package com.researchspace.webapp.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.researchspace.Constants;
import com.researchspace.model.User;
import com.researchspace.model.netfiles.NfsFileSystem;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.NfsManager;
import com.researchspace.service.SystemPropertyName;
import com.researchspace.service.SystemPropertyPermissionManager;
import com.researchspace.service.UserManager;
import com.researchspace.testutils.TestFactory;
import org.apache.shiro.authz.AuthorizationException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.orm.ObjectRetrievalFailureException;
import org.springframework.ui.ExtendedModelMap;

@ExtendWith(MockitoExtension.class)
public class NfsSysAdminControllerTest {
  @Mock NfsManager netFilesMgr;
  @Mock UserManager userMgr;
  @Mock SystemPropertyPermissionManager systemPropertyPermissionManager;
  MessageSourceUtils msgSource = new MessageSourceUtils(new JsonMessageSource());
  NfsSysAdminController nfsSystemCtrller;
  User sysadmin, otherUser;
  NfsFileSystem nfs = null;

  @BeforeEach
  public void setup() {
    nfsSystemCtrller = new NfsSysAdminController();
    nfsSystemCtrller.setUserManager(userMgr);
    nfsSystemCtrller.setNfsManager(netFilesMgr);
    nfsSystemCtrller.setSystemPropertyPermissionManager(systemPropertyPermissionManager);
    nfsSystemCtrller.setMessageSource(msgSource);
    sysadmin = TestFactory.createAnyUserWithRole("any", Constants.SYSADMIN_ROLE);
    otherUser = TestFactory.createAnyUserWithRole("any", Constants.ADMIN_ROLE);
    when(userMgr.getAuthenticatedUserInSession()).thenReturn(sysadmin);
    nfs = new NfsFileSystem();
    nfs.setId(12L);
  }

  @Test
  public void testGetFileSystemsViewOnlyForSysadmin() throws Exception {
    assertNotNull(nfsSystemCtrller.getFileSystemsView(new ExtendedModelMap()));
    when(userMgr.getAuthenticatedUserInSession()).thenReturn(otherUser);
    ExtendedModelMap model = new ExtendedModelMap();

    assertThrows(AuthorizationException.class, () -> nfsSystemCtrller.getFileSystemsView(model));
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  public void theFileSystemsViewSaysWhetherTheHttpConnectorCanBeChosen(boolean allowed) {
    when(systemPropertyPermissionManager.isPropertyAllowed(
            (User) null, SystemPropertyName.IRODS_HTTP_AVAILABLE))
        .thenReturn(allowed);

    assertEquals(
        allowed,
        nfsSystemCtrller
            .getFileSystemsView(new ExtendedModelMap())
            .getModel()
            .get("irodsHttpAvailable"));
  }

  @Test
  public void getFileSystemsList() throws Exception {
    assertNotNull(nfsSystemCtrller.getFileSystemsList());
    verify(netFilesMgr, atLeastOnce()).getFileSystems();
  }

  @Test
  public void getFileSystemsListFailsForNonSysadmin() throws Exception {
    when(userMgr.getAuthenticatedUserInSession()).thenReturn(otherUser);

    assertThrows(AuthorizationException.class, () -> nfsSystemCtrller.getFileSystemsList());
    verify(netFilesMgr, never()).getFileSystems();
  }

  @Test
  public void saveFileSystem() {
    NfsFileSystemSaveResult result = nfsSystemCtrller.saveFileSystem(nfs);
    assertEquals(12L, result.getFileSystemId().longValue());
    assertThat(result.getUnknownReadAllowlistUsernames()).isEmpty();
    assertThat(result.getUnknownWriteAllowlistUsernames()).isEmpty();
    verify(netFilesMgr, atLeastOnce()).saveNfsFileSystem(nfs);
  }

  @Test
  public void saveFileSystem_unknownUsernames_returnedAsWarningButSaveSucceeds() {
    nfs.setReadAllowlist("alice,bob");
    nfs.setWriteAllowlist("carol");
    when(userMgr.getUserByUsername("alice")).thenReturn(sysadmin);
    when(userMgr.getUserByUsername("bob")).thenReturn(null);
    when(userMgr.getUserByUsername("carol"))
        .thenThrow(new ObjectRetrievalFailureException("User", "carol"));

    NfsFileSystemSaveResult result = nfsSystemCtrller.saveFileSystem(nfs);

    assertThat(result.getUnknownReadAllowlistUsernames()).containsExactly("bob");
    assertThat(result.getUnknownWriteAllowlistUsernames()).containsExactly("carol");
    verify(netFilesMgr, atLeastOnce()).saveNfsFileSystem(nfs);
  }

  @Test
  public void saveFileSystem_usernameInBothLists_rejectedAndNotSaved() {
    nfs.setReadAllowlist("alice,carol");
    nfs.setWriteAllowlist("alice,bob");

    IllegalArgumentException ex =
        Assertions.assertThrows(
            IllegalArgumentException.class, () -> nfsSystemCtrller.saveFileSystem(nfs));
    assertThat(ex.getMessage())
        .as("expected error to name the duplicated user, got: " + ex.getMessage())
        .contains("alice");
    verify(netFilesMgr, never()).saveNfsFileSystem(nfs);
  }

  @Test
  public void saveFileSystem_everyoneSentinelInBothLists_isAllowed() {
    // '*' in both lists means 'everyone reads, everyone writes' — a valid configuration,
    // not a duplicate of a named user.
    nfs.setReadAllowlist("*");
    nfs.setWriteAllowlist("*");

    NfsFileSystemSaveResult result = nfsSystemCtrller.saveFileSystem(nfs);

    assertEquals(12L, result.getFileSystemId().longValue());
    verify(netFilesMgr, atLeastOnce()).saveNfsFileSystem(nfs);
  }

  @Test
  public void saveFileSystem_emptyWriteAllowlist_isNobodyAndDoesNotTriggerLookup() {
    // The 'Nobody (read access only)' radio submits an empty string for the write list.
    // parseList returns an empty set, so no lookup is attempted; the value is persisted as-is.
    nfs.setReadAllowlist("alice");
    nfs.setWriteAllowlist("");
    when(userMgr.getUserByUsername("alice")).thenReturn(sysadmin);

    NfsFileSystemSaveResult result = nfsSystemCtrller.saveFileSystem(nfs);

    assertThat(result.getUnknownReadAllowlistUsernames()).isEmpty();
    assertThat(result.getUnknownWriteAllowlistUsernames()).isEmpty();
    verify(netFilesMgr, atLeastOnce()).saveNfsFileSystem(nfs);
  }

  @Test
  public void saveFileSystem_everyoneSentinel_doesNotTriggerLookup() {
    nfs.setReadAllowlist("*");
    nfs.setWriteAllowlist("*");

    NfsFileSystemSaveResult result = nfsSystemCtrller.saveFileSystem(nfs);

    assertThat(result.getUnknownReadAllowlistUsernames()).isEmpty();
    assertThat(result.getUnknownWriteAllowlistUsernames()).isEmpty();
    verify(userMgr, never()).getUserByUsername(Mockito.anyString());
  }

  @Test
  public void saveFileSystemsListFailsForNonSysadmin() throws Exception {
    when(userMgr.getAuthenticatedUserInSession()).thenReturn(otherUser);

    assertThrows(AuthorizationException.class, () -> nfsSystemCtrller.saveFileSystem(nfs));
    verify(netFilesMgr, never()).saveNfsFileSystem(nfs);
  }

  @Test
  public void deleteFileSystem() {
    when(netFilesMgr.deleteNfsFileSystem(12L)).thenReturn(true);
    assertTrue(nfsSystemCtrller.deleteFileSystem(12L));

    when(netFilesMgr.deleteNfsFileSystem(12L)).thenReturn(false);
    assertFalse(nfsSystemCtrller.deleteFileSystem(12L));
  }

  @Test
  public void deleteFileSystemFailsForNonSysadmin() throws Exception {
    when(userMgr.getAuthenticatedUserInSession()).thenReturn(otherUser);

    assertThrows(AuthorizationException.class, () -> nfsSystemCtrller.deleteFileSystem(12L));
    verify(netFilesMgr, never()).deleteNfsFileSystem(Mockito.anyLong());
  }

  @Test
  public void disableFileSystemSendsOnlyTheId() {
    assertTrue(nfsSystemCtrller.disableFileSystem(12L));
    verify(netFilesMgr).disableNfsFileSystem(12L);
    verify(netFilesMgr, never()).saveNfsFileSystem(Mockito.any());
  }

  @Test
  public void disableFileSystemFailsForNonSysadmin() {
    when(userMgr.getAuthenticatedUserInSession()).thenReturn(otherUser);

    assertThrows(AuthorizationException.class, () -> nfsSystemCtrller.disableFileSystem(12L));
    verify(netFilesMgr, never()).disableNfsFileSystem(Mockito.anyLong());
  }
}
