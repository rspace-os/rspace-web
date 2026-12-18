package com.researchspace.model.permissions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.Constants;
import com.researchspace.model.Community;
import com.researchspace.model.Group;
import com.researchspace.model.RoleInGroup;
import com.researchspace.model.User;
import com.researchspace.model.record.Record;
import com.researchspace.model.record.TestFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import org.apache.shiro.authz.Permission;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@Slf4j
public class ConstraintBasedPermissionTest {

  ConstraintBasedPermission userPermission;

  EntityPermission docPermission;

  @BeforeEach
  public void setUp() throws Exception {}

  @AfterEach
  public void tearDown() throws Exception {}

  @Test
  public void testImpliesReturnsTrueIfPermsTheSame() {
    Set<PermissionType> readWRite = setUpPermissions(PermissionType.READ);
    createReadWriteEntityPermssion();
    assertTrue(userPermission.isEnabled());
    assertTrue(userPermission.implies(docPermission));

    // by default will be enabled
    userPermission.setEnabled(false);
    assertFalse(userPermission.implies(docPermission));
  }

  public void createReadWriteEntityPermssion() {
    docPermission = new EntityPermission(PermissionDomain.RECORD, PermissionType.READ);
  }

  @Test
  public void testCompare() {
    userPermission = new ConstraintBasedPermission();
    userPermission.setDomain(PermissionDomain.RECORD);

    ConstraintBasedPermission userPermission2 = new ConstraintBasedPermission();
    userPermission2.setDomain(PermissionDomain.FORM);
    List<ConstraintBasedPermission> toSort = new ArrayList<>();
    // check based on domain
    toSort.add(userPermission2);
    toSort.add(userPermission);
    Collections.sort(toSort);
    assertThat(toSort).element(0).isEqualTo(userPermission);

    // now set domains the same, alter type
    userPermission2.setDomain(PermissionDomain.RECORD);
    userPermission2.addPermissionType(PermissionType.READ);
    userPermission.addPermissionType(PermissionType.WRITE);

    Collections.sort(toSort);
    assertThat(toSort).element(0).isEqualTo(userPermission2);
  }

  @Test
  public void testImpliesReturnsFalseIdNotTestingEntityPermission() {
    Set<PermissionType> readWRite = setUpPermissions();
    createReadWriteEntityPermssion();
    assertFalse(userPermission.implies(userPermission));
  }

  @Test
  public void testPermissionDomainMatch() {
    Set<PermissionType> readWRite = setUpPermissions(PermissionType.READ);
    docPermission = new EntityPermission(PermissionDomain.FORM, PermissionType.READ);
    assertFalse(userPermission.implies(docPermission));

    // can do anything
    userPermission.setDomain(PermissionDomain.ALL);
    assertTrue(userPermission.implies(docPermission));
  }

  @Test
  public void testPermissionTypeMatch() {
    Set<PermissionType> userPermRead = setUpPermissions(PermissionType.READ);
    //		Set<PermissionType> docREquestPerm = createPermissonActionSet(PermissionType.EXPORT);
    docPermission = new EntityPermission(PermissionDomain.RECORD, PermissionType.EXPORT);

    assertFalse(userPermission.implies(docPermission));
    userPermission.addPermissionType(PermissionType.EXPORT);
    assertTrue(userPermission.implies(docPermission));
  }

  @Test
  public void testIdDateRangeMatch() {
    Set<PermissionType> userPermRead = setUpPermissions(PermissionType.READ);
    Set<PermissionType> docREquestPerm = createPermissonActionSet(PermissionType.READ);
    createReadWriteEntityPermssion();

    Set<Long> ids = new HashSet<>();
    ids.add(3L);
    IdConstraint dc = new IdConstraint(ids);
    userPermission.setIdConstraint(dc);
    docPermission.setId(4L); // no match
    assertFalse(userPermission.implies(docPermission));

    docPermission.setId(3L); // matches
    assertTrue(userPermission.implies(docPermission));
  }

  @Test
  public void testPropertyMatch() {
    ConstraintBasedPermission globalCreateUser =
        new ConstraintBasedPermission(PermissionDomain.USER, PermissionType.CREATE);
    ConstraintBasedPermission toCheck =
        new ConstraintBasedPermission(PermissionDomain.USER, PermissionType.CREATE);
    toCheck.addPropertyConstraint(new PropertyConstraint("name", "value"));
    assertTrue(globalCreateUser.implies(toCheck));
    // what about the other way round
    // yes, it matches. both have to dealre property constraints to force a match
    assertTrue(toCheck.implies(globalCreateUser));
  }

  @Test
  public void testPropertyConstraintMatch() {
    Set<PermissionType> userPermRead = setUpPermissions(PermissionType.READ);
    Set<PermissionType> docREquestPerm = createPermissonActionSet(PermissionType.READ);
    createReadWriteEntityPermssion();
    userPermission.addPropertyConstraint(createAPropertyConstraint("ownedBy", "user3"));
    docPermission.addPropertyConstraint(createAPropertyConstraint("ownedBy", "user4"));

    assertFalse(userPermission.implies(docPermission));
    docPermission.addPropertyConstraint(createAPropertyConstraint("ownedBy", "user3"));
    assertTrue(userPermission.implies(docPermission));

    userPermission.addPropertyConstraint(createAPropertyConstraint("other", "otherval"));
    assertTrue(userPermission.implies(docPermission));

    // don't car if document has other properties, we're only comparing properties with the same
    // name
    docPermission.addPropertyConstraint(new PropertyConstraint("docProperty", "value"));
    assertTrue(userPermission.implies(docPermission));
  }

  @Test
  public void testAssignSelfPermissionsToGroup() {
    userPermission = new ConstraintBasedPermission(PermissionDomain.RECORD, PermissionType.READ);
    PropertyConstraintTSS pc = new PropertyConstraintTSS("owner", "${self}");
    pc.uname = "u1";
    userPermission.addPropertyConstraint(pc);

    // add permission to group
    User u1 = new User("u1");
    Group g1 = new Group("g1", u1);
    g1.addMember(u1, RoleInGroup.RS_LAB_ADMIN);
    g1.addPermission(userPermission);

    // create record permission
    Record record = TestFactory.createAnySD();
    record.setOwner(u1);
    RecordPermissionAdapter rpa = new RecordPermissionAdapter(record);
    rpa.setAction(PermissionType.READ);

    assertTrue(u1.isPermitted(rpa, true));
  }

  @Test
  public void testMatchCommunityPermission() {

    User pi = TestFactory.createAnyUserWithRole("pi", Constants.PI_ROLE);
    User admin = TestFactory.createAnyUserWithRole("admini", Constants.ADMIN_ROLE);
    Group g = TestFactory.createAnyGroup(pi, null);
    g.setCommunityId(1L);

    Community comm = new Community();
    comm.addAdmin(admin);
    comm.setUniqueName("comm1");
    comm.addLabGroup(g);
    comm.setId(1L);
    // community admins will have this permission added
    userPermission = new ConstraintBasedPermission(PermissionDomain.RECORD, PermissionType.READ);
    userPermission.setCommunityConstraint(new CommunityConstraint(comm.getId()));
    Record record = TestFactory.createAnySD();
    record.setOwner(pi);
    RecordPermissionAdapter rpa = new RecordPermissionAdapter(record);
    rpa.setAction(PermissionType.READ);
    assertTrue(userPermission.implies(rpa));

    // set community ID to other ID, no match
    comm.setId(2L);
    g.setCommunityId(2L);
    assertFalse(userPermission.implies(rpa));

    comm.addAdmin(admin);
  }

  @ParameterizedTest
  @ValueSource(ints = {123, 124, 125})
  void flatteningPreservesPermissionsAcrossPartitionBoundary(int idsPerAction) {
    List<Permission> permissions = new ArrayList<>();
    for (PermissionType action : List.of(PermissionType.READ, PermissionType.WRITE)) {
      for (int i = 0; i < idsPerAction; i++) {
        ConstraintBasedPermission permission =
            new ConstraintBasedPermission(PermissionDomain.RECORD, action);
        long id = Long.MAX_VALUE - i - (action == PermissionType.WRITE ? idsPerAction : 0);
        permission.setIdConstraint(new IdConstraint(id));
        permissions.add(permission);
      }
    }
    ConstraintBasedPermission unrelated =
        new ConstraintBasedPermission(PermissionDomain.RECORD, PermissionType.RENAME);
    unrelated.setIdConstraint(new IdConstraint(1L));
    permissions.add(unrelated);
    List<Permission> original = new ArrayList<>(permissions);

    new ConstraintPermissionResolver().flattenRecordReadWritePermissions(permissions);

    assertThat(permissions).hasSize(2 * ((idsPerAction + 123) / 124) + 1);
    assertThat(permissions).contains(unrelated);
    for (Permission permission : permissions) {
      assertThat(permission.toString()).hasSizeLessThanOrEqualTo(2500);
    }
    for (int i = 0; i <= idsPerAction * 2; i++) {
      for (PermissionType action :
          List.of(PermissionType.READ, PermissionType.WRITE, PermissionType.RENAME)) {
        EntityPermission requested = new EntityPermission(PermissionDomain.RECORD, action);
        requested.setId(Long.MAX_VALUE - i);
        assertEquals(
            original.stream().anyMatch(permission -> permission.implies(requested)),
            permissions.stream().anyMatch(permission -> permission.implies(requested)),
            "Authorization changed for " + action + " on " + requested.getId());
      }
    }
  }

  @Test
  public void testWriteImpliesReadPErmission() {
    ConstraintBasedPermission userWritePermission =
        new ConstraintBasedPermission(PermissionDomain.RECORD, PermissionType.WRITE);
    docPermission = new EntityPermission(PermissionDomain.RECORD, PermissionType.READ);
    assertTrue(userWritePermission.implies(docPermission));

    // but check that READ sdoesn't imply write
    ConstraintBasedPermission userREADpermission =
        new ConstraintBasedPermission(PermissionDomain.RECORD, PermissionType.READ);
    docPermission = new EntityPermission(PermissionDomain.RECORD, PermissionType.WRITE);
    assertFalse(userREADpermission.implies(docPermission));
  }

  public static PropertyConstraint createAPropertyConstraint(String name, String val) {
    return new PropertyConstraint(name, val);
  }

  public Set<PermissionType> setUpPermissions(PermissionType... pts) {
    Set<PermissionType> readWRite = createPermissonActionSet(pts);
    userPermission = new ConstraintBasedPermission(PermissionDomain.RECORD, readWRite);
    return readWRite;
  }

  public static Set<PermissionType> createPermissonActionSet(PermissionType... pts) {
    Set<PermissionType> rc = new HashSet<>();
    rc.addAll(Arrays.asList(pts));
    return rc;
  }

  @Test
  public void parsedPermissionsWithDifferentIdsHaveDifferentHashCodes() {
    ConstraintPermissionResolver resolver = new ConstraintPermissionResolver();
    Permission first = resolver.resolvePermission("RECORD:WRITE:id=1");
    Permission second = resolver.resolvePermission("RECORD:WRITE:id=2");
    assertNotEquals(first.hashCode(), second.hashCode());
  }

  @Test
  public void equalPermissionsHaveEqualHashCodes() {
    ConstraintPermissionResolver resolver = new ConstraintPermissionResolver();
    Permission parsed = resolver.resolvePermission("RECORD:READ,WRITE:id=3,4");
    Permission parsedAgain = resolver.resolvePermission("RECORD:WRITE,READ:id=4,3");
    ConstraintBasedPermission built =
        new ConstraintBasedPermission(
            PermissionDomain.RECORD, PermissionType.WRITE, PermissionType.READ);
    built.setIdConstraint(new IdConstraint(new HashSet<>(List.of(4L, 3L))));
    for (Permission other : List.of(parsedAgain, built)) {
      assertEquals(parsed, other);
      assertEquals(parsed.hashCode(), other.hashCode());
    }

    ConstraintBasedPermission noIds =
        new ConstraintBasedPermission(PermissionDomain.RECORD, PermissionType.READ);
    ConstraintBasedPermission emptyIds =
        new ConstraintBasedPermission(PermissionDomain.RECORD, PermissionType.READ);
    emptyIds.setIdConstraint(new IdConstraint(Collections.emptySet()));
    assertEquals(noIds, emptyIds);
    assertEquals(noIds.hashCode(), emptyIds.hashCode());
  }

  @Test
  public void hashSetOfManyIdPermissionsFindsEachMember() {
    ConstraintPermissionResolver resolver = new ConstraintPermissionResolver();
    Set<Permission> permissions = new HashSet<>();
    for (long id = 1; id <= 2000; id++) {
      permissions.add(resolver.resolvePermission("RECORD:WRITE:id=" + id));
    }
    assertEquals(2000, permissions.size());
    for (long id = 1; id <= 2000; id++) {
      assertTrue(permissions.contains(resolver.resolvePermission("RECORD:WRITE:id=" + id)));
    }
  }
}
