package com.researchspace.webapp.integrations.wopi;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import jakarta.xml.bind.JAXBException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WopiDiscoveryProcessorTest {

  private final WopiDiscoveryProcessor processor = new WopiDiscoveryProcessor();

  @Test
  void discoveryXmlWithExternalEntityIsRejected(@TempDir Path dir) throws Exception {
    Path localFile = Files.writeString(dir.resolve("local.txt"), "local file content");
    String xml =
        "<?xml version=\"1.0\"?>"
            + "<!DOCTYPE wopi-discovery [<!ENTITY local SYSTEM \""
            + localFile.toUri()
            + "\">]>"
            + "<wopi-discovery><unknown>&local;</unknown><net-zone/></wopi-discovery>";

    assertThrows(JAXBException.class, () -> processor.parseDiscoveryXml(new StringReader(xml)));
  }

  @Test
  void discoveryXmlWithAnyDoctypeIsRejected() {
    String xml =
        "<?xml version=\"1.0\"?>"
            + "<!DOCTYPE wopi-discovery>"
            + "<wopi-discovery><net-zone/></wopi-discovery>";

    assertThrows(JAXBException.class, () -> processor.parseDiscoveryXml(new StringReader(xml)));
  }

  @Test
  void sameDiscoveryXmlWithoutTheEntityParses() throws Exception {
    String xml =
        "<?xml version=\"1.0\"?>"
            + "<wopi-discovery><unknown>local file content</unknown><net-zone/></wopi-discovery>";

    assertNotNull(processor.parseDiscoveryXml(new StringReader(xml)));
  }
}
