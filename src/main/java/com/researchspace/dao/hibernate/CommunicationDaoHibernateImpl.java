package com.researchspace.dao.hibernate;

import com.researchspace.core.util.ISearchResults;
import com.researchspace.core.util.SearchResultsImpl;
import com.researchspace.core.util.SortOrder;
import com.researchspace.dao.CommunicationDao;
import com.researchspace.dao.GenericDaoHibernate;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.User;
import com.researchspace.model.comms.Communication;
import com.researchspace.model.comms.CommunicationStatus;
import com.researchspace.model.comms.CommunicationTarget;
import com.researchspace.model.comms.GroupMessageOrRequest;
import com.researchspace.model.comms.MessageOrRequest;
import com.researchspace.model.comms.MessageType;
import com.researchspace.model.comms.Notification;
import com.researchspace.model.comms.NotificationType;
import com.researchspace.model.comms.RequestCompletionVotingPolicy;
import com.researchspace.model.comms.ShareRecordMessageOrRequest;
import com.researchspace.model.comms.UnanimousVotingRequestCompletionUpdatePolicy;
import com.researchspace.model.dtos.MessageTypeFilter;
import com.researchspace.model.dtos.NotificationStatus;
import com.researchspace.model.record.BaseRecord;
import com.researchspace.model.sort.CommunicationSort;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.hibernate.Session;
import org.hibernate.query.Query;
import org.springframework.stereotype.Repository;

/** CommunicationDAO (Data Access Object) implementation to retrieve/update communications. */
@Repository("communicationDao")
public class CommunicationDaoHibernateImpl extends GenericDaoHibernate<Communication, Long>
    implements CommunicationDao {
  public CommunicationDaoHibernateImpl() {
    super(Communication.class);
  }

  // COMMUNICATION_TARGET table not aliased by client code, the CT alias will be prepended to any
  // order-by criteria passed in by client code
  private static final String COMMUNICATION_TARGET_ALIAS = "ct";

  static final Set<CommunicationStatus> TERMINATED_STATES =
      EnumSet.of(
          CommunicationStatus.CANCELLED,
          CommunicationStatus.REJECTED,
          CommunicationStatus.COMPLETED);

  public ISearchResults<MessageOrRequest> getSentRequests(
      User user, PaginationCriteria<MessageOrRequest> pgCrit) {

    // 1st query - retrieve ids, correct ordered
    Session session = getSession();
    String orderBy = buildOrderBy(pgCrit, "mor");
    String hql =
        "select distinct mor.id from MessageOrRequest mor "
            + "join mor.originator originator "
            + "where mor.status not in :terminatedStates "
            + "and mor.messageType <> :simpleMessage "
            + "and originator.id = :originatorId"
            + orderBy;
    List<Long> ids =
        session
            .createQuery(hql, Long.class)
            .setParameterList("terminatedStates", TERMINATED_STATES)
            .setParameter("simpleMessage", MessageType.SIMPLE_MESSAGE)
            .setParameter("originatorId", user.getId())
            .list();

    return findPageOfMessageOrRequestForIds(ids, pgCrit);
  }

  @Override
  public ISearchResults<MessageOrRequest> getActiveRequestsAndMessagesForUser(
      User user, PaginationCriteria<CommunicationTarget> pgCrit, MessageTypeFilter filter) {

    if (filter == null) {
      filter = MessageTypeFilter.ALL_TYPES;
    }

    // 1st query (applies order criteria)
    List<Long> ids = getActiveMessageOrRequestDistinctCTIds(user, filter, pgCrit);
    return findPageOfMessageOrRequestForIds(ids, pgCrit);
  }

  private ISearchResults<MessageOrRequest> findPageOfMessageOrRequestForIds(
      List<Long> ids, PaginationCriteria<?> pgCrit) {

    // no need to search if there are no results
    if (ids.isEmpty()) {
      return createEmptyResults(pgCrit);
    }

    // retrieve page of requests
    List<Long> pageOfIds = getPageFromIdList(ids, pgCrit);
    List<MessageOrRequest> pageOfMessageOrRequests =
        getSession()
            .createQuery("from MessageOrRequest where id in :ids", MessageOrRequest.class)
            .setParameterList("ids", pageOfIds)
            .list();
    // re-apply ids ordering
    pageOfMessageOrRequests.sort(Comparator.comparing(mor -> pageOfIds.indexOf(mor.getId())));
    initMessageOrRequestProperties(pageOfMessageOrRequests);

    return new SearchResultsImpl<>(pageOfMessageOrRequests, pgCrit, ids.size());
  }

  @Override
  public ISearchResults<MessageOrRequest> getActiveRequestsAndMessagesForUser(
      User user, PaginationCriteria<CommunicationTarget> pgCrit) {
    return getActiveRequestsAndMessagesForUser(
        user, pgCrit, MessageTypeFilter.DEFAULT_MESSAGE_LISTING);
  }

  @Override
  public ISearchResults<Notification> getNewNotificationsForUser(
      User user, PaginationCriteria<CommunicationTarget> pgCrit) {

    // 1st query (applies order criteria)
    List<Long> ids = getNewNotificationDistinctCTIds(user, pgCrit);

    // No need to retrieve results if there are no results
    if (ids.isEmpty()) {
      return createEmptyResults(pgCrit);
    }

    // 2nd query, retrieve the notifications
    List<Long> pageOfIds = getPageFromIdList(ids, pgCrit);
    List<Notification> notifications =
        getSession()
            .createQuery("from Notification where id in :ids", Notification.class)
            .setParameterList("ids", pageOfIds)
            .list();
    // re-apply ids ordering
    notifications.sort(Comparator.comparing(n -> pageOfIds.indexOf(n.getId())));
    return new SearchResultsImpl<>(notifications, pgCrit, ids.size());
  }

  @Override
  public int getUnreadNotificationCount(Long userId) {
    return Math.toIntExact(
        getSession()
            .createQuery(
                "select count(distinct n.id) from Notification n "
                    + "join n.recipients ct join ct.recipient recipient "
                    + "join n.originator originator "
                    + "where ct.status = :status and recipient.id = :userId",
                Long.class)
            .setParameter("status", CommunicationStatus.NEW)
            .setParameter("userId", userId)
            .uniqueResult());
  }

  @Override
  public NotificationStatus getNotificationStatus(User user) {
    int notificationCount = getUnreadNotificationCount(user.getId());
    Map<MessageType, Long> activeCounts = countActiveMessageOrRequestsByType(user);
    int messageCount = sumCounts(activeCounts, MessageTypeFilter.DEFAULT_MESSAGE_LISTING);
    int specialMessageCount = sumCounts(activeCounts, MessageTypeFilter.SPECIAL_MESSAGE_LISTING);
    return new NotificationStatus(notificationCount, messageCount, specialMessageCount);
  }

  /**
   * Counts, per message type, the rows {@link #getActiveMessageOrRequestDistinctCTIds} would return
   * without a type filter. Each message has one type, so the standard and special totals are sums
   * of these counts and need only this one query.
   */
  private Map<MessageType, Long> countActiveMessageOrRequestsByType(User user) {
    List<Object[]> rows =
        getSession()
            .createQuery(
                "select mor.messageType, count(distinct mor.id) from MessageOrRequest mor "
                    + "join mor.recipients ct join ct.recipient recipient "
                    + "join mor.originator originator "
                    + "where ct.status not in :terminatedStates "
                    + "and recipient.id = :userId "
                    + "group by mor.messageType",
                Object[].class)
            .setParameterList("terminatedStates", TERMINATED_STATES)
            .setParameter("userId", user.getId())
            .getResultList();
    Map<MessageType, Long> counts = new EnumMap<>(MessageType.class);
    for (Object[] row : rows) {
      counts.put((MessageType) row[0], (Long) row[1]);
    }
    return counts;
  }

  private static int sumCounts(Map<MessageType, Long> counts, MessageTypeFilter filter) {
    return Math.toIntExact(
        filter.getWantedTypes().stream().mapToLong(type -> counts.getOrDefault(type, 0L)).sum());
  }

  @Override
  public CommunicationTarget updateStatus(
      Long userId, Long requestId, CommunicationStatus newStatus, String optionalMessage) {

    Query<CommunicationTarget> query =
        getSession()
            .createQuery(
                "from CommunicationTarget where recipient.id=:recipientId and"
                    + " communication.id=:requestId",
                CommunicationTarget.class);
    query.setParameter("recipientId", userId);
    query.setParameter("requestId", requestId);

    CommunicationTarget ct = query.uniqueResult();
    ct.setStatus(newStatus);
    ct.setLastStatusUpdate(new Date());
    // this just overwrites, may need to extend
    ct.setLastStatusUpdateMessage(optionalMessage);

    // update request status anyway
    MessageOrRequest mor =
        getSession()
            .createQuery("from MessageOrRequest where id = :id", MessageOrRequest.class)
            .setParameter("id", ct.getCommunication().getId())
            .uniqueResult();
    if (mor != null) {
      if (newStatus.isTerminated()) {
        RequestCompletionVotingPolicy completionPolicy = getCompletionPolicy();
        completionPolicy.voteCompleted(ct);
      } else {
        mor.setStatus(newStatus);
      }
    }
    return ct;
  }

  public boolean findExistingNotificationFor(
      User originator, NotificationType type, BaseRecord record, Set<String> potentialTargets) {
    Session session = getSession();
    StringBuilder hql =
        new StringBuilder(
            "select ct.id from Notification n join n.recipients ct "
                + "where ct.status = :status "
                + "and n.notificationType = :type "
                + "and n.originator.id = :originatorId");
    if (record != null) {
      hql.append(" and n.record.id = :recordId");
    }
    Query<Long> query =
        session
            .createQuery(hql.toString(), Long.class)
            .setParameter("status", CommunicationStatus.NEW)
            .setParameter("type", type)
            .setParameter("originatorId", originator.getId())
            .setMaxResults(1);
    if (record != null) {
      query.setParameter("recordId", record.getId());
    }
    return !query.list().isEmpty();
  }

  @Override
  public int markAllNotificationsAsRead(String subjectUserName, Date before) {
    String jpql =
        "UPDATE CommunicationTarget ct SET ct.status = :status, ct.lastStatusUpdate ="
            + " :lastStatusUpdate WHERE ct.status <> :completedStatus AND ct.id IN (SELECT ct.id"
            + " FROM CommunicationTarget ct JOIN ct.recipient r JOIN ct.communication c WHERE"
            + " r.username = :subjectUserName AND c.creationTime <= :before AND TYPE(c) ="
            + " :notificationType)";

    return getSession()
        .createMutationQuery(jpql)
        .setParameter("status", CommunicationStatus.COMPLETED)
        .setParameter("lastStatusUpdate", new Date())
        .setParameter("subjectUserName", subjectUserName)
        .setParameter("before", before)
        .setParameter("notificationType", Notification.class)
        .setParameter("completedStatus", CommunicationStatus.COMPLETED)
        .executeUpdate();
  }

  public int deleteReadNotificationsOlderThanDate(Date olderThan) {
    List<Long> notificationIds = findNotificationsForDeletion(olderThan);

    if (notificationIds.isEmpty()) {
      return 0;
    }

    // delete all CommunicationTargets associated with deletable Notifications
    String deleteTargetsJpql =
        "DELETE FROM CommunicationTarget ct WHERE ct.communication.id IN :notificationIds";
    getSession()
        .createQuery(deleteTargetsJpql)
        .setParameter("notificationIds", notificationIds)
        .executeUpdate();

    // delete the Notifications themselves
    String deleteNotificationsJpql = "DELETE FROM Notification n WHERE n.id IN :notificationIds";
    return getSession()
        .createQuery(deleteNotificationsJpql)
        .setParameter("notificationIds", notificationIds)
        .executeUpdate();
  }

  private List<Long> findNotificationsForDeletion(Date olderThan) {
    // notifications can be deleted when all recipients (CommunicationTargets) have marked as read
    String jpql =
        "SELECT n.id FROM Notification n "
            + "WHERE NOT EXISTS (SELECT ct FROM CommunicationTarget ct "
            + "                 WHERE ct.communication = n "
            + "                 AND ct.status <> :completedStatus) "
            + "AND EXISTS (SELECT ct FROM CommunicationTarget ct "
            + "           WHERE ct.communication = n "
            + "           AND ct.status = :completedStatus "
            + "           AND ct.lastStatusUpdate < :olderThan)";

    return getSession()
        .createQuery(jpql, Long.class)
        .setParameter("completedStatus", CommunicationStatus.COMPLETED)
        .setParameter("olderThan", olderThan)
        .getResultList();
  }

  public ISearchResults<MessageOrRequest> getAllSentAndReceivedSimpleMessagesForUser(
      User user, PaginationCriteria<CommunicationTarget> pgCrit) {

    // 1st query - retrieve ids, correctly ordered
    String orderBy = buildOrderBy(pgCrit, COMMUNICATION_TARGET_ALIAS);
    String hql =
        "select distinct mor.id from MessageOrRequest mor "
            + "join mor.recipients ct "
            + "join ct.recipient recipient "
            + "join mor.originator originator "
            + "where (recipient.id = :userId or originator.id = :userId) "
            + "and mor.messageType = :messageType"
            + orderBy;
    List<Long> ids =
        getSession()
            .createQuery(hql, Long.class)
            .setParameter("userId", user.getId())
            .setParameter("messageType", MessageType.SIMPLE_MESSAGE)
            .list();

    // no need to retrieve results if there are no results
    if (ids.isEmpty()) {
      return createEmptyResults(pgCrit);
    }

    // 2nd query
    List<Long> pageIds = getPageFromIdList(ids, pgCrit);
    List<MessageOrRequest> allSimpleMessages =
        getSession()
            .createQuery(
                "from MessageOrRequest where messageType = :messageType and id in :ids",
                MessageOrRequest.class)
            .setParameter("messageType", MessageType.SIMPLE_MESSAGE)
            .setParameterList("ids", pageIds)
            .list();
    // re-apply ordering from ids page
    allSimpleMessages.sort(Comparator.comparing(mor -> pageIds.indexOf(mor.getId())));
    initMessageOrRequestProperties(allSimpleMessages);

    return new SearchResultsImpl<>(allSimpleMessages, pgCrit, ids.size());
  }

  @Override
  public List<GroupMessageOrRequest> getGroupMessageByGroupId(Long groupId) {
    return getSession()
        .createQuery(
            "from GroupMessageOrRequest req where req.group.id=:id", GroupMessageOrRequest.class)
        .setParameter("id", groupId)
        .list();
  }

  @Override
  public List<ShareRecordMessageOrRequest> getShareRecordRequestsByUserId(Long userId) {
    return getSession()
        .createQuery(
            "from ShareRecordMessageOrRequest req where req.originator.id=:id",
            ShareRecordMessageOrRequest.class)
        .setParameter("id", userId)
        .list();
  }

  public Optional<Communication> getWithTargets(Long commId) {
    MessageOrRequest comm =
        (MessageOrRequest)
            getSession()
                .createQuery(
                    "from MessageOrRequest comm left join fetch comm.recipients where comm.id=:id")
                .setParameter("id", commId)
                .uniqueResult();
    if (comm == null) {
      return Optional.ofNullable(getNotificationWithTargets(commId));
    }
    return Optional.ofNullable(comm);
  }

  private Notification getNotificationWithTargets(Long commId) {
    Notification comm =
        getSession()
            .createQuery(
                "from Notification comm left join fetch comm.recipients where comm.id=:id",
                Notification.class)
            .setParameter("id", commId)
            .uniqueResult();
    return comm;
  }

  private RequestCompletionVotingPolicy getCompletionPolicy() {
    return new UnanimousVotingRequestCompletionUpdatePolicy(); // default
  }

  // Returns empty list so generics not needed
  private static <T> ISearchResults<T> createEmptyResults(PaginationCriteria<?> pgCrit) {
    return new SearchResultsImpl<>(Collections.emptyList(), pgCrit, 0);
  }

  private void initMessageOrRequestProperties(List<MessageOrRequest> mors) {
    for (MessageOrRequest mor : mors) {
      if (mor.getPrevious() != null) {
        mor.getPrevious().getPriority(); // initialize
      }
      // RSPAC-1455. global messages have all users as recipients; initializing this collection
      // loads all users, to be avoided!
      if (!MessageType.GLOBAL_MESSAGE.equals(mor.getMessageType())) {
        mor.getRecipients().size(); // initialize
      }
    }
  }

  private List<Long> getNewNotificationDistinctCTIds(
      User user, PaginationCriteria<CommunicationTarget> pgCrit) {

    String orderBy = buildOrderBy(pgCrit, COMMUNICATION_TARGET_ALIAS);
    String hql =
        "select distinct n.id from Notification n "
            + "join n.recipients ct "
            + "join ct.recipient recipient "
            + "join n.originator originator "
            + "where ct.status = :status and recipient.id = :userId"
            + orderBy;
    return getSession()
        .createQuery(hql, Long.class)
        .setParameter("status", CommunicationStatus.NEW)
        .setParameter("userId", user.getId())
        .list();
  }

  private List<Long> getActiveMessageOrRequestDistinctCTIds(
      User user, MessageTypeFilter filter, PaginationCriteria<CommunicationTarget> pgCrit) {

    String orderBy = buildOrderBy(pgCrit, COMMUNICATION_TARGET_ALIAS);
    StringBuilder hql =
        new StringBuilder(
            "select distinct mor.id from MessageOrRequest mor "
                + "join mor.recipients ct "
                + "join ct.recipient recipient "
                + "join mor.originator originator "
                + "where ct.status not in :terminatedStates "
                + "and recipient.id = :userId");
    if (filter != null) {
      hql.append(" and mor.messageType in :messageTypes");
    }
    hql.append(orderBy);
    Query<Long> query =
        getSession()
            .createQuery(hql.toString(), Long.class)
            .setParameterList("terminatedStates", TERMINATED_STATES)
            .setParameter("userId", user.getId());
    if (filter != null) {
      query.setParameterList("messageTypes", filter.getWantedTypes());
    }
    return query.list();
  }

  /**
   * Order clause for the queries above. The {@code mor} alias is the MessageOrRequest itself; the
   * {@code ct} alias is a CommunicationTarget whose {@code communication} is the message.
   */
  private String buildOrderBy(PaginationCriteria<?> pgCrit, String alias) {
    if (pgCrit == null) {
      return "";
    }
    CommunicationSort sort = CommunicationSort.fromRequest(pgCrit.getOrderBy());
    boolean viaTarget = COMMUNICATION_TARGET_ALIAS.equals(alias);
    String messagePath = viaTarget ? alias + ".communication" : alias;
    String path;
    switch (sort) {
      case SENDER:
        path = "originator.username";
        break;
      case REQUESTED_COMPLETION_DATE:
        path = messagePath + ".requestedCompletionDate";
        break;
      case LAST_STATUS_UPDATE:
        path = viaTarget ? alias + ".lastStatusUpdate" : messagePath + ".creationTime";
        break;
      case CREATION_TIME:
      default:
        path = messagePath + ".creationTime";
        break;
    }
    String direction = SortOrder.ASC.equals(pgCrit.getSortOrder()) ? "asc" : "desc";
    return " order by " + path + " " + direction + ", " + messagePath + ".id " + direction;
  }

  private List<Long> getPageFromIdList(List<Long> ids, PaginationCriteria<?> pgCrit) {
    int pageSize = pgCrit.getResultsPerPage();
    int fromIndex = (int) (pgCrit.getPageNumber() * pageSize);
    if (fromIndex >= ids.size()) {
      return Collections.emptyList();
    }
    return ids.subList(fromIndex, Math.min(fromIndex + pageSize, ids.size()));
  }
}
