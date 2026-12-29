package com.researchspace.service.archive;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MessageSourceUtils;
import java.sql.SQLException;
import org.hibernate.exception.DataException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

class ImportItemFailureReasonTest {

  private ImportRecordsOnly importer;

  @BeforeEach
  void setUp() {
    importer = new ImportRecordsOnly();
    importer.messages = new MessageSourceUtils(new JsonMessageSource());
  }

  @Test
  void dataErrorGetsAReasonWithoutDatabaseDetail() {
    DataException cause =
        new DataException(
            "could not execute statement",
            new SQLException("Data too long for column 'name' at row 1", "22001"),
            "insert into Record (name) values (?)");
    Exception wrapped = new DataIntegrityViolationException("could not execute statement", cause);

    assertEquals(
        "it holds a value the database cannot store, such as text longer than the field allows",
        importer.itemFailureReason(wrapped));
  }

  @Test
  void otherErrorsGetAGeneralReason() {
    assertEquals(
        "an unexpected error occurred",
        importer.itemFailureReason(new IllegalStateException("internal detail")));
  }
}
