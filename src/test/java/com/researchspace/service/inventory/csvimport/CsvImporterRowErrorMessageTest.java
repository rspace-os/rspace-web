package com.researchspace.service.inventory.csvimport;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.researchspace.api.v1.model.ApiInventoryImportPartialResult;
import com.researchspace.api.v1.model.ApiInventoryImportSampleImportResult;
import com.researchspace.api.v1.model.ApiInventoryImportSubSampleImportResult;
import com.researchspace.api.v1.model.ApiInventoryRecordInfo.ApiInventoryRecordType;
import com.researchspace.api.v1.model.ApiSampleTemplate;
import com.researchspace.model.User;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MessageSourceUtils;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * A coded exception that fails a CSV row is reported with its catalogue text, not its bundle key
 * (RSDEV-1521). Import is all-or-nothing, so this text is the user's only feedback. Instrument rows
 * are not covered: every error their row step raises is already resolved text.
 */
public class CsvImporterRowErrorMessageTest {

  private static final String UNPARSABLE_QUANTITY = "Could not parse quantity [lots]";

  private final MessageSourceUtils messages = new MessageSourceUtils(new JsonMessageSource());
  private final User user = new User("importer");

  @Test
  void sampleRowReportsLocalizedExceptionText() {
    CsvSampleImporter importer = new CsvSampleImporter();
    importer.messages = messages;
    ApiInventoryImportSampleImportResult result = new ApiInventoryImportSampleImportResult();
    result.addCreatedTemplateResult(new ApiSampleTemplate());

    importer.convertLinesToSamples(
        result,
        List.<String[]>of(new String[] {"s1", "lots"}),
        Map.of(0, "name", 1, "quantity"),
        2,
        user);

    assertEquals(UNPARSABLE_QUANTITY, result.getResults().get(0).getError().getErrors().get(0));
  }

  @Test
  void subSampleRowReportsLocalizedExceptionText() {
    CsvSubSampleImporter importer = new CsvSubSampleImporter();
    importer.messages = messages;
    ApiInventoryImportSubSampleImportResult result = new ApiInventoryImportSubSampleImportResult();

    importer.convertLinesToSubSamples(
        result,
        List.<String[]>of(new String[] {"ss1", "lots"}),
        Map.of(0, "name", 1, "quantity"),
        2,
        user);

    assertEquals(UNPARSABLE_QUANTITY, result.getResults().get(0).getError().getErrors().get(0));
  }

  @Test
  void containerRowReportsLocalizedExceptionText() {
    CsvContainerImporter importer = new CsvContainerImporter();
    importer.messages = messages;
    ApiInventoryImportPartialResult result =
        new ApiInventoryImportPartialResult(ApiInventoryRecordType.CONTAINER);

    importer.convertLinesToContainers(
        result,
        List.<String[]>of(new String[] {"c1", "lots"}),
        Map.of(0, "name", 1, "quantity"),
        2,
        user);

    assertEquals(UNPARSABLE_QUANTITY, result.getResults().get(0).getError().getErrors().get(0));
  }
}
