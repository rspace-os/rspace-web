package com.researchspace.documentconversion.ext;

import com.researchspace.documentconversion.spi.AbstractDocumentConversionService;
import com.researchspace.documentconversion.spi.ConversionResult;
import com.researchspace.documentconversion.spi.Convertible;
import com.researchspace.documentconversion.spi.DocumentConversionService;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MessageSourceUtils;
import java.io.File;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import org.apache.commons.lang3.time.StopWatch;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.task.TaskRejectedException;

public class AsyncDocumentConverterService extends AbstractDocumentConversionService
    implements DocumentConversionService {
  Logger log = LoggerFactory.getLogger(AsyncDocumentConverterService.class);

  /** Default for how long a caller waits for a queued or running conversion. */
  public static final int DEFAULT_WAIT_SECONDS = 30;

  public static final String BUSY_MESSAGE_KEY = "errors.gallery.documentConverterBusy";
  public static final String FAILED_MESSAGE_KEY = "errors.gallery.documentConversionFailed";

  private final AsyncDocConverterService asposeAppRunner;
  private final int waitSeconds;
  private final Supplier<String> busyMessage;
  private final Supplier<String> failedMessage;

  /**
   * Waits {@value #DEFAULT_WAIT_SECONDS} s and resolves user-facing messages from the bundled
   * catalogs in the current request's locale.
   *
   * @param asposeAppService runs the conversion on the docConverter task executor
   */
  public AsyncDocumentConverterService(AsyncDocConverterService asposeAppService) {
    this(asposeAppService, DEFAULT_WAIT_SECONDS, new MessageSourceUtils(new JsonMessageSource()));
  }

  private AsyncDocumentConverterService(
      AsyncDocConverterService asposeAppService, int waitSeconds, MessageSourceUtils messages) {
    this(
        asposeAppService,
        waitSeconds,
        () -> messages.getMessage(BUSY_MESSAGE_KEY),
        () -> messages.getMessage(FAILED_MESSAGE_KEY));
  }

  /**
   * @param asposeAppService runs the conversion on the docConverter task executor
   * @param waitSeconds how long a caller waits for a queued or running conversion
   * @param busyMessage resolves the user-facing message for a busy converter, per request
   * @param failedMessage resolves the user-facing message for a failed conversion, per request
   */
  public AsyncDocumentConverterService(
      AsyncDocConverterService asposeAppService,
      int waitSeconds,
      Supplier<String> busyMessage,
      Supplier<String> failedMessage) {
    this.asposeAppRunner = asposeAppService;
    this.waitSeconds = waitSeconds;
    this.busyMessage = busyMessage;
    this.failedMessage = failedMessage;
  }

  @Override
  public ConversionResult convert(Convertible toConvert, String outputExtension) {
    throw new UnsupportedOperationException(
        "This operation is not supported, use method variant  with specified outfile.");
  }

  @Override
  public ConversionResult convert(Convertible toConvert, String outputExtension, File outfile) {
    log.info("Submitting {}", toConvert);
    Future<ConversionResult> future;
    try {
      future = asposeAppRunner.submitAsync(toConvert, outputExtension, outfile);
    } catch (TaskRejectedException e) {
      log.warn("Document converter queue full, rejected {}", toConvert);
      return ConversionResult.busy(busyMessage.get());
    }
    try {
      StopWatch sq = new StopWatch();
      sq.start();
      ConversionResult result = future.get(waitSeconds, TimeUnit.SECONDS);
      sq.stop();
      log.info("Waited for {} millis", sq.getTime());
      return result;
    } catch (TimeoutException e) {
      future.cancel(true);
      log.warn("Gave up on converting {} after waiting {} s", toConvert, waitSeconds);
      return ConversionResult.busy(busyMessage.get());
    } catch (InterruptedException e) {
      future.cancel(true);
      Thread.currentThread().interrupt();
      log.warn("Interrupted while waiting to convert {}", toConvert);
      return ConversionResult.busy(busyMessage.get());
    } catch (ExecutionException e) {
      log.warn("Converting {} failed", toConvert, e.getCause());
      return new ConversionResult(failedMessage.get());
    }
  }

  @Override
  public boolean supportsConversion(Convertible toConvert, String to) {
    return asposeAppRunner.supportsConversion(toConvert, to);
  }
}
