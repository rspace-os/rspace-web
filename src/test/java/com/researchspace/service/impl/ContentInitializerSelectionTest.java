package com.researchspace.service.impl;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import com.researchspace.service.IContentInitializer;
import com.researchspace.testutils.ProdProfileTestConfiguration;
import com.researchspace.testutils.TestRunnerController;
import com.researchspace.testutils.WithSpringContext;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;

/** Checks which example-content initialiser the prod wiring picks for new users. */
public class ContentInitializerSelectionTest {

  @BeforeAll
  public static void skipFastRuns() throws Exception {
    TestRunnerController.ignoreIfFastRun();
  }

  /**
   * The prod initialiser caches built-ins in statics; don't leak this prod context's into later
   * tests.
   */
  @AfterAll
  public static void clearProdInitializerStatics() {
    ReflectionTestUtils.setField(ProdContentInitializerManager.class, "builtins", null);
    ReflectionTestUtils.setField(ProdContentInitializerManager.class, "sampleBuiltins", null);
  }

  @Nested
  @ProdProfileTestConfiguration
  @TestPropertySource(properties = "rs.dev.seedData=false")
  @WithSpringContext
  class WithSeedDataDisabled {
    @Autowired private IContentInitializer initializer;

    @Test
    void usesProdBuiltIns() {
      assertInstanceOf(
          ProdContentInitializerManager.class, AopTestUtils.getUltimateTargetObject(initializer));
    }
  }

  @Nested
  @ProdProfileTestConfiguration
  @TestPropertySource(properties = "rs.dev.seedData=true")
  @WithSpringContext
  class WithSeedDataEnabled {
    @Autowired private IContentInitializer initializer;

    @Test
    void usesRunExampleContent() {
      assertInstanceOf(
          ContentInitializerForDevRunManager.class,
          AopTestUtils.getUltimateTargetObject(initializer));
    }
  }
}
