package com.researchspace.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.researchspace.model.Group;
import com.researchspace.model.GroupType;
import com.researchspace.model.User;
import com.researchspace.testutils.SpringTransactionalTest;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

public class DefaultGroupCreationStrategyTest extends SpringTransactionalTest {

  private @Autowired IGroupCreationStrategy strategy;

  @Test
  public void testCreateAndSaveGroupUserUserGroupTypeUserArray() {

    User pi = createAndSaveAPi();
    User grpMember = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(pi, grpMember);
    logoutAndLoginAs(pi);
    Group grp = strategy.createAndSaveGroup(pi, pi, GroupType.LAB_GROUP, grpMember, pi);
    assertThat(grpMgr.getGroupEventsForGroup(pi, grp)).hasSize(2);
  }

  @Test
  public void saveNewGroupRejectsAGroupThatAlreadyHasAnId() {
    User admin = createAndSaveRandomUser();
    Group existing = new Group();
    existing.setId(1L);

    assertThrows(
        IllegalArgumentException.class, () -> strategy.saveNewGroup(existing, admin, List.of()));
  }
}
