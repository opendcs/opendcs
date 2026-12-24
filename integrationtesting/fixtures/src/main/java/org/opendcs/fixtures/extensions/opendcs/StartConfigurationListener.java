package org.opendcs.fixtures.extensions.opendcs;

import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.Iterator;
import java.util.Objects;
import java.util.Properties;
import java.util.ServiceLoader;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;

import org.jspecify.annotations.NonNull;
import org.junit.platform.commons.PreconditionViolationException;
import org.junit.platform.engine.support.store.Namespace;
import org.junit.platform.engine.support.store.NamespacedHierarchicalStore;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestIdentifier;
import org.opendcs.fixtures.helpers.TestResources;
import org.opendcs.fixtures.junit.Resources;
import org.opendcs.fixtures.junit.SetupState;
import org.opendcs.fixtures.junit.SessionNamespaces;
import org.opendcs.fixtures.spi.Configuration;
import org.opendcs.fixtures.spi.ConfigurationProvider;
import org.opendcs.utils.logging.OpenDcsLoggerFactory;
import org.slf4j.Logger;

import decodes.util.DecodesSettings;
import uk.org.webcompere.systemstubs.environment.EnvironmentVariables;
import uk.org.webcompere.systemstubs.properties.SystemProperties;
import uk.org.webcompere.systemstubs.security.SystemExit;

public class StartConfigurationListener implements TestExecutionListener
{
    private static final Logger log = OpenDcsLoggerFactory.getLogger();

    private final Configuration config;
    private final NamespacedHierarchicalStore<Namespace> store;
    private final ReentrantLock lock = new ReentrantLock();
    private final AtomicReference<SetupState> configState = new AtomicReference<>(SetupState.STARTING);

    public StartConfigurationListener(@NonNull String engine, NamespacedHierarchicalStore<Namespace> store)
    {
        this.store = store;
        this.config = buildConfig(Objects.requireNonNull(engine));
    }

    @Override
    public void executionStarted(@NonNull TestIdentifier testIdentifier)
    {
        if (configState.get() == SetupState.RUNNING)
        {
            return;
        }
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
                    exit.setup();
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

                    log.info("Initializing decodes.");
                    DecodesSettings settings = DecodesSettings.instance();
                    Properties props = new Properties();
                    try(InputStream propStream = config.getPropertiesFile().toURI().toURL().openStream())
                    {
                        props.load(propStream);
                    }
                    settings.loadFromUserProperties(props);

                    return config;
                }
                catch (Exception ex)
                {
                    
                    configState.set(SetupState.FAILED);
                    throw new RuntimeException(ex); // NOSONAR
                }
            }, Configuration.class);
            configState.set(config.isRunning() ? SetupState.RUNNING : SetupState.FAILED);
            log.info("Configuration started and in running state.");
        }
        finally
        {
            store.put(SessionNamespaces.OPENDCS_SETUP, Resources.CONFIG_STATE, configState.get());
            lock.unlock();
        }
    }

    private static @NonNull Configuration buildConfig(@NonNull String engine)
    {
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
        if (configProvider == null)
        {
            throw new PreconditionViolationException("No implementation found for engine '" + engine + "'.");
        }

        try
        {
            File tmp = Files.createTempDirectory("configs-" + configProvider.getImplementation()).toFile();
            var configuration = configProvider.getConfig(tmp);
            return configuration;
        }
        catch (Exception ex)
        {
            throw new PreconditionViolationException("Unable to initialize configuration.", ex);
        }
    }
}
