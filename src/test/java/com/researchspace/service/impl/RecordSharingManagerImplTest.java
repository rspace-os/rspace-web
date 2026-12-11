package com.researchspace.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.researchspace.auth.PermissionUtils;
import com.researchspace.core.util.ISearchResults;
import com.researchspace.dao.FolderDao;
import com.researchspace.dao.GroupDao;
import com.researchspace.dao.RecordDao;
import com.researchspace.dao.RecordGroupSharingDao;
import com.researchspace.dao.UserDao;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.RecordGroupSharing;
import com.researchspace.model.User;
import com.researchspace.model.dtos.ShareConfigElement;
import com.researchspace.model.field.ErrorList;
import com.researchspace.model.permissions.ConstraintBasedPermission;
import com.researchspace.model.permissions.ConstraintPermissionResolver;
import com.researchspace.model.permissions.DefaultPermissionFactory;
import com.researchspace.model.permissions.IPermissionUtils;
import com.researchspace.model.permissions.PermissionDomain;
import com.researchspace.model.permissions.PermissionFactory;
import com.researchspace.model.permissions.PermissionType;
import com.researchspace.model.record.BaseRecord;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.service.BaseRecordManager;
import com.researchspace.service.CommunicationManager;
import com.researchspace.service.DocumentSharedStateCalculator;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.testutils.TestFactory;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.apache.shiro.authz.AuthorizationException;
import org.apache.shiro.authz.Permission;
import org.apache.shiro.subject.Subject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
public class RecordSharingManagerImplTest { // } extends SpringTransactionalTest {

  private PermissionFactory perFactory = new DefaultPermissionFactory();
  private PermissionUtils permissionUtils = new PermissionUtils();

  @InjectMocks protected RecordSharingManagerImpl recordSharingManager;

  @Mock RecordGroupSharingDao groupshareRecordDao;
  @Mock IPermissionUtils permissnUtils;
  @Mock BaseRecordManager baseRecordManager;
  @Mock FolderDao folderDao;
  @Mock RecordDao recordDao;
  @Mock UserDao userDao;
  @Mock GroupDao grpDao;
  @Mock DocumentSharedStateCalculator docSharedStatusCalculator;
  @Mock CommunicationManager commMgr;
  @Mock MessageSourceUtils messages;

  private Long docId01 = 75567L;
  private Long docId02 = 74205L;
  private Long docId03 = 75633L;

  private RecordGroupSharing rgs;
  private User u;
  private BaseRecord record;

  @BeforeEach
  public void setUp() throws Exception {
    u = new User();
    u.setId(1701L);
    u.setUsername("Test user");

    record = TestFactory.createAnyRecord(u);
    record.setId(docId01);

    rgs = new RecordGroupSharing();
    rgs.setSharee(u);
    rgs.setShared(record);
  }

  private void stubPermissionUpdate() {
    ConstraintBasedPermission cbp =
        perFactory.createIdPermission(PermissionDomain.RECORD, PermissionType.READ, record.getId());
    when(groupshareRecordDao.get(anyLong())).thenReturn(rgs);
    when(permissnUtils.isPermitted(eq(record), eq(PermissionType.SHARE), any())).thenReturn(true);
    when(permissnUtils.findBy(any(), any(), any(), any())).thenReturn(cbp);
    when(permissnUtils.createFromString(anyString()))
        .thenAnswer(
            invocation ->
                permissionUtils.createFromString(invocation.getArgument(0, String.class)));
  }

  @Test
  public void testUserSingleSharedDocChangeFromReadToWrite() {
    stubPermissionUpdate();
    u.addPermission("RECORD:READ:id=" + docId01);
    ErrorList el = recordSharingManager.updatePermissionForRecord(1L, "WRITE", "unused");

    assertEquals(null, el);
    assertThat(u.getPermissions()).hasSize(1);
    ConstraintBasedPermission finalPermission =
        (ConstraintBasedPermission) u.getPermissions().iterator().next();
    assertThat(finalPermission.getActions()).hasSize(1);
    assertEquals(PermissionType.WRITE, finalPermission.getActions().iterator().next());
    assertEquals(finalPermission.getIdConstraint().getId().iterator().next(), record.getId());

    assertThat(rgs.getShared().getSharingACL().getAclElements()).hasSize(1);
    assertEquals(
        "Test user=RECORD:WRITE:",
        rgs.getShared().getSharingACL().getAclElements().get(0).getAsString());
  }

  @Test
  public void updatePermissionRequiresSharePermissionOnSharedRecord() {
    User other = TestFactory.createAnyUser("other");
    when(groupshareRecordDao.get(1L)).thenReturn(rgs);
    when(permissnUtils.findBy(any(), any(), any(), any()))
        .thenReturn(
            perFactory.createIdPermission(PermissionDomain.RECORD, PermissionType.READ, docId01));
    when(userDao.getUserByUsername("other")).thenReturn(other);
    when(permissnUtils.isPermitted(record, PermissionType.SHARE, other)).thenReturn(false);
    when(messages.getMessage(
            "errors.authorization.failure.changeSharePermission", new Object[] {"other", docId01}))
        .thenReturn("refused");
    u.addPermission("RECORD:READ:id=" + docId01);

    AuthorizationException e =
        assertThrows(
            AuthorizationException.class,
            () -> recordSharingManager.updatePermissionForRecord(1L, "WRITE", "other"));
    assertEquals("refused", e.getMessage());

    ConstraintBasedPermission unchanged =
        (ConstraintBasedPermission) u.getPermissions().iterator().next();
    assertEquals(PermissionType.READ, unchanged.getActions().iterator().next());
  }

  @Test
  public void testUserSingleSharedDocChangeFromReadToRead() {
    stubPermissionUpdate();
    u.addPermission("RECORD:READ:id=" + docId01);
    ErrorList el = recordSharingManager.updatePermissionForRecord(1L, "READ", "unused");

    assertEquals(null, el);
    assertThat(u.getPermissions()).hasSize(1);
    ConstraintBasedPermission finalPermission =
        (ConstraintBasedPermission) u.getPermissions().iterator().next();
    assertThat(finalPermission.getActions()).hasSize(1);
    assertEquals(PermissionType.READ, finalPermission.getActions().iterator().next());
    assertEquals(finalPermission.getIdConstraint().getId().iterator().next(), record.getId());

    assertThat(rgs.getShared().getSharingACL().getAclElements()).hasSize(1);
    assertEquals(
        "Test user=RECORD:READ:",
        rgs.getShared().getSharingACL().getAclElements().get(0).getAsString());
  }

  @Test
  public void testUserSingleSharedDocChangeFromEditToRead() {
    stubPermissionUpdate();
    u.addPermission("RECORD:WRITE:id=" + docId01);
    ErrorList el = recordSharingManager.updatePermissionForRecord(1L, "READ", "unused");

    assertEquals(null, el);
    assertThat(u.getPermissions()).hasSize(1);
    ConstraintBasedPermission finalPermission =
        (ConstraintBasedPermission) u.getPermissions().iterator().next();
    assertThat(finalPermission.getActions()).hasSize(1);
    assertEquals(PermissionType.READ, finalPermission.getActions().iterator().next());
    assertEquals(finalPermission.getIdConstraint().getId().iterator().next(), record.getId());

    assertThat(rgs.getShared().getSharingACL().getAclElements()).hasSize(1);
    assertEquals(
        "Test user=RECORD:READ:",
        rgs.getShared().getSharingACL().getAclElements().get(0).getAsString());
  }

  @Test
  public void testUserSingleSharedDocChangeFromEditToEdit() {
    stubPermissionUpdate();
    u.addPermission("RECORD:WRITE:id=" + docId01);
    ErrorList el = recordSharingManager.updatePermissionForRecord(1L, "WRITE", "unused");

    assertEquals(null, el);
    assertThat(u.getPermissions()).hasSize(1);
    ConstraintBasedPermission finalPermission =
        (ConstraintBasedPermission) u.getPermissions().iterator().next();
    assertThat(finalPermission.getActions()).hasSize(1);
    assertEquals(PermissionType.WRITE, finalPermission.getActions().iterator().next());
    assertEquals(finalPermission.getIdConstraint().getId().iterator().next(), record.getId());

    assertThat(rgs.getShared().getSharingACL().getAclElements()).hasSize(1);
    assertEquals(
        "Test user=RECORD:WRITE:",
        rgs.getShared().getSharingACL().getAclElements().get(0).getAsString());
  }

  @Test
  public void testUserTwoSharedDocsChangeOneFromReadToWrite() {
    stubPermissionUpdate();
    u.addPermission("RECORD:READ:id=" + docId01);
    u.addPermission("RECORD:READ:id=" + docId02);
    ErrorList el = recordSharingManager.updatePermissionForRecord(1L, "WRITE", "unused");

    assertEquals(null, el);
    assertThat(u.getPermissions()).hasSize(2);

    boolean readFound = false;
    boolean writeFound = false;

    for (Permission p : u.getPermissions()) {
      ConstraintBasedPermission cbp = (ConstraintBasedPermission) p;
      if (cbp.getActions().iterator().next().equals(PermissionType.WRITE)) {
        writeFound = true;
        assertEquals(cbp.getIdConstraint().getId().iterator().next(), docId01);
      } else if (cbp.getActions().iterator().next().equals(PermissionType.READ)) {
        readFound = true;
        assertEquals(cbp.getIdConstraint().getId().iterator().next(), docId02);
      }
    }

    assertEquals(true, readFound);
    assertEquals(true, writeFound);

    assertThat(rgs.getShared().getSharingACL().getAclElements()).hasSize(1);
    assertEquals(
        "Test user=RECORD:WRITE:",
        rgs.getShared().getSharingACL().getAclElements().get(0).getAsString());
  }

  @Test
  public void testUserTwoSharedDocsChangeOneFromWriteToRead() {
    stubPermissionUpdate();
    u.addPermission("RECORD:WRITE:id=" + docId01);
    u.addPermission("RECORD:READ:id=" + docId02);
    ErrorList el = recordSharingManager.updatePermissionForRecord(1L, "READ", "unused");

    assertEquals(null, el);
    assertThat(u.getPermissions()).hasSize(2);

    boolean readFound = false;
    boolean writeFound = false;
    boolean doc1Found = false;
    boolean doc2Found = false;

    for (Permission p : u.getPermissions()) {
      ConstraintBasedPermission cbp = (ConstraintBasedPermission) p;
      if (cbp.getActions().iterator().next().equals(PermissionType.WRITE)) {
        writeFound = true;
      } else if (cbp.getActions().iterator().next().equals(PermissionType.READ)) {
        readFound = true;
        if (cbp.getIdConstraint().getId().iterator().next().equals(docId01)) {
          doc1Found = true;
        } else if (cbp.getIdConstraint().getId().iterator().next().equals(docId02)) {
          doc2Found = true;
        }
      }
    }

    assertEquals(true, readFound);
    assertEquals(false, writeFound);
    assertEquals(true, doc1Found);
    assertEquals(true, doc2Found);

    assertThat(rgs.getShared().getSharingACL().getAclElements()).hasSize(1);
    assertEquals(
        "Test user=RECORD:READ:",
        rgs.getShared().getSharingACL().getAclElements().get(0).getAsString());
  }

  @Test
  public void threeIdsInOnePermChangeOneKeepsOtherTwo() {
    stubPermissionUpdate();
    u.addPermission("RECORD:READ:id=" + docId01 + "," + docId02 + "," + docId03);
    ErrorList el = recordSharingManager.updatePermissionForRecord(1L, "WRITE", "unused");

    assertEquals(null, el);
    Set<String> expected =
        Set.of(
            "RECORD:READ:id=" + docId02, "RECORD:READ:id=" + docId03, "RECORD:WRITE:id=" + docId01);
    assertThat(u.getPermissions())
        .extracting(p -> ((ConstraintBasedPermission) p).getString())
        .containsExactlyInAnyOrderElementsOf(expected);
    Set<String> persisted = ReflectionTestUtils.invokeMethod(u, "getPermissionStrings");
    assertEquals(expected, persisted);
  }

  @Test
  public void threeIdsInOnePermKeepOtherConstraintsOnRetainedIds() {
    stubPermissionUpdate();
    u.addPermission(
        "RECORD:READ:id=" + docId01 + "," + docId02 + "," + docId03 + "&property_owner=someone");
    ErrorList el = recordSharingManager.updatePermissionForRecord(1L, "WRITE", "unused");

    assertEquals(null, el);
    List<ConstraintBasedPermission> retained =
        u.getPermissions().stream()
            .map(ConstraintBasedPermission.class::cast)
            .filter(p -> p.getActions().contains(PermissionType.READ))
            .toList();
    assertThat(retained)
        .extracting(ConstraintBasedPermission::getString)
        .containsExactlyInAnyOrder(
            "RECORD:READ:id=" + docId02 + "&property_owner=someone",
            "RECORD:READ:id=" + docId03 + "&property_owner=someone");
    assertNotSame(
        retained.get(0).getPropertyConstraints(), retained.get(1).getPropertyConstraints());
  }

  @Test
  public void threeIdsInOnePermKeepDisabledStateOnRetainedIds() {
    stubPermissionUpdate();
    ConstraintBasedPermission disabled =
        new ConstraintPermissionResolver()
            .resolvePermission("RECORD:READ:id=" + docId01 + "," + docId02 + "," + docId03);
    disabled.setEnabled(false);
    u.addPermission(disabled);
    ErrorList el = recordSharingManager.updatePermissionForRecord(1L, "WRITE", "unused");

    assertEquals(null, el);
    List<ConstraintBasedPermission> retained =
        u.getPermissions().stream()
            .map(ConstraintBasedPermission.class::cast)
            .filter(p -> p.getActions().contains(PermissionType.READ))
            .toList();
    assertThat(retained).hasSize(2).noneMatch(ConstraintBasedPermission::isEnabled);
  }

  // The following four tests ("test...TwoIDsInOnePerm") test for the issue
  // in which if a permission existed on a user in the form, e.g, "READ:id=12,34"
  // then the permissions would not update correctly.
  @Test
  public void testUserTwoSharedDocsChangeOneFromReadToWriteTwoIDsInOnePerm() {
    stubPermissionUpdate();
    u.addPermission("RECORD:READ:id=" + docId02 + "," + docId01);
    ErrorList el = recordSharingManager.updatePermissionForRecord(1L, "WRITE", "unused");

    assertEquals(null, el);
    assertThat(u.getPermissions()).hasSize(2);

    boolean readFound = false;
    boolean writeFound = false;

    for (Permission p : u.getPermissions()) {
      ConstraintBasedPermission cbp = (ConstraintBasedPermission) p;
      if (cbp.getActions().iterator().next().equals(PermissionType.WRITE)) {
        writeFound = true;
        assertEquals(cbp.getIdConstraint().getId().iterator().next(), docId01);
      } else if (cbp.getActions().iterator().next().equals(PermissionType.READ)) {
        readFound = true;
        assertEquals(cbp.getIdConstraint().getId().iterator().next(), docId02);
      }
    }

    assertEquals(true, readFound);
    assertEquals(true, writeFound);

    assertThat(rgs.getShared().getSharingACL().getAclElements()).hasSize(1);
    assertEquals(
        "Test user=RECORD:WRITE:",
        rgs.getShared().getSharingACL().getAclElements().get(0).getAsString());
  }

  @Test
  public void testUserTwoSharedDocsChangeOneFromReadToReadTwoIDsInOnePerm() {
    stubPermissionUpdate();
    u.addPermission("RECORD:READ:id=" + docId02 + "," + docId01);
    ErrorList el = recordSharingManager.updatePermissionForRecord(1L, "READ", "unused");

    assertEquals(null, el);
    assertThat(u.getPermissions()).hasSize(2);

    boolean readFound = false;
    boolean writeFound = false;
    boolean doc1Found = false;
    boolean doc2Found = false;

    for (Permission p : u.getPermissions()) {
      ConstraintBasedPermission cbp = (ConstraintBasedPermission) p;
      if (cbp.getActions().iterator().next().equals(PermissionType.WRITE)) {
        writeFound = true;
      } else if (cbp.getActions().iterator().next().equals(PermissionType.READ)) {
        readFound = true;
        if (cbp.getIdConstraint().getId().iterator().next().equals(docId01)) {
          doc1Found = true;
        } else if (cbp.getIdConstraint().getId().iterator().next().equals(docId02)) {
          doc2Found = true;
        }
      }
    }

    assertEquals(true, readFound);
    assertEquals(false, writeFound);
    assertEquals(true, doc1Found);
    assertEquals(true, doc2Found);

    assertThat(rgs.getShared().getSharingACL().getAclElements()).hasSize(1);
    assertEquals(
        "Test user=RECORD:READ:",
        rgs.getShared().getSharingACL().getAclElements().get(0).getAsString());
  }

  @Test
  public void testUserTwoSharedDocsChangeOneFromWriteToReadTwoIDsInOnePerm() {
    stubPermissionUpdate();
    u.addPermission("RECORD:WRITE:id=" + docId02 + "," + docId01);
    ErrorList el = recordSharingManager.updatePermissionForRecord(1L, "READ", "unused");

    assertEquals(null, el);
    assertThat(u.getPermissions()).hasSize(2);

    boolean readFound = false;
    boolean writeFound = false;

    for (Permission p : u.getPermissions()) {
      ConstraintBasedPermission cbp = (ConstraintBasedPermission) p;
      if (cbp.getActions().iterator().next().equals(PermissionType.WRITE)) {
        writeFound = true;
        assertEquals(cbp.getIdConstraint().getId().iterator().next(), docId02);
      } else if (cbp.getActions().iterator().next().equals(PermissionType.READ)) {
        readFound = true;
        assertEquals(cbp.getIdConstraint().getId().iterator().next(), docId01);
      }
    }

    assertEquals(true, readFound);
    assertEquals(true, writeFound);

    assertThat(rgs.getShared().getSharingACL().getAclElements()).hasSize(1);
    assertEquals(
        "Test user=RECORD:READ:",
        rgs.getShared().getSharingACL().getAclElements().get(0).getAsString());
  }

  @Test
  public void testUserTwoSharedDocsChangeOneFromWriteToWriteTwoIDsInOnePerm() {
    stubPermissionUpdate();
    u.addPermission("RECORD:WRITE:id=" + docId02 + "," + docId01);
    ErrorList el = recordSharingManager.updatePermissionForRecord(1L, "WRITE", "unused");

    assertEquals(null, el);
    assertThat(u.getPermissions()).hasSize(2);

    boolean readFound = false;
    boolean writeFound = false;
    boolean doc1Found = false;
    boolean doc2Found = false;

    for (Permission p : u.getPermissions()) {
      ConstraintBasedPermission cbp = (ConstraintBasedPermission) p;
      if (cbp.getActions().iterator().next().equals(PermissionType.READ)) {
        readFound = true;
      } else if (cbp.getActions().iterator().next().equals(PermissionType.WRITE)) {
        writeFound = true;
        if (cbp.getIdConstraint().getId().iterator().next().equals(docId01)) {
          doc1Found = true;
        } else if (cbp.getIdConstraint().getId().iterator().next().equals(docId02)) {
          doc2Found = true;
        }
      }
    }

    assertEquals(false, readFound);
    assertEquals(true, writeFound);
    assertEquals(true, doc1Found);
    assertEquals(true, doc2Found);

    assertThat(rgs.getShared().getSharingACL().getAclElements()).hasSize(1);
    assertEquals(
        "Test user=RECORD:WRITE:",
        rgs.getShared().getSharingACL().getAclElements().get(0).getAsString());
  }

  // Test that when we start with multiple permissions, as when
  // coming from an RSpace running with the existing bug, that
  // we can correctly clear up the permissions
  @Test
  public void testUserThreeSharedDocsChangeOneFromReadToWrite() {
    stubPermissionUpdate();
    u.addPermission("RECORD:WRITE:id=" + docId01);
    u.addPermission("RECORD:WRITE:id=" + docId01);
    u.addPermission("RECORD:WRITE:id=" + docId01);
    u.addPermission("RECORD:WRITE:id=" + docId01);
    u.addPermission("RECORD:WRITE:id=" + docId02);
    u.addPermission("RECORD:WRITE:id=" + docId03);
    u.addPermission("RECORD:READ:id=" + docId01);
    u.addPermission("RECORD:READ:id=" + docId02);
    u.addPermission("RECORD:READ:id=" + docId03);
    ErrorList el = recordSharingManager.updatePermissionForRecord(1L, "READ", "unused");

    assertEquals(null, el);
    assertThat(u.getPermissions()).hasSize(5);

    boolean readFound = false;
    boolean writeFound = false;
    boolean doc1FoundRead = false;
    boolean doc2FoundRead = false;
    boolean doc3FoundRead = false;
    boolean doc1FoundWrite = false;
    boolean doc2FoundWrite = false;
    boolean doc3FoundWrite = false;

    for (Permission p : u.getPermissions()) {
      ConstraintBasedPermission cbp = (ConstraintBasedPermission) p;
      if (cbp.getActions().iterator().next().equals(PermissionType.WRITE)) {
        writeFound = true;
        if (cbp.getIdConstraint().getId().iterator().next().equals(docId01)) {
          doc1FoundWrite = true;
        } else if (cbp.getIdConstraint().getId().iterator().next().equals(docId02)) {
          doc2FoundWrite = true;
        } else if (cbp.getIdConstraint().getId().iterator().next().equals(docId03)) {
          doc3FoundWrite = true;
        }
      } else if (cbp.getActions().iterator().next().equals(PermissionType.READ)) {
        readFound = true;
        if (cbp.getIdConstraint().getId().iterator().next().equals(docId01)) {
          doc1FoundRead = true;
        } else if (cbp.getIdConstraint().getId().iterator().next().equals(docId02)) {
          doc2FoundRead = true;
        } else if (cbp.getIdConstraint().getId().iterator().next().equals(docId03)) {
          doc3FoundRead = true;
        }
      }
    }

    assertEquals(true, readFound);
    assertEquals(true, writeFound);
    assertEquals(true, doc1FoundRead);
    assertEquals(true, doc2FoundRead);
    assertEquals(true, doc3FoundRead);
    assertEquals(false, doc1FoundWrite);
    assertEquals(true, doc2FoundWrite);
    assertEquals(true, doc3FoundWrite);
  }

  @Test
  public void testRetrieveSharesForListOfRecordIds() {
    when(baseRecordManager.get(docId01, u)).thenReturn(record);
    when(groupshareRecordDao.getRecordGroupSharingsForRecordIds(List.of(docId01)))
        .thenReturn(List.of(rgs));
    ISearchResults<RecordGroupSharing> shares =
        recordSharingManager.listSharesForRecordsAndUser(
            List.of(docId01), new PaginationCriteria<>(), u);
    assertEquals(1, shares.getHits().intValue());
  }

  @Test
  public void unsharingNotifiesShareeToRefreshPermissionsCache() {
    // the sharee's Shiro authorisation cache still grants RECORD:READ after an
    // unshare; without a notification it serves stale permissions (and e.g. the
    // link card's "No access" pill) until the server restarts
    User alice = TestFactory.createAnyUser("alice");
    alice.setId(7L);
    User bob = TestFactory.createAnyUser("bob");
    bob.setId(8L);
    StructuredDocument doc = TestFactory.createAnySDForUser(TestFactory.createAnyForm(), alice);
    doc.setId(docId02);

    Subject subject = Mockito.mock(Subject.class);
    when(subject.getPrincipal()).thenReturn("alice");
    ShiroTestUtils shiroUtils = new ShiroTestUtils();
    shiroUtils.setSubject(subject);
    try {
      RecordGroupSharing bobShare = new RecordGroupSharing();
      bobShare.setSharee(bob);
      bobShare.setShared(doc);
      when(recordDao.getSafeNull(docId02)).thenReturn(Optional.of(doc));
      when(userDao.get(8L)).thenReturn(bob);
      when(userDao.getUserByUsername("alice")).thenReturn(alice);
      when(docSharedStatusCalculator.canShare(bob, doc, alice)).thenReturn(false);
      when(permissnUtils.isPermitted(doc, PermissionType.SHARE, alice)).thenReturn(true);
      when(permissnUtils.createFromString("read")).thenReturn(PermissionType.READ);
      when(groupshareRecordDao.findByRecordAndUserOrGroup(8L, docId02))
          .thenReturn(Optional.of(bobShare));
      when(folderDao.getUserSharedFolder(bob)).thenReturn(null);

      ShareConfigElement cfg = new ShareConfigElement();
      cfg.setUserId(8L);
      cfg.setOperation("read");
      recordSharingManager.unshareRecord(alice, docId02, new ShareConfigElement[] {cfg});

      Mockito.verify(permissnUtils).notifyUserOrGroupToRefreshCache(bob);
    } finally {
      shiroUtils.clearSubject();
    }
  }
}
