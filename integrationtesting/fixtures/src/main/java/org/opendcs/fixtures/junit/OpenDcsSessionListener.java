package org.opendcs.fixtures.junit;

import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.File;
import java.nio.file.Files;
import java.util.Iterator;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;

import org.jspecify.annotations.NonNull;
import org.junit.platform.engine.support.store.Namespace;
import org.junit.platform.engine.support.store.NamespacedHierarchicalStore;
import org.junit.platform.launcher.LauncherSession;
import org.junit.platform.launcher.LauncherSessionListener;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestIdentifier;
import org.junit.platform.launcher.TestPlan;
import org.opendcs.fixtures.helpers.TestResources;
import org.opendcs.fixtures.spi.Configuration;
import org.opendcs.fixtures.spi.ConfigurationProvider;
import org.opendcs.utils.logging.OpenDcsLoggerFactory;
import org.openide.util.lookup.ServiceProvider;
import org.slf4j.Logger;

import uk.org.webcompere.systemstubs.environment.EnvironmentVariables;
import uk.org.webcompere.systemstubs.security.SystemExit;
import uk.org.webcompere.systemstubs.properties.SystemProperties;

@ServiceProvider(service = LauncherSessionListener.class)
public class OpenDcsSessionListener implements LauncherSessionListener
{
    private static final Logger log = OpenDcsLoggerFactory.getLogger();
    @Override
    public void launcherSessionOpened(@NonNull LauncherSession session)
    {
        
        log.warn("CREATING CONFIGURATION");
        String engine = System.getProperty("opendcs.test.engine");
        assumeFalse(engine == null, "You must set the provide 'opendcs.test.engine' in a system property to run the tests against");
        
        ServiceLoader<ConfigurationProvider> loader = ServiceLoader.load(ConfigurationProvider.class);
        Iterator<ConfigurationProvider> configs = loader.iterator();

        ConfigurationProvider configProvider = null;
        while(configs.hasNext())
        {
            ConfigurationProvider configProviderTmp = configs.next();
            if (engine.equals(configProviderTmp.getImplementation()))
            {
                configProvider = configProviderTmp;
            }
        }
        assumeFalse(configProvider == null, "No implementation found for engine '" + engine + "'.");
        
        try
        {
            File tmp = Files.createTempDirectory("configs-"+configProvider.getImplementation()).toFile();
            var configuration = configProvider.getConfig(tmp);
            session.getLauncher().registerTestExecutionListeners(new StartConfiguration(configuration, session.getStore()));
        }
        catch (Exception ex)
        {
            fail("Unable to initialize configuration.", ex);
        }
    }

    public static class StartConfiguration implements TestExecutionListener
    {
        private final Configuration config;
        private final NamespacedHierarchicalStore<Namespace> store;
        private final ReentrantLock lock = new ReentrantLock();
        private final AtomicReference<SETUP_STATE> configState = new AtomicReference<>(SETUP_STATE.STARTING);

        public StartConfiguration(Configuration config, NamespacedHierarchicalStore<Namespace> store)
        {
            this.config = Objects.requireNonNull(config);
            this.store = store;
        }

        @Override
        public void executionStarted(@NonNull TestIdentifier testIdentifier)
        {
            log.info("{}: Current State {}", testIdentifier.getDisplayName(), configState.get());
            // if (testIdentifier.isTest()) 
            // {
                log.info("Checking {}", testIdentifier.getDisplayName());
                assumeTrue(configState.get() != SETUP_STATE.FAILED);
                if (configState.get() == SETUP_STATE.RUNNING)
                {
                    log.info("Running, just go");
                    return;
                }
                log.info("Getting lock");
                lock.lock();
                try
                {
                    log.info("Creating System STub elements.");
                    final var exit = store.computeIfAbsent(SessionNamespaces.OPENDCS_SETUP, Resources.EXIT_STUB,
                                                           key -> new SystemExit(), SystemExit.class);
                    final var environment = store.computeIfAbsent(SessionNamespaces.OPENDCS_SETUP, Resources.ENVIRONMENT_STUB,
                                                           key -> new EnvironmentVariables(),
                                                           EnvironmentVariables.class);
                    final var properties = store.computeIfAbsent(SessionNamespaces.OPENDCS_SETUP, Resources.PROPERTIES_STUB,
                                                           key -> new SystemProperties(), SystemProperties.class);
                    log.info("Starting configuration");
                    store.computeIfAbsent(SessionNamespaces.OPENDCS_SETUP, Resources.CONFIGURATION, key ->
                    {
                        try
                        {
                            log.info("Starting services.");
                            properties.setup();
                            environment.setup();
                            File userDir = config.getUserDir();
                            log.info("DCSTOOL_USERDIR="+userDir);
                            environment.set("DCSTOOL_USERDIR",userDir.getAbsolutePath());
                            properties.set("DCSTOOL_USERDIR",userDir.getAbsolutePath());
                            properties.set("INPUT_DATA",new File(TestResources.resourceDir,"/shared").getAbsolutePath());
                            properties.set("APP_NAME", "test-apps");
                            properties.set("logback.configurationFile", System.getProperty("DCSTOOL_HOME")+"/logback.xml");
                            config.getEnvironment().forEach((k,v) -> environment.set(k,v));
                            config.start(exit, environment, properties);
                            log.info("Configuration started.");
                            return config;
                        }
                        catch (Exception ex)
                        {
                            configState.set(SETUP_STATE.FAILED);
                            fail(ex);
                            // never gets here given the fail, just making the compiler happy about return paths.
                            throw new RuntimeException(ex); // NOSONAR
                        }
                    }, Configuration.class);
                    configState.set(config.isRunning() ? SETUP_STATE.RUNNING : SETUP_STATE.FAILED);    
                    log.info("Configuration started and in running state.");
                }
                finally
                {
                    lock.unlock();
                }
                log.info("end of execution started.");
            // }
            // else
            // {
            //     log.info("Not a test?");
            // }
        }
    }

    public enum SETUP_STATE
    {
        STARTING,
        RUNNING,
        FAILED
    };

}
