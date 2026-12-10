package com.researchspace.admin.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.researchspace.admin.service.UserUsageInfo;
import com.researchspace.core.util.ISearchResults;
import com.researchspace.core.util.SearchResultsImpl;
import com.researchspace.core.util.SortOrder;
import com.researchspace.dao.CommunityDao;
import com.researchspace.dao.DatabaseUsageByUserGroupByResult;
import com.researchspace.dao.FileMetadataDao;
import com.researchspace.dao.RecordDao;
import com.researchspace.dao.UserDao;
import com.researchspace.model.Community;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.Role;
import com.researchspace.model.User;
import com.researchspace.model.dtos.UserSearchCriteria;
import com.researchspace.model.sort.UserSort;
import com.researchspace.testutils.TestFactory;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

/**
 * The usage listing dispatches on the {@code fileUsage} / {@code recordCount} sort keys, so these
 * tests pin that each key selects its aggregate query branch.
 */
public class SysAdminManagerImplTest {

  @Mock private UserDao userDao;
  @Mock private FileMetadataDao fileDao;
  @Mock private RecordDao recordDao;
  @Mock private CommunityDao commDao;

  @InjectMocks private SysAdminManagerImpl sysAdminManager;

  private User sysadmin;

  @BeforeEach
  public void setUp() {
    MockitoAnnotations.openMocks(this);
    sysadmin = new User("sysadmin");
    sysadmin.addRole(Role.SYSTEM_ROLE);
  }

  @Test
  public void fileUsageOrderBySelectsFileUsageBranch() {
    PaginationCriteria<User> pgCrit = PaginationCriteria.createDefaultForClass(User.class);
    pgCrit.setOrderBy(UserSort.FILE_USAGE.key());
    assertEquals(UserSort.FILE_USAGE.key(), pgCrit.getOrderBy());

    when(fileDao.getCountOfUsersWithFilesInFileSystem()).thenReturn(0L);
    when(fileDao.getTotalFileUsageForAllUsers(pgCrit)).thenReturn(Map.of());
    when(recordDao.getTotalRecordsForUsers(any(), any())).thenReturn(Map.of());

    ISearchResults<UserUsageInfo> results = sysAdminManager.getUserUsageInfo(sysadmin, pgCrit);

    assertNotNull(results);
    verify(fileDao).getTotalFileUsageForAllUsers(pgCrit);
  }

  @Test
  public void fileUsageSortKeepsOrderAndFiguresOfEachUser() {
    PaginationCriteria<User> pgCrit = PaginationCriteria.createDefaultForClass(User.class);
    pgCrit.setOrderBy(UserSort.FILE_USAGE.key());
    Map<String, DatabaseUsageByUserGroupByResult> fileUsage =
        usageOf(Map.entry("b", 300), Map.entry("a", 200), Map.entry("ghost", 100));
    User a = TestFactory.createAnyUser("a");
    User b = TestFactory.createAnyUser("b");
    when(fileDao.getCountOfUsersWithFilesInFileSystem()).thenReturn(3L);
    when(fileDao.getTotalFileUsageForAllUsers(pgCrit)).thenReturn(fileUsage);
    when(userDao.getUsersByUsernames(fileUsage.keySet())).thenReturn(List.of(a, b));
    when(recordDao.getTotalRecordsForUsers(any(), any()))
        .thenReturn(usageOf(Map.entry("a", 2), Map.entry("b", 3)));

    List<UserUsageInfo> rows = sysAdminManager.getUserUsageInfo(sysadmin, pgCrit).getResults();

    assertEquals(List.of("b:300:3", "a:200:2"), rows.stream().map(this::describe).toList());
  }

  @Test
  public void recordCountSortKeepsOrderAndFiguresOfEachUser() {
    PaginationCriteria<User> pgCrit = PaginationCriteria.createDefaultForClass(User.class);
    pgCrit.setOrderBy(UserSort.RECORD_COUNT.key());
    Map<String, DatabaseUsageByUserGroupByResult> recordCount =
        usageOf(Map.entry("a", 3), Map.entry("ghost", 2), Map.entry("b", 1));
    User a = TestFactory.createAnyUser("a");
    User b = TestFactory.createAnyUser("b");
    when(recordDao.getCountOfUsersWithRecords()).thenReturn(3L);
    when(recordDao.getTotalRecordsForUsers(pgCrit)).thenReturn(recordCount);
    when(userDao.getUsersByUsernames(recordCount.keySet())).thenReturn(List.of(b, a));
    when(fileDao.getTotalFileUsageForUsers(any(), any()))
        .thenReturn(usageOf(Map.entry("a", 200), Map.entry("b", 300)));

    List<UserUsageInfo> rows = sysAdminManager.getUserUsageInfo(sysadmin, pgCrit).getResults();

    assertEquals(List.of("a:200:3", "b:300:1"), rows.stream().map(this::describe).toList());
  }

  @SafeVarargs
  private Map<String, DatabaseUsageByUserGroupByResult> usageOf(
      Map.Entry<String, Integer>... usages) {
    Map<String, DatabaseUsageByUserGroupByResult> byUsername = new LinkedHashMap<>();
    for (Map.Entry<String, Integer> usage : usages) {
      byUsername.put(
          usage.getKey(), new DatabaseUsageByUserGroupByResult(usage.getKey(), usage.getValue()));
    }
    return byUsername;
  }

  private String describe(UserUsageInfo row) {
    return row.getUserInfo().getUsername() + ":" + row.getFileUsage() + ":" + row.getRecordCount();
  }

  @Test
  public void recordCountOrderBySelectsRecordCountBranch() {
    PaginationCriteria<User> pgCrit = PaginationCriteria.createDefaultForClass(User.class);
    pgCrit.setOrderBy(UserSort.RECORD_COUNT.key());
    assertEquals(UserSort.RECORD_COUNT.key(), pgCrit.getOrderBy());

    when(recordDao.getTotalRecordsForUsers(pgCrit)).thenReturn(Map.of());
    when(recordDao.getCountOfUsersWithRecords()).thenReturn(0L);
    when(fileDao.getTotalFileUsageForUsers(any(), any())).thenReturn(Map.of());

    ISearchResults<UserUsageInfo> results = sysAdminManager.getUserUsageInfo(sysadmin, pgCrit);

    assertNotNull(results);
    verify(recordDao).getCountOfUsersWithRecords();
  }

  @Test
  public void sysadminUsageSortKeepsTheSearchFilter() {
    PaginationCriteria<User> pgCrit = PaginationCriteria.createDefaultForClass(User.class);
    pgCrit.setOrderBy(UserSort.FILE_USAGE.key());
    pgCrit.setSearchCriteria(searchFor("match"));
    User match = TestFactory.createAnyUser("match");
    when(userDao.searchUsers(argThat(this::isUnpagedSearchForMatch)))
        .thenReturn(new SearchResultsImpl<>(List.of(match), 0, 1L));
    when(fileDao.getTotalFileUsageForUsers(eq(List.of(match)), any()))
        .thenReturn(usageOf(Map.entry("match", 200)));
    when(recordDao.getTotalRecordsForUsers(eq(List.of(match)), any()))
        .thenReturn(usageOf(Map.entry("match", 2)));

    ISearchResults<UserUsageInfo> results = sysAdminManager.getUserUsageInfo(sysadmin, pgCrit);

    assertEquals(
        List.of("match:200:2"), results.getResults().stream().map(this::describe).toList());
    assertEquals(1L, results.getTotalHits());
    verify(fileDao, never()).getTotalFileUsageForAllUsers(any());
  }

  @Test
  public void communityAdminUsageSortKeepsTheSearchFilterAndPages() {
    User communityAdmin = new User("communityAdmin");
    communityAdmin.setId(7L);
    communityAdmin.addRole(Role.ADMIN_ROLE);
    Community community = new Community();
    community.setId(3L);
    when(commDao.listCommunitiesForAdmin(7L)).thenReturn(List.of(community));
    PaginationCriteria<User> pgCrit = PaginationCriteria.createDefaultForClass(User.class);
    pgCrit.setOrderBy(UserSort.RECORD_COUNT.key());
    pgCrit.setSortOrder(SortOrder.DESC);
    pgCrit.setResultsPerPage(1);
    pgCrit.setPageNumber(1L);
    pgCrit.setSearchCriteria(searchFor("match"));
    User withRecords = TestFactory.createAnyUser("matchA");
    User withoutRecords = TestFactory.createAnyUser("matchB");
    List<User> matches = List.of(withoutRecords, withRecords);
    when(userDao.listUsersInCommunity(eq(3L), argThat(this::isUnpagedSearchForMatch)))
        .thenReturn(new SearchResultsImpl<>(matches, 0, 2L));
    when(fileDao.getTotalFileUsageForUsers(eq(matches), any())).thenReturn(Map.of());
    when(recordDao.getTotalRecordsForUsers(eq(matches), any()))
        .thenReturn(usageOf(Map.entry("matchA", 3)));

    ISearchResults<UserUsageInfo> results =
        sysAdminManager.getUserUsageInfo(communityAdmin, pgCrit);

    assertEquals(List.of("matchB:0:0"), results.getResults().stream().map(this::describe).toList());
    assertEquals(2L, results.getTotalHits());
  }

  private UserSearchCriteria searchFor(String term) {
    UserSearchCriteria criteria = new UserSearchCriteria();
    criteria.setAllFields(term);
    return criteria;
  }

  private boolean isUnpagedSearchForMatch(PaginationCriteria<User> crit) {
    return crit != null
        && crit.getSearchCriteria() instanceof UserSearchCriteria search
        && "match".equals(search.getAllFields())
        && crit.getFirstResultIndex() == 0
        && crit.getResultsPerPage() > 2;
  }
}
