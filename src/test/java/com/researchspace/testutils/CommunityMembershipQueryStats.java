package com.researchspace.testutils;

import java.util.Arrays;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * SQL counts of one action: executions of the community member COUNT and SELECT queries run by
 * {@code UserDaoHibernate.listUsersInCommunity}, and all prepared statements.
 */
public record CommunityMembershipQueryStats(
    long communityCountQueries, long communityMemberQueries, long preparedStatements) {

  private static final String COMMUNITY_JOIN = "inner join g.communities c";

  /** Runs the action with Hibernate statistics enabled and returns its SQL counts. */
  public static CommunityMembershipQueryStats measure(
      SessionFactory sessionFactory, Runnable action) {
    sessionFactory.getCurrentSession().flush();
    Statistics stats = sessionFactory.getStatistics();
    boolean wasEnabled = stats.isStatisticsEnabled();
    stats.clear();
    stats.setStatisticsEnabled(true);
    try {
      action.run();
      return new CommunityMembershipQueryStats(
          executions(stats, "select count"),
          executions(stats, "select distinct u"),
          stats.getPrepareStatementCount());
    } finally {
      stats.setStatisticsEnabled(wasEnabled);
    }
  }

  /** As {@link #measure}, with a fresh HTTP request bound to the thread for the action. */
  public static CommunityMembershipQueryStats measureInRequest(
      SessionFactory sessionFactory, Runnable action) {
    RequestContextHolder.setRequestAttributes(
        new ServletRequestAttributes(new MockHttpServletRequest()));
    try {
      return measure(sessionFactory, action);
    } finally {
      RequestContextHolder.resetRequestAttributes();
    }
  }

  private static long executions(Statistics stats, String queryPrefix) {
    return Arrays.stream(stats.getQueries())
        .filter(q -> q.contains(COMMUNITY_JOIN) && q.trim().startsWith(queryPrefix))
        .mapToLong(q -> stats.getQueryStatistics(q).getExecutionCount())
        .sum();
  }
}
