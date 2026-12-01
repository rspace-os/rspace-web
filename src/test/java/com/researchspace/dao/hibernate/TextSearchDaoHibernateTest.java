package com.researchspace.dao.hibernate;

import static org.assertj.core.api.Assertions.assertThat;

import com.researchspace.core.testutil.StringAppenderForTestLogging;
import com.researchspace.dao.TextSearchDao;
import com.researchspace.search.impl.IndexRebuildProgress;
import com.researchspace.testutils.SpringTransactionalTest;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Logger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

public class TextSearchDaoHibernateTest extends SpringTransactionalTest {

  private @Autowired TextSearchDao textSearchDao;

  @Test
  public void indexTextCountsTotalUpFrontMatchingWhatIsIndexed() throws Exception {
    Logger logger = (Logger) LogManager.getLogger(IndexRebuildProgress.class);
    StringAppenderForTestLogging capture = new StringAppenderForTestLogging();
    capture.start();
    logger.addAppender(capture);
    try {
      textSearchDao.indexText();
    } finally {
      logger.removeAppender(capture);
      capture.stop();
    }
    // the summary is the last line; the total must equal what was indexed, and not be 0
    assertThat(capture.logContents)
        .containsPattern(
            "Database search index: rebuild ended after .*, ([1-9]\\d*) of \\1 indexed, 0 not"
                + " indexed$");
  }
}
