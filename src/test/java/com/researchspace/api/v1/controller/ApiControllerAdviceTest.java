package com.researchspace.api.v1.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.researchspace.api.v1.auth.ApiAuthenticationException;
import com.researchspace.api.v1.model.ApiUser;
import com.researchspace.apiutils.ApiError;
import com.researchspace.apiutils.ApiErrorCodes;
import com.researchspace.apiutils.BindErrorList;
import com.researchspace.auth.password.LoginVerificationBusyException;
import com.researchspace.model.field.ErrorList;
import com.researchspace.model.field.LocalizedIllegalArgumentException;
import com.researchspace.model.field.LocalizedIllegalStateException;
import com.researchspace.model.field.LocalizedUnsupportedOperationException;
import com.researchspace.model.inventory.field.FieldValueInvalidForLatestTemplateException;
import com.researchspace.service.FilestoreOperationForbiddenException;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.archive.export.ExportFailureException;
import com.researchspace.service.chemistry.ChemistryClientException;
import com.researchspace.service.inventory.InventoryEditLockHeldException;
import com.researchspace.service.inventory.InventoryOperationInProgressException;
import com.researchspace.service.inventory.PidinstAlreadyLinkedException;
import java.sql.SQLException;
import java.util.List;
import org.hibernate.StaleObjectStateException;
import org.hibernate.exception.GenericJDBCException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.orm.hibernate5.HibernateJdbcException;
import org.springframework.orm.hibernate5.HibernateOptimisticLockingFailureException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.web.context.request.ServletWebRequest;

class ApiControllerAdviceTest {

  @Test
  void bindErrorsAreResolvedCentrally() {
    MessageSourceUtils messages = new MessageSourceUtils(new JsonMessageSource());
    ApiControllerAdvice advice = new ApiControllerAdvice();
    advice.messages = messages;
    BeanPropertyBindingResult errors = new BeanPropertyBindingResult(new TestForm(), "fieldmark");
    errors.rejectValue("notebookId", "apps.fieldmark.errors.notebookIdRequired");
    errors.reject("apps.fieldmark.errors.fetchNotebooks");
    FieldError fieldError = errors.getFieldError();
    ObjectError globalError = errors.getGlobalError();
    ApiError apiError = advice.getApiErrorFromBindException(new BindException(errors));

    assertNull(fieldError.getDefaultMessage());
    assertNull(globalError.getDefaultMessage());
    assertEquals(
        List.of(
            "notebookId: Error importing notebook because the request had an empty \"notebookId\"",
            "fieldmark: Error fetching notebooks due to the Fieldmark server"),
        apiError.getErrors());
    assertEquals("Errors detected: 2", apiError.getMessage());
    BindErrorList errorList = (BindErrorList) apiError.getData();
    assertEquals(
        "Error importing notebook because the request had an empty \"notebookId\"",
        errorList.getValidationErrors().get(0).getMessage());
    assertEquals(
        "Error fetching notebooks due to the Fieldmark server",
        errorList.getValidationErrors().get(1).getMessage());
  }

  @Test
  void busyPasswordCheckMapsTo503WithRetryAfterTheVerifierWait() {
    ApiControllerAdvice advice = new ApiControllerAdvice();
    advice.messages = new MessageSourceUtils(new JsonMessageSource());
    advice.passwordWaitSeconds = 7;

    ResponseEntity<Object> response =
        advice.handlePasswordCheckBusy(new LoginVerificationBusyException("busy"), null);

    assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.getStatusCode());
    assertEquals("7", response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
    assertEquals(
        "The server is busy; retry after the Retry-After interval.",
        ((ApiError) response.getBody()).getMessage());
  }

  @Test
  void busyPasswordCheckNeverAsksForAnImmediateRetryAndListsNoEmptyError() {
    ApiControllerAdvice advice = new ApiControllerAdvice();
    advice.messages = new MessageSourceUtils(new JsonMessageSource());
    advice.passwordWaitSeconds = 0;

    ResponseEntity<Object> response =
        advice.handlePasswordCheckBusy(new LoginVerificationBusyException("busy"), null);

    assertEquals("1", response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
    assertEquals(List.of(), ((ApiError) response.getBody()).getErrors());
  }

  @Test
  void inventoryEditLockHeldMapsTo409NamingTheHolder() {
    ApiControllerAdvice advice = new ApiControllerAdvice();
    advice.messages = new MessageSourceUtils(new JsonMessageSource());

    ResponseEntity<Object> response =
        advice.handleInventoryEditLockHeld(
            new InventoryEditLockHeldException(
                "SS123", new ApiUser(1L, "bob", "bob@x.com", "Bob", "Builder")),
            null);

    ApiError error = (ApiError) response.getBody();
    assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
    assertEquals(ApiErrorCodes.EDIT_CONFLICT.getCode(), error.getInternalCode());
    assertEquals("SS123 is currently being edited by Bob Builder.", error.getMessage());
  }

  @Test
  void inventoryEditLockHeldFallsBackToTheHoldersUsername() {
    ApiControllerAdvice advice = new ApiControllerAdvice();
    advice.messages = new MessageSourceUtils(new JsonMessageSource());

    ResponseEntity<Object> response =
        advice.handleInventoryEditLockHeld(
            new InventoryEditLockHeldException(
                "SA9", new ApiUser(1L, "bob", "bob@x.com", "", null)),
            null);

    assertEquals(
        "SA9 is currently being edited by bob.", ((ApiError) response.getBody()).getMessage());
  }

  @Test
  void anOperationAlreadyInProgressOnAnOriginIsAConflictNamingIt() {
    ApiControllerAdvice advice = new ApiControllerAdvice();
    advice.messages = new MessageSourceUtils(new JsonMessageSource());

    ResponseEntity<Object> response =
        advice.handleInventoryOperationInProgress(
            new InventoryOperationInProgressException("SS123"), null);

    ApiError error = (ApiError) response.getBody();
    assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
    assertEquals(ApiErrorCodes.EDIT_CONFLICT.getCode(), error.getInternalCode());
    assertEquals(
        "Another operation on SS123 is still in progress. Wait for it to finish, then reload and"
            + " try again.",
        error.getMessage());
  }

  private static class TestForm {
    public String getNotebookId() {
      return null;
    }
  }

  /**
   * Locks in that the filestore delete gate's exception maps to HTTP 403 (per RSDEV-1110's
   * acceptance criteria) rather than the 401 that Shiro's AuthorizationException would produce.
   */
  @Test
  void filestoreOperationForbidden_mapsTo403() {
    ApiControllerAdvice advice = new ApiControllerAdvice();

    ResponseEntity<Object> response =
        advice.handleFilestoreOperationForbidden(
            new FilestoreOperationForbiddenException("not your file"), null);

    assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());
  }

  @Test
  void chemistryMessageIsResolvedAtApiBoundary() {
    ApiControllerAdvice advice = new ApiControllerAdvice();
    advice.messages = new MessageSourceUtils(new JsonMessageSource());
    ChemistryClientException exception =
        new ChemistryClientException("errors.chemistry.searchRequestFailed", new Object[] {503});

    ResponseEntity<Object> response = advice.handleChemistryClientException(exception, null);

    ApiError error = (ApiError) response.getBody();
    assertEquals(
        "Unsuccessful search request to the chemistry service, status code: 503.",
        error.getMessage());
  }

  /**
   * RSDEV-1505: the service decides which key to throw, from a permission check it alone can make;
   * the boundary only renders it. Both branches are pinned here because the no-access one is the
   * disclosure rule, and a renderer that silently produced the bare key would still be a 409.
   */
  @Test
  void pidinstAlreadyLinkedMessageIsResolvedAtApiBoundary() {
    ApiControllerAdvice advice = new ApiControllerAdvice();
    advice.messages = new MessageSourceUtils(new JsonMessageSource());

    ResponseEntity<Object> response =
        advice.handlePidinstAlreadyLinkedException(
            new PidinstAlreadyLinkedException(
                "errors.inventory.identifier.pidinstAlreadyLinked", "IN99"),
            null);

    assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
    assertEquals(
        "This PID is already linked to instrument IN99.",
        ((ApiError) response.getBody()).getMessage());
  }

  @Test
  void pidinstAlreadyLinkedNoAccessMessageNamesNothing() {
    ApiControllerAdvice advice = new ApiControllerAdvice();
    advice.messages = new MessageSourceUtils(new JsonMessageSource());

    ResponseEntity<Object> response =
        advice.handlePidinstAlreadyLinkedException(
            new PidinstAlreadyLinkedException(
                "errors.inventory.identifier.pidinstAlreadyLinkedNoAccess"),
            null);

    assertEquals(
        "This PID is already linked to an instrument in RSpace that you cannot access.",
        ((ApiError) response.getBody()).getMessage());
  }

  @Test
  void authenticationMessageIsResolvedAtApiBoundary() {
    ApiControllerAdvice advice = new ApiControllerAdvice();
    advice.messages = new MessageSourceUtils(new JsonMessageSource());

    ResponseEntity<Object> response =
        advice.handleAuth(new ApiAuthenticationException("oauth.errors.invalidCredentials"), null);

    ApiError error = (ApiError) response.getBody();
    assertEquals("Invalid user credentials.", error.getMessage());
  }

  @Test
  void snapshotConflictMapsTo409() {
    ApiControllerAdvice advice = new ApiControllerAdvice();
    advice.messages = new MessageSourceUtils(new JsonMessageSource());

    ResponseEntity<Object> response =
        advice.handleDataAccess(
            jdbcFailure(1020), new ServletWebRequest(new MockHttpServletRequest()));

    ApiError error = (ApiError) response.getBody();
    assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
    assertEquals(ApiErrorCodes.EDIT_CONFLICT.getCode(), error.getInternalCode());
    assertEquals(
        "This was changed by someone else at the same time. Reload and try again.",
        error.getMessage());
  }

  @Test
  void deadlockMapsTo409() {
    ApiControllerAdvice advice = new ApiControllerAdvice();
    advice.messages = new MessageSourceUtils(new JsonMessageSource());

    ResponseEntity<Object> response =
        advice.handleDataAccess(
            jdbcFailure(1213), new ServletWebRequest(new MockHttpServletRequest()));

    assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
    assertEquals(
        ApiErrorCodes.EDIT_CONFLICT.getCode(), ((ApiError) response.getBody()).getInternalCode());
  }

  @Test
  void lockWaitTimeoutMapsTo409() {
    ApiControllerAdvice advice = new ApiControllerAdvice();
    advice.messages = new MessageSourceUtils(new JsonMessageSource());

    ResponseEntity<Object> response =
        advice.handleDataAccess(
            jdbcFailure(1205), new ServletWebRequest(new MockHttpServletRequest()));

    assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
    assertEquals(
        ApiErrorCodes.EDIT_CONFLICT.getCode(), ((ApiError) response.getBody()).getInternalCode());
  }

  @Test
  void optimisticLockFailureIsConflict() {
    ApiControllerAdvice advice = new ApiControllerAdvice();
    advice.messages = new MessageSourceUtils(new JsonMessageSource());

    ResponseEntity<Object> response =
        advice.handleDataAccess(
            new HibernateOptimisticLockingFailureException(
                new StaleObjectStateException("com.researchspace.model.Group", 1L)),
            new ServletWebRequest(new MockHttpServletRequest()));

    ApiError error = (ApiError) response.getBody();
    assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
    assertEquals(ApiErrorCodes.EDIT_CONFLICT.getCode(), error.getInternalCode());
    assertEquals(
        "This was changed by someone else at the same time. Reload and try again.",
        error.getMessage());
  }

  @Test
  void otherDataAccessFailuresStayServerErrors() {
    ApiControllerAdvice advice = new ApiControllerAdvice();
    advice.messages = new MessageSourceUtils(new JsonMessageSource());

    ResponseEntity<Object> response =
        advice.handleDataAccess(
            jdbcFailure(1146), new ServletWebRequest(new MockHttpServletRequest()));

    assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
  }

  @Test
  void localizedModelExceptionIsResolvedAtApiBoundary() {
    ApiControllerAdvice advice = new ApiControllerAdvice();
    advice.messages = new MessageSourceUtils(new JsonMessageSource());

    ResponseEntity<Object> response =
        advice.handleLocalizedIllegalStateException(
            new LocalizedIllegalStateException(
                "validation.inventoryField.noConnectedTemplate", "Status"),
            null);

    ApiError error = (ApiError) response.getBody();
    assertEquals("Field [Status] has no connected template field", error.getMessage());
  }

  @Test
  void localizedUnsupportedOperationKeepsNotFoundMapping() {
    ApiControllerAdvice advice = new ApiControllerAdvice();
    advice.messages = new MessageSourceUtils(new JsonMessageSource());

    ResponseEntity<Object> response =
        advice.handleResourceNotFound(
            new LocalizedUnsupportedOperationException(
                "errors.inventory.field.attachmentUnsupported", "TEXT"),
            null);

    assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
    ApiError error = (ApiError) response.getBody();
    assertEquals("TEXT fields do not support file attachments", error.getMessage());
  }

  @Test
  void localizedIllegalArgumentWithNestedValidationErrorsIsResolvedAtApiBoundary() {
    ApiControllerAdvice advice = new ApiControllerAdvice();
    advice.messages = new MessageSourceUtils(new JsonMessageSource());
    ErrorList validationErrors = new ErrorList();
    validationErrors.addErrorMsgCode("validation.inventoryField.optionsNotAllowed");

    ResponseEntity<Object> response =
        advice.handleLocalizedIllegalArgumentException(
            new LocalizedIllegalArgumentException(
                "validation.inventoryField.invalidForFieldType",
                validationErrors,
                "invalid",
                "Radio"),
            null);

    assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, response.getStatusCode());
    ApiError error = (ApiError) response.getBody();
    assertEquals(
        "[invalid] is invalid for field type Radio: Some supplied values are not allowed options",
        error.getMessage());
    assertEquals(List.of(error.getMessage()), error.getErrors());
  }

  @Test
  void rejectedLatestTemplateValueMapsTo422() {
    ApiControllerAdvice advice = new ApiControllerAdvice();
    advice.messages = new MessageSourceUtils(new JsonMessageSource());
    ResponseEntity<Object> response =
        advice.handleFieldValueInvalidForLatestTemplate(
            new FieldValueInvalidForLatestTemplateException("choice", "old value"), null);
    ApiError error = (ApiError) response.getBody();
    assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, response.getStatusCode());
    assertEquals(
        "Field 'choice' has the value 'old value', which the latest template no longer allows."
            + " Change the value before updating to the latest template.",
        error.getMessage());
    assertEquals(List.of(error.getMessage()), error.getErrors());
  }

  /** As Hibernate and Spring wrap a MariaDB error. */
  private static HibernateJdbcException jdbcFailure(int errorCode) {
    return new HibernateJdbcException(
        new GenericJDBCException("failed", new SQLException("failed", "HY000", errorCode)));
  }

  @Test
  void unexpectedPersistenceErrorsDoNotExposeDatabaseDetails() {
    ApiControllerAdvice advice = new ApiControllerAdvice();
    advice.messages = new MessageSourceUtils(new JsonMessageSource());
    String internalDetails = "Deadlock executing update Container set schema = 'private'";

    ResponseEntity<Object> response =
        advice.handleAll(new DataAccessResourceFailureException(internalDetails), null);

    ApiError error = (ApiError) response.getBody();
    assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
    assertEquals("An error occurred on the server.", error.getMessage());
    assertEquals(List.of("An error occurred on the server."), error.getErrors());
    assertFalse(error.toString().contains(internalDetails));
  }

  @Test
  void exportFailureKeepsLocalizedBatchMessageWithoutInternalDetails() {
    ApiControllerAdvice advice = new ApiControllerAdvice();
    advice.messages = new MessageSourceUtils(new JsonMessageSource());

    ResponseEntity<Object> response =
        advice.handleUnsupported(new ExportFailureException("private export path"), null);

    ApiError error = (ApiError) response.getBody();
    assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
    assertEquals(ApiErrorCodes.BATCH_LAUNCH.getCode(), error.getInternalCode());
    assertEquals(
        advice.messages.getMessage("export.errors.batchLaunchFailure"), error.getMessage());
    assertEquals(List.of("An error occurred on the server."), error.getErrors());
    assertFalse(error.toString().contains("private export path"));
  }
}
