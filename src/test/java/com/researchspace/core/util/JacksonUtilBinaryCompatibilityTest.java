package com.researchspace.core.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import org.junit.jupiter.api.Test;

/**
 * snapgene-java-client 2.0.0 was compiled against the copy of {@link JacksonUtil} in
 * rspace-core-util 2.0.0 and links to this repository's copy at runtime. Its bytecode calls only
 * {@code JacksonUtil.toJson(Object): String} (static); changing that signature breaks SnapGene with
 * a NoSuchMethodError.
 */
class JacksonUtilBinaryCompatibilityTest {

  @Test
  void toJsonKeepsTheSignatureSnapgeneClientLinksTo() throws NoSuchMethodException {
    Method toJson = JacksonUtil.class.getMethod("toJson", Object.class);

    assertTrue(Modifier.isStatic(toJson.getModifiers()));
    assertTrue(Modifier.isPublic(toJson.getModifiers()));
    assertEquals(String.class, toJson.getReturnType());
  }
}
