package com.researchspace.api.v1.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.researchspace.api.v1.controller.ExportApiController.ExportApiConfig;
import com.researchspace.api.v1.controller.ExportApiController.ExportRetrievalConfig;
import com.researchspace.api.v1.model.ApiJob;
import com.researchspace.api.v1.model.ApiLinkItem;
import com.researchspace.api.v1.service.ExportApiHandler;
import com.researchspace.model.User;
import com.researchspace.properties.IPropertyHolder;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.archive.ExportImport;
import com.researchspace.service.archive.export.ExportFailureException;
import com.researchspace.testutils.TestFactory;
import java.util.Locale;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.BindException;

@ExtendWith(MockitoExtension.class)
public class ExportApiControllerTest {
  @Mock ExportApiHandler handler;
  @Mock IPropertyHolder props;
  @Mock ExportImport exporterService;

  @Spy MessageSourceUtils messages = new MessageSourceUtils(new JsonMessageSource());

  @InjectMocks ExportApiController controller;
  User exporter = TestFactory.createAnyUser("any");
  MockHttpServletResponse response;

  @BeforeEach
  public void setUp() throws Exception {
    response = new MockHttpServletResponse();
    LocaleContextHolder.setLocale(Locale.FRANCE);
  }

  @AfterEach
  public void tearDown() throws Exception {
    LocaleContextHolder.resetLocaleContext();
  }

  @Test
  public void testOKSubmission() throws BindException {
    ExportApiConfig cfg = new ExportApiConfig("html", "user");
    cfg.setIncludeRevisionHistory(true);
    ApiJob expected = createApiJob();
    String url = "http://com.r.c";
    Mockito.when(handler.export(cfg, exporter, Locale.FRANCE)).thenReturn(Optional.of(expected));
    Mockito.when(props.getServerUrl()).thenReturn(url);
    ApiJob job = controller.export(cfg, new BeanPropertyBindingResult(cfg, "bean"), exporter);

    assertEquals(expected, job);
    assertEquals(url + "/api/v1/jobs/1", expected.getLinks().get(0).getLink());
    assertEquals(ApiLinkItem.SELF_REL, expected.getLinks().get(0).getRel());
  }

  @Test
  public void testExportFailureExecptionTrhownIfJobNotlaunched() throws BindException {
    ExportApiConfig cfg = new ExportApiConfig("html", "user");
    Mockito.when(handler.export(cfg, exporter, Locale.FRANCE)).thenReturn(Optional.empty());
    BeanPropertyBindingResult errors = new BeanPropertyBindingResult(cfg, "bean");

    assertThrows(ExportFailureException.class, () -> controller.export(cfg, errors, exporter));
  }

  @Test
  public void testOKGet() throws BindException {
    ExportRetrievalConfig cfg = new ExportRetrievalConfig("file.zip");
    controller.getExport(cfg, new BeanPropertyBindingResult(cfg, "bean"), response);
  }

  private ApiJob createApiJob() {
    return new ApiJob(1L, "STARTED");
  }
}
