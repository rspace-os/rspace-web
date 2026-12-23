package com.researchspace.webapp.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.researchspace.license.InactiveLicenseTestService;
import com.researchspace.licensews.LicenseExpiredException;
import com.researchspace.model.User;
import com.researchspace.service.UserConnectionManager;
import com.researchspace.service.impl.license.NoCheckLicenseService;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.Signature;
import org.aspectj.lang.reflect.MethodSignature;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
public class ServiceLoggerAspectTest {
  @Mock JoinPoint joinpoint;
  @Mock Signature signature;
  @Mock ProceedingJoinPoint serviceCall;
  @Mock MethodSignature serviceSignature;
  private ServiceLoggerAspct aspect;

  private final EventCapture logs = new EventCapture();
  private final Logger logger = (Logger) LogManager.getLogger(ServiceLoggerAspct.class);
  private Level levelBefore;

  @BeforeEach
  public void setUp() {
    aspect = new ServiceLoggerAspct();
    aspect.setLicenseService(new NoCheckLicenseService());
    logs.start();
    logger.addAppender(logs);
    levelBefore = logger.getLevel();
  }

  @AfterEach
  public void removeLogCapture() {
    logger.setLevel(levelBefore);
    logger.removeAppender(logs);
    logs.stop();
  }

  @Test
  public void fastCallAtInfoDoesNotFormatArguments() throws Throwable {
    logger.setLevel(Level.INFO);
    ReflectionTestUtils.setField(aspect, "slowTransactionTimeThreshold", 60_000);
    givenServiceCall();
    when(serviceCall.proceed()).thenReturn("result");

    assertEquals("result", aspect.doAccessCheckAndProfile(serviceCall));

    verify(serviceCall, never()).getArgs();
    verify(serviceSignature, never()).getMethod();
    assertThat(logs.events).isEmpty();
  }

  @Test
  public void slowCallAtInfoLogsArgumentsAfterTheCall() throws Throwable {
    logger.setLevel(Level.INFO);
    ReflectionTestUtils.setField(aspect, "slowTransactionTimeThreshold", -1);
    CountingArg arg = new CountingArg();
    givenServiceCall();
    givenArgumentsAreFormatted(arg);
    when(serviceCall.proceed())
        .thenAnswer(
            invocation -> {
              assertEquals(0, arg.toStringCalls);
              return "result";
            });

    aspect.doAccessCheckAndProfile(serviceCall);

    assertEquals(1, arg.toStringCalls);
    assertEquals(1, logs.events.size());
    assertEquals(Level.WARN, logs.events.get(0).getLevel());
    assertThat(logs.events.get(0).getMessage().getFormattedMessage())
        .matches(
            "Execution time longer than -1 ms \\(\\d+ ms\\)\\. In method \\[toString\\] in class"
                + " \\[java\\.lang\\.Object\\] with args: countingArg");
  }

  @Test
  public void slowCallAtInfoReturnsTheResultWhenArgumentsCannotBeFormatted() throws Throwable {
    logger.setLevel(Level.INFO);
    ReflectionTestUtils.setField(aspect, "slowTransactionTimeThreshold", -1);
    givenServiceCall();
    givenArgumentsAreFormatted(new ThrowingArg());
    when(serviceCall.proceed()).thenReturn("result");

    assertEquals("result", aspect.doAccessCheckAndProfile(serviceCall));

    assertEquals(2, logs.events.size());
    assertEquals(Level.WARN, logs.events.get(0).getLevel());
    assertInstanceOf(IllegalStateException.class, logs.events.get(0).getThrown());
    assertThat(logs.events.get(1).getMessage().getFormattedMessage())
        .matches(
            "Execution time longer than -1 ms \\(\\d+ ms\\)\\. In method \\[toString\\] in class"
                + " \\[java\\.lang\\.Object\\]");
  }

  @Test
  public void debugLevelReusesTheMethodInfoForTheSlowCallWarning() throws Throwable {
    logger.setLevel(Level.DEBUG);
    ReflectionTestUtils.setField(aspect, "slowTransactionTimeThreshold", -1);
    CountingArg arg = new CountingArg();
    givenServiceCall();
    givenArgumentsAreFormatted(arg);
    when(serviceCall.proceed()).thenReturn("result");

    aspect.doAccessCheckAndProfile(serviceCall);

    assertEquals(1, arg.toStringCalls);
    assertEquals(3, logs.events.size());
    String methodInfo = "In method [toString] in class [java.lang.Object] with args: countingArg";
    assertEquals(methodInfo, logs.events.get(0).getMessage().getFormattedMessage());
    assertThat(logs.events.get(1).getMessage().getFormattedMessage())
        .startsWith("ServiceLogger.profile(): Method [toString] execution time: ");
    assertThat(logs.events.get(2).getMessage().getFormattedMessage()).endsWith(methodInfo);
  }

  private void givenServiceCall() throws Throwable {
    when(serviceCall.getSignature()).thenReturn(serviceSignature);
    when(serviceSignature.getName()).thenReturn("toString");
  }

  private void givenArgumentsAreFormatted(Object... args) throws Exception {
    when(serviceSignature.getMethod()).thenReturn(Object.class.getMethod("toString"));
    when(serviceSignature.getDeclaringTypeName()).thenReturn(Object.class.getName());
    when(serviceCall.getArgs()).thenReturn(args);
  }

  private static class CountingArg {
    int toStringCalls;

    @Override
    public String toString() {
      toStringCalls++;
      return "countingArg";
    }
  }

  private static class ThrowingArg {
    @Override
    public String toString() {
      throw new IllegalStateException("lazy collection not initialised");
    }
  }

  private static class EventCapture extends AbstractAppender {
    final List<LogEvent> events = new ArrayList<>();

    EventCapture() {
      super("serviceLoggerAspectCapture", null, null, false, Property.EMPTY_ARRAY);
    }

    @Override
    public void append(LogEvent event) {
      if (ServiceLoggerAspct.class.getName().equals(event.getLoggerName())) {
        events.add(event.toImmutable());
      }
    }
  }

  @Test
  public void testGetTRuncatedArgumentDoesnotThrowNPE() {
    ServiceLoggerAspct sla = new ServiceLoggerAspct();
    sla.getTruncatedArgumentString(5, null);
    sla.getTruncatedArgumentString(5, new Object[] {null});
    assertThat(sla.getTruncatedArgumentString(5, new Object[] {"LongerThanLimit"}).length())
        .isLessThan("LongerThanLimit".length());
  }

  @Test
  public void hidesCredentialsWhenLoggingNewAppConfigConnections() throws Exception {
    Method method =
        UserConnectionManager.class.getMethod(
            "saveWithNewAppConfigElementSet",
            Map.class,
            String.class,
            String.class,
            String.class,
            boolean.class,
            User.class);
    ProceedingJoinPoint joinPoint = mock(ProceedingJoinPoint.class);
    MethodSignature methodSignature = mock(MethodSignature.class);
    when(joinPoint.getSignature()).thenReturn(methodSignature);
    when(methodSignature.getMethod()).thenReturn(method);
    when(methodSignature.getDeclaringTypeName()).thenReturn(UserConnectionManager.class.getName());

    String logMessage = aspect.methodInfo(joinPoint, method.getName());
    verify(joinPoint, never()).getArgs();

    assertThat(logMessage).contains("(args hidden)");
  }

  @Test
  public void testInvalidLicenseThrowsException() {
    aspect.setLicenseService(new InactiveLicenseTestService());
    when(joinpoint.getSignature()).thenReturn(signature);
    assertThrows(LicenseExpiredException.class, () -> aspect.assertValidLicense(joinpoint));
  }
}
