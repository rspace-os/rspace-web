package com.researchspace.core.util;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import org.junit.jupiter.api.Test;

public class UnhandledUTF8Test {
  String utf8FileName = "widok_z_łazika.png";

  @Test
  public void corruptedMatchesRealFile() throws IOException {
    String corruptedName = utf8FileName.replace("ł", "?");
    UnhandledUTF8FileFilter ff = new UnhandledUTF8FileFilter(corruptedName);
    assertTrue(ff.accept(null, utf8FileName));
  }

  @Test
  public void ARealFileThatContainsMetaChars() throws IOException {
    String actualName = utf8FileName.replace("w", "?");
    String corruptedName = actualName.replace("ł", "?");
    UnhandledUTF8FileFilter ff = new UnhandledUTF8FileFilter(corruptedName);
    assertTrue(ff.accept(null, utf8FileName));
  }
}
