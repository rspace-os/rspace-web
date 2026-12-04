package com.researchspace.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.researchspace.model.User;
import com.researchspace.model.inventory.Container;
import com.researchspace.testutils.SpringTransactionalTest;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

public class ContainerDaoWorkbenchTest extends SpringTransactionalTest {

  private @Autowired ContainerDao containerDao;

  @Test
  public void workbenchLookupDoesNotFlushPendingChanges() {
    User user = createAndSaveRandomUser();
    Long workbenchId = containerDao.getWorkbenchForUser(user).getId();
    Container listContainer =
        containerDao.save(recordFactory.createListContainer("original name", user));
    sessionFactory.getCurrentSession().flush();
    listContainer.setName("pending name");

    Statistics stats = sessionFactory.getStatistics();
    boolean wasEnabled = stats.isStatisticsEnabled();
    stats.setStatisticsEnabled(true);
    stats.clear();
    try {
      Container workbench = containerDao.getWorkbenchForUser(user);
      assertEquals(0, stats.getFlushCount());
      assertEquals(workbenchId, workbench.getId());
    } finally {
      stats.setStatisticsEnabled(wasEnabled);
    }
  }

  @Test
  public void workbenchCreatedInSameTransactionIsNotDuplicated() {
    User user = createAndSaveRandomUser();
    assertEquals(0L, countWorkbenches(user));

    Container first = containerDao.getWorkbenchForUser(user);
    Container second = containerDao.getWorkbenchForUser(user);
    assertSame(first, second);

    sessionFactory.getCurrentSession().flush();
    assertEquals(1L, countWorkbenches(user));
  }

  private long countWorkbenches(User user) {
    return sessionFactory
        .getCurrentSession()
        .createQuery(
            "select count(c) from Container c where c.containerType = 'WORKBENCH' and"
                + " c.owner = :owner",
            Long.class)
        .setParameter("owner", user)
        .getSingleResult();
  }
}
