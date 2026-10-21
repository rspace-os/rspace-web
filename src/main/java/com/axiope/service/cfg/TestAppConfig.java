package com.axiope.service.cfg;

import static com.researchspace.spring.taskexecutors.ShiroThreadBindingSubjectThreadPoolExecutor.createNewExecutor;

import com.axiope.userimport.IPostUserCreationSetUp;
import com.axiope.userimport.NullOpPostUserCreate;
import com.researchspace.admin.service.IServerlogRetriever;
import com.researchspace.admin.service.impl.FileLocationBasedLogRetriever;
import com.researchspace.core.util.cache.DefaultTimeLimitedMemoryCache;
import com.researchspace.core.util.cache.TimeLimitedMemoryCache;
import com.researchspace.document.importer.ExternalFileImporter;
import com.researchspace.document.importer.MSWordImporter;
import com.researchspace.documentconversion.ext.ConversionSidecarClientFactory;
import com.researchspace.documentconversion.ext.PdfConversionClient;
import com.researchspace.documentconversion.spi.CompositeDocumentConvertor;
import com.researchspace.documentconversion.spi.DocumentConversionService;
import com.researchspace.dryad.rspaceadapter.DryadRSpaceRepository;
import com.researchspace.figshare.rspaceadapter.FigshareRSpaceRepository;
import com.researchspace.licenseserver.model.License;
import com.researchspace.repository.spi.IRepository;
import com.researchspace.repository.spi.StubRepositoryImpl;
import com.researchspace.service.Broadcaster;
import com.researchspace.service.CommunicationManager;
import com.researchspace.service.GlobalInitManager;
import com.researchspace.service.IApplicationInitialisor;
import com.researchspace.service.IMediaFactory;
import com.researchspace.service.RemoteLicenseService;
import com.researchspace.service.impl.CommunicationManagerImpl;
import com.researchspace.service.impl.DeveloperGroupSetup;
import com.researchspace.service.impl.DummyConversionService;
import com.researchspace.service.impl.EcatMediaFactory;
import com.researchspace.service.impl.GlobalInitManagerImpl;
import com.researchspace.service.impl.LicenseServerChecker;
import com.researchspace.service.impl.PdfThenPngConverter;
import com.researchspace.service.impl.license.NoCheckLicenseService;
import com.researchspace.snapgene.wclient.SnapgeneWSClient;
import com.researchspace.snapgene.wclient.SnapgeneWSClientImpl;
import com.researchspace.webapp.filter.MockRemoteUserPolicy;
import com.researchspace.webapp.filter.RemoteUserRetrievalPolicy;
import com.researchspace.webapp.integrations.snapgene.SnapgeneDummy;
import io.vavr.control.Option;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Profile;
import org.springframework.context.annotation.Scope;
import org.springframework.core.task.TaskExecutor;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Run profile spring configuration used for running the web application in test/dev environments.
 *
 * <p>Legacy: being replaced by the prod profile plus dev properties. web.xml defaults to prod.<br>
 * Activate using property -Dspring.profiles.active=run
 */
@Configuration
@Import(ConversionSidecarClientFactory.Settings.class)
@Profile("run")
@EnableAsync
@EnableScheduling
public class TestAppConfig extends BaseConfig {

  @Value("${conversion.url:}")
  private String conversionUrl;

  @Autowired private ConversionSidecarClientFactory.Settings conversionSettings;

  @Bean(name = "postUserCreate")
  public IPostUserCreationSetUp postUserCreationSetup() {
    return new NullOpPostUserCreate();
  }

  @Bean
  public CommunicationManager communicationManager() {
    CommunicationManagerImpl impl = new CommunicationManagerImpl();
    List<Broadcaster> bcasters = new ArrayList<Broadcaster>();
    bcasters.add(broadcaster());
    impl.setBroadcasters(bcasters);
    return impl;
  }

  @Bean(name = "indexTaskExecutor")
  TaskExecutor indexExecutor() {
    // very low capacity for testing
    return createNewExecutor(1, 3, 5000);
  }

  @Bean(name = "emailTaskExecutor")
  TaskExecutor emailTaskExecutor() {
    // very low capacity for testing
    return createNewExecutor(1, 3, 10);
  }

  @Bean(name = "archiveTaskExecutor")
  TaskExecutor archiveTaskExecutor() {
    // very low capacity for testing
    return createNewExecutor(1, 3, 10);
  }

  @Bean(name = "signTaskExecutor")
  TaskExecutor signTaskExecutor() {
    // very low capacity for testing
    return createNewExecutor(2, 6, 10);
  }

  @Bean(name = "docConverter")
  TaskExecutor docConverter() {
    // very low capacity for testing
    return createNewExecutor(1, 2, 10);
  }

  @Bean(name = "slackRequestExecutor")
  TaskExecutor slackRequestExecutor() {
    // very low capacity for testing
    return createNewExecutor(1, 2, 10);
  }

  @Bean(name = "externalFileTaskExecutor")
  TaskExecutor externalFileTaskExecutor() {
    return createNewExecutor(2, 5, 10);
  }

  @Bean
  public IApplicationInitialisor licenseServerChecker() {
    return new LicenseServerChecker();
  }

  @Bean
  public GlobalInitManager globalInitManager(
      @Qualifier("dBDataIntegrityChecker") IApplicationInitialisor dBDataIntegrityChecker,
      @Qualifier("indexer") IApplicationInitialisor indexer) {
    GlobalInitManagerImpl mgr = new GlobalInitManagerImpl();
    List<IApplicationInitialisor> inits = new ArrayList<IApplicationInitialisor>();
    inits.add(fileStoreRootDetector());
    inits.add(indexer);
    inits.add(chemistryIndexer());
    inits.add(chemistryImageUpdater());
    // must be before devGrpSetup
    inits.add(sampleTemplateAppInitialiser());
    inits.add(devGrpSetup());
    inits.add(integrationsHandlerInitialisor());
    inits.add(dBDataIntegrityChecker);
    inits.add(systemConfigurationUpdater());
    inits.add(customForms());
    inits.add(sharedSnippetsFolderCreator());
    inits.add(sanityChecker()); // must be last
    mgr.setApplicationInitialisors(inits);
    return mgr;
  }

  @Bean
  public IApplicationInitialisor devGrpSetup() {
    return new DeveloperGroupSetup();
  }

  @Bean
  public IRepository repository() {
    return new StubRepositoryImpl();
  }

  /** Gets a dummy license client that allows for everything without connecting to license server */
  @Bean
  public RemoteLicenseService licenseService() {
    return new NoCheckLicenseService();
  }

  /**
   * For testing, just cache for 1 minute.
   *
   * @return
   */
  @Bean
  @Scope(value = ConfigurableBeanFactory.SCOPE_PROTOTYPE)
  public TimeLimitedMemoryCache<License> licenseCache() {
    DefaultTimeLimitedMemoryCache<License> rc = new DefaultTimeLimitedMemoryCache<>();
    rc.setCacheTimeMillis(Long.valueOf(60 * 1000));
    return rc;
  }

  /**
   * Returns log file parser
   *
   * @return
   */
  @Bean
  public IServerlogRetriever serverlogRetriever() {
    return new FileLocationBasedLogRetriever();
  }

  @Bean
  protected IMediaFactory mediaFactory() {
    EcatMediaFactory rc = new EcatMediaFactory();
    rc.setMaxImageMemorySize(maxTiffConversionSize);
    return rc;
  }

  @Bean
  protected RemoteUserRetrievalPolicy remoteUserRetrievalPolicy() {
    return new MockRemoteUserPolicy();
  }

  @Bean
  public DocumentConversionService dummyDocumentConversionService() {
    DummyConversionService rc = new DummyConversionService();
    return rc;
  }

  @Bean
  DocumentConversionService compositeDocumentConverter() {
    CompositeDocumentConvertor composite = new CompositeDocumentConvertor();
    List<DocumentConversionService> delegates = new ArrayList<>();
    delegates.add(baseDocConverterConfig.pdfToImageConverter());
    if (conversionUrl.isBlank()) {
      delegates.add(dummyDocumentConversionService());
    } else {
      ConversionSidecarClientFactory.Clients clients =
          ConversionSidecarClientFactory.create(conversionUrl, conversionSettings);
      PdfConversionClient pdfClient = clients.pdf();
      delegates.add(
          new PdfThenPngConverter(pdfClient, baseDocConverterConfig.pdfToImageConverter()));
      delegates.add(pdfClient);
      delegates.add(clients.word());
      log.info("Using the configured Gotenberg and JODConverter sidecar.");
    }
    composite.setDelegates(delegates);
    return composite;
  }

  @Bean
  ExternalFileImporter externalWordFileImporter() {
    return new MSWordImporter(compositeDocumentConverter());
  }

  /**
   * Creates a Snapgene WS client or
   *
   * @return
   */
  @Bean
  SnapgeneWSClient snapgeneWSClient() {
    return Option.of(snapGeneWebUrl)
        .toTry()
        .mapTry(URI::new)
        .peek(uri -> log.info("Creating SnapgeneClient at {}", uri))
        .<SnapgeneWSClient>map(
            url -> new SnapgeneWSClientImpl(url, baseDocConverterConfig.customerIDSupplier()))
        .getOrElse(this::dummySnapgene);
  }

  SnapgeneDummy dummySnapgene() {
    log.info("Creating a SnapgeneDummy  implementation");
    return new SnapgeneDummy();
  }

  @Bean(name = "figshareRepository")
  @Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
  public IRepository figshareRepository() {
    FigshareRSpaceRepository rc = new FigshareRSpaceRepository();
    log.debug("Setting in repository implementation {}", rc);
    return rc;
  }

  /**
   * Creates a new {@link IRepository} bean for Dryad.
   *
   * @return the repository adapter
   */
  @Bean(name = "dryadRepository")
  @Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
  public IRepository dryadRepository() {
    DryadRSpaceRepository rc = new DryadRSpaceRepository();
    log.debug("Setting in repository implementation {}", rc);
    return rc;
  }
}
