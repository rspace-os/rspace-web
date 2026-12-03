package com.researchspace.webapp.filter;

import com.researchspace.service.SystemPropertyName;
import com.researchspace.service.SystemPropertyPermissionManager;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.util.UrlPathHelper;

/**
 * Answers every publishing request itself when publishing is off for everyone, so no publication is
 * looked up, loaded or opened as the anonymous guest. Pages go to the "publishing is disabled"
 * page, the public-link lookup answers that there is no link, and published content is not found.
 */
public class PublishingDisabledInterceptor implements HandlerInterceptor {

  static final String PUBLISHED_VIEW = "/public/publishedView/";
  static final String PUBLIC_LINK_LOOKUP = PUBLISHED_VIEW + "publiclink";
  static final String DISABLED_PAGE = "/public/publishIsDisabled";

  private @Autowired SystemPropertyPermissionManager systemPropertyPermissionManager;

  @Override
  public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
      throws IOException {
    if (systemPropertyPermissionManager.isPropertyAllowedAnywhere(
        SystemPropertyName.PUBLIC_SHARING.getPropertyName())) {
      return true;
    }
    String path = UrlPathHelper.defaultInstance.getLookupPathForRequest(request);
    if (path.equals(PUBLIC_LINK_LOOKUP)) {
      response.setContentType("text/plain");
    } else if (path.startsWith(PUBLISHED_VIEW)) {
      response.sendRedirect(request.getContextPath() + DISABLED_PAGE);
    } else {
      response.sendError(HttpServletResponse.SC_NOT_FOUND);
    }
    return false;
  }
}
