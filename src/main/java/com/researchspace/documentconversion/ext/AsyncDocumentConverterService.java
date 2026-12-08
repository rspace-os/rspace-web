package com.researchspace.documentconversion.ext;

import com.researchspace.documentconversion.spi.AbstractDocumentConversionService;
import com.researchspace.documentconversion.spi.ConversionResult;
import com.researchspace.documentconversion.spi.Convertible;
import com.researchspace.documentconversion.spi.DocumentConversionService;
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

  private final AsyncDocConverterService asposeAppRunner;
  private final int waitSeconds;
  private final Supplier<String> busyMessage;

  /**
   * @param asposeAppService runs the conversion on the docConverter task executor
   * @param waitSeconds how long a caller waits for a queued or running conversion
   * @param busyMessage resolves the user-facing message for a busy converter
   */
  public AsyncDocumentConverterService(
      AsyncDocConverterService asposeAppService, int waitSeconds, Supplier<String> busyMessage) {
    this.asposeAppRunner = asposeAppService;
    this.waitSeconds = waitSeconds;
    this.busyMessage = busyMessage;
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
      return new ConversionResult("Document conversion failed");
    }
  }

  @Override
  public boolean supportsConversion(Convertible toConvert, String to) {
    return asposeAppRunner.supportsConversion(toConvert, to);
  }
}
