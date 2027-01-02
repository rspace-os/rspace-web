package com.axiope.service.cfg;

import static com.researchspace.spring.taskexecutors.ShiroThreadBindingSubjectThreadPoolExecutor.createNewExecutor;

import com.axiope.userimport.IPostUserCreationSetUp;
import com.axiope.userimport.NotifyUserPostUserCreate;
import com.researchspace.admin.service.IServerlogRetriever;
import com.researchspace.admin.service.impl.FileLocationBasedLogRetriever;
import com.researchspace.core.util.cache.DefaultTimeLimitedMemoryCache;
import com.researchspace.core.util.cache.TimeLimitedMemoryCache;
import com.researchspace.dataverse.spring.config.DataverseSpringConfig;
import com.researchspace.dryad.rspaceadapter.DryadRSpaceRepository;
import com.researchspace.figshare.rspaceadapter.FigshareRSpaceRepository;
import com.researchspace.licenseserver.model.License;
import com.researchspace.licensews.client.LicenseWSClient;
import com.researchspace.model.permissions.SecurityLogger;
import com.researchspace.repository.spi.IRepository;
import com.researchspace.service.Broadcaster;
import com.researchspace.service.CommunicationManager;
import com.researchspace.service.GlobalInitManager;
import com.researchspace.service.IApplicationInitialisor;
import com.researchspace.service.IMediaFactory;
import com.researchspace.service.RemoteLicenseService;
import com.researchspace.service.impl.AbstractContentInitializer;
import com.researchspace.service.impl.CommunicationManagerImpl;
import com.researchspace.service.impl.ContentInitializerForDevRunManager;
import com.researchspace.service.impl.DeveloperGroupSetup;
import com.researchspace.service.impl.EcatMediaFactory;
import com.researchspace.service.impl.GlobalInitManagerImpl;
import com.researchspace.service.impl.LicenseServerChecker;
import com.researchspace.service.impl.ProdContentInitializerManager;
import com.researchspace.service.impl.license.NoCheckLicenseService;
import com.researchspace.spring.taskexecutors.ShiroThreadBindingSubjectThreadPoolExecutor;
import com.researchspace.webapp.filter.AbstractSsoRemoteUserPolicy;
import com.researchspace.webapp.filter.MockRemoteUserPolicy;
import com.researchspace.webapp.filter.OpenIdRemoteUserPolicy;
import com.researchspace.webapp.filter.RemoteUserRetrievalPolicy;
import com.researchspace.webapp.filter.SAMLRemoteUserPolicy;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.DependsOn;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Profile;
import org.springframework.context.annotation.Scope;
import org.springframework.core.task.TaskExecutor;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Configuration for deployment/production */
@Configuration
@Profile({"prod", "prod-test"})
@EnableAsync
@EnableScheduling
@Import(value = DataverseSpringConfig.class)
public class ProductionConfig extends BaseConfig {
  private static final Logger SECURITY_LOG = LoggerFactory.getLogger(SecurityLogger.class);

  @Value("${deployment.sso.type}")
  private String deploymentSsoType;

  @Value("${mock.remote.username:}")
  private String mockRemoteUsername;

  @Value("${license.server.active}")
  private boolean licenseServerActive;

  @Value("${figshare.categories.path:}")
  private String figshareCategoriesPath;

  @Value("${figshare.licenses.path:}")
  private String figshareLicensesPath;

  /** Dev only: gives new users dev example content instead of production example content. */
  @Value("${rs.dev.seedData:false}")
  private boolean seedDevData;

  private @Autowired TaskExecutorConfig taskExecutorConfig;

  /** Chooses the example content new users get; the built-ins unless rs.dev.seedData is true. */
  @Bean(name = "contentInitializer")
  public AbstractContentInitializer contentInitializer() {
    if (!seedDevData) {
      return new ProdContentInitializerManager();
    }
    log.warn(
        "rs.dev.seedData is true: new users get dev example content. Never set it on a customer"
            + " server.");
    ContentInitializerForDevRunManager initializer = new ContentInitializerForDevRunManager();
    initializer.setAddProductionBuiltIns(true);
    return initializer;
  }

  @Bean()
  public CommunicationManager communicationManager() {
    CommunicationManagerImpl impl = new CommunicationManagerImpl();
    List<Broadcaster> bcasters = new ArrayList<>();
    bcasters.add(broadcaster());
    impl.setBroadcasters(bcasters);
    return impl;
  }

  @Bean(name = "postUserCreate")
  public IPostUserCreationSetUp postUserCreationSetup() {
    return new NotifyUserPostUserCreate();
  }

  @Bean(name = "indexTaskExecutor")
  TaskExecutor indexExecutor() {
    return createNewExecutor(
        taskExecutorConfig.defaultTaskExecutorCore,
        taskExecutorConfig.defaultTaskExecutorMax,
        taskExecutorConfig.indexTaskExecutorQueue);
  }

  @Bean(name = "emailTaskExecutor")
  TaskExecutor emailTaskExecutor() {
    return createNewExecutor(
        taskExecutorConfig.defaultTaskExecutorCore,
        taskExecutorConfig.defaultTaskExecutorMax,
        taskExecutorConfig.defaultTaskExecutorQueue);
  }

  @Bean(name = "archiveTaskExecutor")
  TaskExecutor archiveTaskExecutor() {
    return createNewExecutor(
        taskExecutorConfig.defaultTaskExecutorCore,
        taskExecutorConfig.defaultTaskExecutorMax,
        taskExecutorConfig.defaultTaskExecutorQueue);
  }

  @Bean(name = "signTaskExecutor")
  TaskExecutor signTaskExecutor() {
    return createNewExecutor(
        taskExecutorConfig.defaultTaskExecutorCore,
        taskExecutorConfig.defaultTaskExecutorMax,
        taskExecutorConfig.defaultTaskExecutorQueue);
  }

  @Bean(name = "externalFileTaskExecutor")
  TaskExecutor externalFileTaskExecutor() {
    return createNewExecutor(
        taskExecutorConfig.defaultTaskExecutorCore,
        taskExecutorConfig.defaultTaskExecutorMax,
        taskExecutorConfig.defaultTaskExecutorQueue);
  }

  /** Limits number of concurrent document conversions to */
  @Bean(name = "docConverter")
  TaskExecutor docConverter() {
    return ShiroThreadBindingSubjectThreadPoolExecutor.createNewExecutor(
        taskExecutorConfig.docConverterTaskExecutorCore,
        taskExecutorConfig.docConverterTaskExecutorMax,
        taskExecutorConfig.docConverterTaskExecutorQueue);
  }

  @Bean(name = "slackRequestExecutor")
  TaskExecutor slackRequestExecutor() {
    return ShiroThreadBindingSubjectThreadPoolExecutor.createNewExecutor(
        taskExecutorConfig.defaultTaskExecutorCore,
        taskExecutorConfig.defaultTaskExecutorMax,
        taskExecutorConfig.defaultTaskExecutorQueue);
  }

  @Bean
  public IApplicationInitialisor licenseServerChecker() {
    LicenseServerChecker rc = new LicenseServerChecker();
    rc.setLicenseService(licenseService());
    return rc;
  }

  /** The real production config that should be run in production */
  @Bean
  @Profile("!prod-test")
  public GlobalInitManager globalInitManager(
      @Qualifier("dBDataIntegrityChecker") IApplicationInitialisor dBDataIntegrityChecker,
      @Qualifier("indexer") IApplicationInitialisor indexer) {
    GlobalInitManagerImpl mgr = new GlobalInitManagerImpl();
    List<IApplicationInitialisor> inits = new ArrayList<>();
    inits.add(licenseServerChecker());
    inits.add(fileStoreRootDetector());
    inits.add(indexer);
    inits.add(chemistryIndexer());
    inits.add(chemistryImageUpdater());
    inits.add(integrationsHandlerInitialisor());
    inits.add(sampleTemplateAppInitialiser());
    // no-op unless rs.dev.groupcreation=true and the dev-test seed users exist
    inits.add(devGrpSetup());
    inits.add(customForms());
    // should be last
    inits.add(dBDataIntegrityChecker);
    inits.add(systemConfigurationUpdater());
    inits.add(sharedSnippetsFolderCreator());
    inits.add(sanityChecker());
    mgr.setApplicationInitialisors(inits);
    return mgr;
  }

  @Bean
  public IApplicationInitialisor devGrpSetup() {
    return new DeveloperGroupSetup();
  }

  /** Removes sanity checker from test setup */
  @Bean
  @Profile("!prod")
  public GlobalInitManager globalInitManagerTest(
      @Qualifier("indexer") IApplicationInitialisor indexer) {
    GlobalInitManagerImpl mgr = new GlobalInitManagerImpl();
    List<IApplicationInitialisor> inits = new ArrayList<>();
    inits.add(loadfromCSV());
    inits.add(indexer);
    inits.add(chemistryIndexer());

    inits.add(chemistryImageUpdater());
    inits.add(licenseServerChecker());
    inits.add(sharedSnippetsFolderCreator());
    mgr.setApplicationInitialisors(inits);
    return mgr;
  }

  /**
   * Creates a new {@link IRepository} bean for Figshare.
   *
   * @return the repository adapter
   */
  @Bean(name = "figshareRepository")
  @Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
  public IRepository figshareRepository() {
    FigshareRSpaceRepository repo = new FigshareRSpaceRepository();
    try {
      if (StringUtils.isNotBlank(figshareLicensesPath)
          && StringUtils.isNotBlank(figshareCategoriesPath)) {
        log.debug(
            "Setting Figshare categories and licenses from static files, "
                + "Categories: [{}]  Licenses: {}",
            figshareCategoriesPath,
            figshareLicensesPath);
        repo.setStaticFigshareConfig(
            Files.readString(Path.of(figshareLicensesPath)),
            Files.readString(Path.of(figshareCategoriesPath)));
        log.debug("Licenses are: {}", repo.getFigshareLicenses());
      }
    } catch (Exception e) {
      log.error("Error setting static categories and subjects from JSON file: {}", e.getMessage());
    }
    logSettingRepositoryImplementation(repo);
    return repo;
  }

  /**
   * Creates a new {@link IRepository} bean for Dryad.
   *
   * @return the repository adapter
   */
  @Bean(name = "dryadRepository")
  @Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
  public IRepository dryadRepository() {
    DryadRSpaceRepository repo = new DryadRSpaceRepository();
    logSettingRepositoryImplementation(repo);
    return repo;
  }

  /** Gets a REST client for test license server, */
  @Bean
  public RemoteLicenseService licenseService() {
    if (licenseServerActive) {
      log.info("License server active.");
      return new LicenseWSClient();
    } else {
      log.info("License server disabled. Using 'no check' RemoteLicenseService implementation.");
      return new NoCheckLicenseService();
    }
  }

  @Bean
  @Scope(value = ConfigurableBeanFactory.SCOPE_PROTOTYPE)
  public TimeLimitedMemoryCache<License> licenseCache() {
    DefaultTimeLimitedMemoryCache<License> rc = new DefaultTimeLimitedMemoryCache<>();
    // 3 day cache
    rc.setCacheTimeMillis((long) (3 * 24 * 60 * 60 * 1000));
    return rc;
  }

  // the TEST warning must not be logged before logging.dir is applied
  @DependsOn("loggingInitializer")
  @Bean
  protected RemoteUserRetrievalPolicy remoteUserRetrievalPolicy() {
    boolean standalone = deploymentPropertyConfig.isStandalone();
    if ("SAML".equalsIgnoreCase(deploymentSsoType)) {
      return new SAMLRemoteUserPolicy();
    } else if ("openid".equalsIgnoreCase(deploymentSsoType)) {
      return new OpenIdRemoteUserPolicy();
    } else if ("TEST".equalsIgnoreCase(deploymentSsoType)) {
      if (!standalone) {
        warnAboutTestSso();
      }
      return new MockRemoteUserPolicy();
    } else if (standalone && StringUtils.isBlank(deploymentSsoType)) {
      return new AbstractSsoRemoteUserPolicy() {
        @Override
        public String getRemoteUser(HttpServletRequest request) {
          return null;
        }
      };
    }
    // leaves out TEST, so that admins don't pick a value that logs every visitor in as one account
    throw new IllegalStateException(
        String.format(
            "deployment.sso.type is '%s'. Supported values are SAML and openid. An empty value is"
                + " allowed only when deployment.standalone=true.",
            deploymentSsoType));
  }

  private void warnAboutTestSso() {
    String warning =
        "deployment.sso.type is TEST, "
            + (StringUtils.isBlank(mockRemoteUsername)
                ? "but mock.remote.username is not set."
                : "so every visitor is logged in as '"
                    + mockRemoteUsername
                    + "' (mock.remote.username).")
            + " Never use TEST on a real server.";
    SECURITY_LOG.warn(warning);
    String frame = "*".repeat(100);
    log.warn("\n{}\n{}\n{}", frame, warning, frame);
  }

  /** For parsing real log files */
  @Bean
  IServerlogRetriever serverlogRetriever() {
    return new FileLocationBasedLogRetriever();
  }

  @Bean
  protected IMediaFactory mediaFactory() {
    EcatMediaFactory rc = new EcatMediaFactory();
    rc.setMaxImageMemorySize(maxTiffConversionSize);
    return rc;
  }

  private void logSettingRepositoryImplementation(IRepository repo) {
    log.debug("Setting in repository implementation {}", repo);
  }
}
