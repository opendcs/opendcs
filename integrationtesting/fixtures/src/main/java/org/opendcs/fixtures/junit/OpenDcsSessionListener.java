package org.opendcs.fixtures.junit;

import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.io.File;
import java.nio.file.Files;
import java.util.Iterator;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.concurrent.atomic.AtomicBoolean;

import org.jspecify.annotations.NonNull;
import org.junit.platform.engine.support.store.Namespace;
import org.junit.platform.engine.support.store.NamespacedHierarchicalStore;
import org.junit.platform.launcher.LauncherSession;
import org.junit.platform.launcher.LauncherSessionListener;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestIdentifier;
import org.opendcs.fixtures.spi.Configuration;
import org.opendcs.fixtures.spi.ConfigurationProvider;
import org.opendcs.utils.logging.OpenDcsLoggerFactory;
import org.openide.util.lookup.ServiceProvider;
import org.slf4j.Logger;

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

        public StartConfiguration(Configuration config, NamespacedHierarchicalStore<Namespace> store)
        {
            this.config = Objects.requireNonNull(config);
            this.store = store;
        }

        @Override
        public void executionStarted(@NonNull TestIdentifier testIdentifier)
        {
            if (testIdentifier.isTest()) 
            {
                    store.computeIfAbsent(Namespaces.OPENDCS_SETUP, "CONFIG", key ->
                    {
                        log.info("I would now start the configuration.");
                        return config;
                    }, Configuration.class);
            }
            
        }
    }
}
