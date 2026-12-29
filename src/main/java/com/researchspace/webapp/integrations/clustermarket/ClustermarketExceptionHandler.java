package com.researchspace.webapp.integrations.clustermarket;

import static org.springframework.core.annotation.AnnotatedElementUtils.findMergedAnnotation;

import com.researchspace.integrations.clustermarket.service.ClustermarketBusyException;
import com.researchspace.service.MessageSourceUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.client.HttpClientErrorException;

@Slf4j
public class ClustermarketExceptionHandler {

  private final MessageSourceUtils messages;

  public ClustermarketExceptionHandler(MessageSourceUtils messages) {
    this.messages = messages;
  }

  public ResponseEntity<String> handle(Exception exception) {
    if (exception instanceof ClustermarketBusyException) {
      log.warn(makeMessage(exception));
      return new ResponseEntity<>(
          messages.getMessage("apps.clustermarket.errors.busy"), HttpStatus.SERVICE_UNAVAILABLE);
    }
    HttpStatus responseStatus = resolveAnnotatedResponseStatus(exception);
    if (responseStatus == null) {
      responseStatus = determineClientErrorException(exception);
    }
    String userErrorMessage = null;
    if (responseStatus == null) {
      responseStatus = HttpStatus.INTERNAL_SERVER_ERROR;
    } // Log 404 as error - 404 from Clustermarket represents data corruption or services offline,
    // as the initial call to get all details should only return existing bookings and equipment
    if (responseStatus == HttpStatus.INTERNAL_SERVER_ERROR
        || responseStatus == HttpStatus.NOT_FOUND) {
      log.error(makeMessage(exception), exception);
      userErrorMessage = messages.getMessage("apps.errors.requestSupport");
    } else {
      log.warn(makeMessage(exception));
      log.debug(makeMessage(exception), exception);
      userErrorMessage = exception.getMessage();
    }
    return new ResponseEntity<>(userErrorMessage, responseStatus);
  }

  private HttpStatus determineClientErrorException(Exception exception) {
    if (exception instanceof HttpClientErrorException) {
      return toHttpStatus(((HttpClientErrorException) exception).getStatusCode());
    } else {
      return null;
    }
  }

  private HttpStatus toHttpStatus(HttpStatusCode statusCode) {
    HttpStatus status = HttpStatus.resolve(statusCode.value());
    return status != null ? status : HttpStatus.INTERNAL_SERVER_ERROR;
  }

  private String makeMessage(Exception exception) {
    String message = exception.getMessage();
    Throwable cause = exception.getCause();
    if (cause != null) {
      message += " " + cause.getMessage();
    }
    return message;
  }

  private HttpStatus resolveAnnotatedResponseStatus(Exception exception) {
    ResponseStatus annotation = findMergedAnnotation(exception.getClass(), ResponseStatus.class);
    if (annotation != null) {
      return annotation.value();
    } else {
      return null;
    }
  }
}
