package com.researchspace.webapp.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.when;

import com.researchspace.service.SystemPropertyPermissionManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/** A deployed request reaches the dispatcher forwarded under its "/app" servlet mapping. */
@ExtendWith(MockitoExtension.class)
class PublishingDisabledInterceptorTest {

  @Mock SystemPropertyPermissionManager systemPropertyPermissionManager;
  @InjectMocks PublishingDisabledInterceptor interceptor;

  @BeforeEach
  void publishingOffEverywhere() {
    when(systemPropertyPermissionManager.isPropertyAllowedAnywhere("public_sharing"))
        .thenReturn(false);
  }

  @Test
  void pageUnderAppMappingGoesToDisabledPage() throws Exception {
    MockHttpServletResponse response = handle("/public/publishedView/document/1");
    assertEquals("/rspace/public/publishIsDisabled", response.getRedirectedUrl());
  }

  @Test
  void publicLinkLookupUnderAppMappingAnswersNoLink() throws Exception {
    MockHttpServletResponse response = handle("/public/publishedView/publiclink");
    assertEquals(200, response.getStatus());
    assertEquals("", response.getContentAsString());
  }

  @Test
  void contentUnderAppMappingIsNotFound() throws Exception {
    MockHttpServletResponse response = handle("/public/publicView/Streamfile/1");
    assertEquals(404, response.getStatus());
  }

  private MockHttpServletResponse handle(String path) throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/rspace/app" + path);
    request.setContextPath("/rspace");
    request.setServletPath("/app");
    request.setPathInfo(path);
    MockHttpServletResponse response = new MockHttpServletResponse();
    assertFalse(interceptor.preHandle(request, response, null));
    return response;
  }
}
