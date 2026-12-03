package com.researchspace.i18n.api.v2;

import com.researchspace.api.v2.controller.ApiV2ControllerAdvice;
import com.researchspace.api.v2.controller.ApiV2Problem;
import com.researchspace.api.v2.controller.ApiV2ProblemFactory;
import com.researchspace.i18n.LanguageSettingsException;
import com.researchspace.service.MessageSourceUtils;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;

/** Language failures and the shared transport error contract for the language controllers. */
@ControllerAdvice(basePackages = "com.researchspace.i18n.api.v2")
@Order(Ordered.HIGHEST_PRECEDENCE)
public class LanguagesApiV2ControllerAdvice extends ApiV2ControllerAdvice {

  public LanguagesApiV2ControllerAdvice(MessageSourceUtils messages, ApiV2ProblemFactory problems) {
    super(messages, problems);
  }

  @ExceptionHandler(LanguageSettingsException.class)
  public ResponseEntity<ApiV2Problem> handleLanguageSettings(LanguageSettingsException ex) {
    HttpStatus status =
        switch (ex.reason()) {
          case STALE -> HttpStatus.PRECONDITION_FAILED;
          case USER_CHOICE_DISABLED -> HttpStatus.FORBIDDEN;
          case FALLBACK_REQUIRED, DEFAULT_NOT_ENABLED, NOT_SHIPPED, NOT_ENABLED ->
              HttpStatus.BAD_REQUEST;
        };
    return problem(status, ex.reason().errorCode());
  }
}
