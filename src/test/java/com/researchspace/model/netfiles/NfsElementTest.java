package com.researchspace.model.netfiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.model.core.GlobalIdPrefix;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

public class NfsElementTest {
  NfsElement element1, element2 = null;

  @BeforeEach
  public void before() {
    element1 = new NfsElement(26L, "/x/y/z/file.txt");
    element2 = new NfsElement(27L, "x/y/z/file.txt");
  }

  @Test
  public void testToString() {
    assertEquals("26:/x/y/z/file.txt", element1.toString());
    assertTrue(NfsElement.ExpectedLinkFormat.matcher(element1.toString()).matches());

    assertEquals("27:x/y/z/file.txt", element2.toString());
    assertTrue(NfsElement.ExpectedLinkFormat.matcher(element2.toString()).matches());
  }

  @Test
  public void testGetFileStoreId() {
    assertNotNull(element1.getId());
    assertEquals(GlobalIdPrefix.NF, element1.getOid().getPrefix());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/x/y/z/file.txt",
        "x/y/z/file.txt",
        "/a:b/run:01.dat",
        "/run\u2028notes/report.dat",
        "/line\nbreak.txt"
      })
  public void fromLinkReversesToString(String path) {
    NfsElement element = new NfsElement(26L, path);
    assertEquals(Optional.of(element), NfsElement.fromLink(element.toString()));
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {" ", "10", "10:", "abc:/x", "0:/x", "99999999999999999999:/x"})
  public void fromLinkRejectsMalformedLinks(String link) {
    assertThat(NfsElement.fromLink(link)).isEmpty();
  }
}
