package com.researchspace.dao.query;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class LikeEscaperTest {

  @Test
  void containsPatternEscapesWildcardsAndWrapsTheValue() {
    assertEquals("%50!%!_off!!%", LikeEscaper.containsPattern("50%_off!"));
  }
}
