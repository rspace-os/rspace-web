package com.researchspace.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.researchspace.dao.RecordDao;
import com.researchspace.model.User;
import com.researchspace.model.permissions.IPermissionUtils;
import com.researchspace.model.permissions.PermissionType;
import com.researchspace.model.record.Record;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.model.views.NotebookPositionLookup;
import com.researchspace.testutils.TestFactory;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class RecordManagerImplNotebookWalkTest {

  private static final Long NOTEBOOK_ID = 1000L;

  @Mock private RecordDao recordDao;
  @Mock private IPermissionUtils permissnUtils;
  @InjectMocks private RecordManagerImpl recordManager;

  private final User user = TestFactory.createAnyUser("viewer");
  private final Map<Long, Record> rows = new HashMap<>();
  private List<Long> ids;

  @BeforeEach
  void setUp() {
    ids = new ArrayList<>();
  }

  @Test
  void windowCountMatchesTargetIndex() {
    notebookWithEntries(120, Set.of());

    for (int target : List.of(0, 60, 119)) {
      NotebookPositionLookup lookup = lookup(target, false);
      assertEquals(ids.get(target), lookup.entry().getId());
      assertEquals(target, lookup.notebookIndex());
    }

    // index 0 loads window 1, index 60 windows 1-2, index 119 windows 1-3
    verify(recordDao, times(3)).getRecordsByIdsInOrder(ids.subList(0, 50));
    verify(recordDao, times(2)).getRecordsByIdsInOrder(ids.subList(50, 100));
    verify(recordDao, times(1)).getRecordsByIdsInOrder(ids.subList(100, 120));
    verify(recordDao, never()).get(any());
  }

  @Test
  void readChecksStopAtMatch() {
    notebookWithEntries(120, Set.of(45, 46, 47, 48, 49, 50, 51, 52, 53, 54));

    NotebookPositionLookup lookup = lookup(46, false);

    assertEquals(ids.get(56), lookup.entry().getId());
    assertEquals(56, lookup.notebookIndex());
    verify(permissnUtils, times(57)).isPermitted(any(), eq(PermissionType.READ), eq(user));
    for (Long laterId : ids.subList(57, 120)) {
      verify(permissnUtils, never()).isPermitted(rows.get(laterId), PermissionType.READ, user);
    }
    verify(recordDao).getRecordsByIdsInOrder(ids.subList(0, 50));
    verify(recordDao).getRecordsByIdsInOrder(ids.subList(50, 100));
    verify(recordDao, never()).getRecordsByIdsInOrder(ids.subList(100, 120));
  }

  @Test
  void walkSkipsMissingRowAndKeepsAllIdIndex() {
    notebookWithEntries(3, Set.of());
    // the first row was deleted after the id query
    rows.remove(ids.get(0));

    NotebookPositionLookup lookup = lookup(0, false);

    assertSame(rows.get(ids.get(1)), lookup.entry());
    assertEquals(1, lookup.notebookIndex());
    verify(recordDao, times(1)).getRecordsByIdsInOrder(anyList());
    verify(recordDao, never()).get(any());
  }

  @Test
  void negativeIndexContract() {
    notebookWithEntries(3, Set.of());

    NotebookPositionLookup firstOnly = lookup(-1, false);
    assertNull(firstOnly.entry());
    assertEquals(1, firstOnly.readableSeen());
    verify(permissnUtils, times(1)).isPermitted(any(), eq(PermissionType.READ), eq(user));

    NotebookPositionLookup countAll = lookup(-1, true);
    assertNull(countAll.entry());
    assertEquals(3, countAll.readableSeen());
  }

  @Test
  void negativeIndexOnUnreadableNotebookSeesNothing() {
    notebookWithEntries(3, Set.of(0, 1, 2));

    assertEquals(0, lookup(-1, false).readableSeen());
    assertEquals(0, lookup(-1, true).readableSeen());
  }

  private NotebookPositionLookup lookup(int readableIndex, boolean countAllOnMiss) {
    return recordManager.findNotebookEntryAtReadableIndex(
        user, NOTEBOOK_ID, readableIndex, countAllOnMiss);
  }

  private void notebookWithEntries(int count, Set<Integer> unreadableIndexes) {
    LongStream.range(0, count).forEach(i -> ids.add(100L + i));
    for (Long id : ids) {
      StructuredDocument doc = TestFactory.createAnySD();
      doc.setId(id);
      rows.put(id, doc);
    }
    Set<Long> unreadableIds = unreadableIndexes.stream().map(ids::get).collect(Collectors.toSet());
    when(recordDao.getNotebookContentsExcludeFolders(NOTEBOOK_ID)).thenReturn(ids);
    when(recordDao.getRecordsByIdsInOrder(anyList()))
        .thenAnswer(
            invocation -> invocation.<List<Long>>getArgument(0).stream().map(rows::get).toList());
    when(permissnUtils.isPermitted(any(), eq(PermissionType.READ), eq(user)))
        .thenAnswer(
            invocation -> !unreadableIds.contains(invocation.<Record>getArgument(0).getId()));
  }
}
