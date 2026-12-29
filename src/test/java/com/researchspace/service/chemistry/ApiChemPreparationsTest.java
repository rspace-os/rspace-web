package com.researchspace.service.chemistry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.researchspace.model.User;
import com.researchspace.service.PreparedChemData;
import com.researchspace.service.PreparedChemData.Kind;
import com.researchspace.service.PreparedChemData.RepeatCopy;
import com.researchspace.service.PreparedFieldContent;
import com.researchspace.service.PreparedFieldContent.PendingChemElement;
import com.researchspace.testutils.TestFactory;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ApiChemPreparationsTest {

  @Mock private ApiChemElementPreparer preparer;
  private final User user = TestFactory.createAnyUser("any");
  private final PreparedChemData repeated = gallery(7L);
  private final PreparedChemData single = gallery(8L);
  private ApiChemPreparations preparations;

  private static PreparedChemData gallery(long fileId) {
    return new PreparedChemData(
        Kind.GALLERY_REUSE, fileId, 1L, 11L, "gallery", "mol", null, null, null, null);
  }

  @BeforeEach
  void create() {
    preparations = new ApiChemPreparations(preparer, user);
  }

  @Test
  void eachFileIsPreparedOnce() {
    when(preparer.prepare(7L, user)).thenReturn(repeated);

    assertSame(repeated, preparations.prepare(7L));
    assertSame(repeated, preparations.prepare(7L));

    verify(preparer, times(1)).prepare(7L, user);
  }

  @Test
  void aFailedPreparationIsTriedAgain() {
    when(preparer.prepare(7L, user))
        .thenThrow(new IllegalStateException("chemistry service down"))
        .thenReturn(repeated);

    assertThrows(IllegalStateException.class, () -> preparations.prepare(7L));
    assertSame(repeated, preparations.prepare(7L));
  }

  @Test
  void onlyAFileReferencedMoreThanOnceGetsARepeatCopy() {
    PreparedChemData withCopy = repeated.withRepeatCopy(new RepeatCopy("gallery", "mol", "copy"));
    when(preparer.withRepeatCopy(repeated)).thenReturn(withCopy);
    Map<Long, PreparedFieldContent> contents = new LinkedHashMap<>();
    contents.put(
        1L, new PreparedFieldContent("a b", List.of(pending("a", repeated), pending("b", single))));
    contents.put(2L, new PreparedFieldContent("c", List.of(pending("c", repeated))));

    Map<Long, PreparedFieldContent> updated = preparations.withRepeatCopies(contents);

    assertEquals(List.of(1L, 2L), List.copyOf(updated.keySet()));
    assertEquals(
        List.of(pending("a", withCopy), pending("b", single)), updated.get(1L).pendingChem());
    assertEquals(List.of(pending("c", withCopy)), updated.get(2L).pendingChem());
    verify(preparer, never()).withRepeatCopy(single);
  }

  @Test
  void aFailedRepeatConversionLeavesTheConversionToTheSave() {
    when(preparer.withRepeatCopy(repeated)).thenThrow(new IllegalStateException("down"));
    Map<Long, PreparedFieldContent> contents =
        Map.of(
            1L,
            new PreparedFieldContent(
                "a c", List.of(pending("a", repeated), pending("c", repeated))));

    assertEquals(contents, preparations.withRepeatCopies(contents));
  }

  private static PendingChemElement pending(String token, PreparedChemData data) {
    return new PendingChemElement(token, data.chemistryFileId(), data);
  }
}
