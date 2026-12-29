package com.researchspace.webapp.controller;

import static com.researchspace.webapp.controller.NfsExportController.NfsExportPlans.MAX_PLANS_PER_SESSION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.researchspace.netfiles.NfsExportPlan;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class NfsExportControllerSessionPlansTest {

  private final NfsExportController controller = new NfsExportController();
  private final MockHttpServletRequest request = new MockHttpServletRequest();

  @Test
  void keepsAtMostMaxPlansAndEvictsOldest() {
    Map<String, NfsExportPlan> plans = controller.getNfsExportPlansFromSession(request);
    for (int i = 1; i <= MAX_PLANS_PER_SESSION + 2; i++) {
      plans.put(String.valueOf(i), new NfsExportPlan());
    }

    Map<String, NfsExportPlan> plansFromSession = controller.getNfsExportPlansFromSession(request);
    assertEquals(MAX_PLANS_PER_SESSION, plansFromSession.size());
    assertThat(plansFromSession)
        .doesNotContainKeys("1", "2")
        .containsKey(String.valueOf(MAX_PLANS_PER_SESSION + 2));
  }

  @Test
  void replacesSessionAttributeOfOldType() {
    Map<String, String> oldTypeAttribute = new HashMap<>();
    oldTypeAttribute.put("1", "not a plan");
    request
        .getSession()
        .setAttribute(NfsExportController.SESSION_NFS_EXPORT_PLANS, oldTypeAttribute);

    assertThat(controller.getNfsExportPlansFromSession(request)).isEmpty();
  }
}
