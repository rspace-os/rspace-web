package com.researchspace.model.collection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ResourceRequestTest {

  @Test
  void acceptsPageSizeBoundaries() {
    assertEquals(1, new ResourceRequest.Page(1, 1).size());
    assertEquals(
        CollectionQueryLimits.MAX_PAGE_SIZE,
        new ResourceRequest.Page(1, CollectionQueryLimits.MAX_PAGE_SIZE).size());
  }

  @ParameterizedTest
  @ValueSource(ints = {0, CollectionQueryLimits.MAX_PAGE_SIZE + 1})
  void rejectsSizesOutsideTheSharedBound(int size) {
    assertThrows(IllegalArgumentException.class, () -> new ResourceRequest.Page(1, size));
  }

  @ParameterizedTest
  @ValueSource(ints = {0})
  void rejectsNonPositivePageNumbers(int number) {
    assertThrows(IllegalArgumentException.class, () -> new ResourceRequest.Page(number, 1));
  }

  @Test
  void replacingFilterOrPageKeepsEveryOtherComponent() {
    var original =
        new ResourceRequest(
                new FilterExpression.Comparison("id", Operator.EQUAL, List.of(1L), false),
                new FilterExpression.Comparison("owner", Operator.EQUAL, List.of(2L), false),
                List.of(new Sort("id", false)),
                new ResourceRequest.Page(2, 5),
                ResourceFieldSelections.root(FieldSelection.all()),
                IncludeTree.empty(),
                RuntimeFieldSelection.empty())
            .withCountMax(3);
    var filter = new FilterExpression.Comparison("id", Operator.EQUAL, List.of(9L), false);
    var page = new ResourceRequest.Page(4, 7);

    assertEquals(
        new ResourceRequest(
            filter,
            original.serverConstraint(),
            original.sort(),
            original.page(),
            original.fieldSelections(),
            original.includes(),
            original.runtime(),
            3),
        original.withFilter(filter));
    assertEquals(
        new ResourceRequest(
            original.filter(),
            original.serverConstraint(),
            original.sort(),
            page,
            original.fieldSelections(),
            original.includes(),
            original.runtime(),
            3),
        original.withPage(page));
  }
}
