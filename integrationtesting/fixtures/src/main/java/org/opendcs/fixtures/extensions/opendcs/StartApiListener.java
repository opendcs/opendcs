package org.opendcs.fixtures.extensions.opendcs;

import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;

import org.jspecify.annotations.NonNull;
import org.junit.platform.commons.PreconditionViolationException;
import org.junit.platform.engine.support.store.Namespace;
import org.junit.platform.engine.support.store.NamespacedHierarchicalStore;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestIdentifier;
import org.opendcs.fixtures.TomcatServer;
import org.opendcs.fixtures.configurations.cwms.CwmsOracleConfiguration;
import org.opendcs.fixtures.helpers.SystemHelpers;
import org.opendcs.fixtures.junit.Resources;
import org.opendcs.fixtures.junit.SessionNamespaces;
import org.opendcs.fixtures.junit.SetupState;
import org.opendcs.fixtures.spi.Configuration;
import org.opendcs.utils.logging.OpenDcsLoggerFactory;
import org.slf4j.Logger;

import io.restassured.RestAssured;
import jakarta.ws.rs.core.Response;

import static io.restassured.RestAssured.given;
import static org.opendcs.fixtures.assertions.Waiting.assertResultWithinTimeFrame;

public class StartApiListener implements TestExecutionListener
{
    private static final Logger log = OpenDcsLoggerFactory.getLogger();
    private final NamespacedHierarchicalStore<Namespace> store;
    private final ReentrantLock lock = new ReentrantLock();
    private final AtomicReference<SetupState> apiState = new AtomicReference<>(SetupState.STARTING);

    public StartApiListener(@NonNull NamespacedHierarchicalStore<Namespace> store)
    {
        this.store = store;
    }

    @Override
    public void executionStarted(@NonNull TestIdentifier testIdentifier)
    {
        if (apiState.get() == SetupState.RUNNING || apiState.get() == SetupState.NOT_AVAILABLE)
        {
            return;
        }
        lock.lock();
        try
        {
            
            final var configuration = store.get(SessionNamespaces.OPENDCS_SETUP, Resources.CONFIGURATION, Configuration.class);
            if (configuration == null)
            {
                apiState.set(SetupState.FAILED);
                throw new PreconditionViolationException("Test Configuration is not ready?");
            }
            if (configuration.supportsRestApi())
            {
                apiState.set(SetupState.FAILED);
                log.info("Starting Api.");
                
                store.computeIfAbsent(SessionNamespaces.API_SETUP, Resources.API_INSTANCE, key ->
                {
                    try
                    {
                        var tomcatInstance = startTomcat(store, configuration);
                        RestAssured.baseURI = "http://localhost";
                        RestAssured.port = tomcatInstance.getPort();
                        RestAssured.basePath = "odcsapi";
                        healthCheck();
                        TomcatServer.setupTestUser(configuration.getOpenDcsDatabase(), configuration);
                        apiState.set(SetupState.RUNNING);
                        return tomcatInstance;
                    }
                    catch(Throwable t)
                    {
                        throw new PreconditionViolationException("Unable to initialize API.", t);
                    }
                }, TomcatServer.class);
                
            }
            else
            {
                apiState.set(SetupState.NOT_AVAILABLE);
            }

        }
        finally
        {
            store.put(SessionNamespaces.API_SETUP, Resources.API_STATE, apiState.get());
            lock.unlock();
        }
    }

    private static void healthCheck() throws Exception
	{
        assertResultWithinTimeFrame(i ->
        {
            // do we need to call all of them? no.
			// Is there a more reasonable natural way to test these? also no.
			return 
            	given()
					.when()
					.get("/health/started")
					.then()
					.extract()
					.statusCode() == Response.Status.OK.getStatusCode()
                &&
				given()
					.when()
					.get("/health/ready")
					.then()
					.extract()
					.statusCode() == Response.Status.OK.getStatusCode()
                &&
				given()
					.when()
					.get("/health/live")
					.then()
					.extract()
					.statusCode() == Response.Status.OK.getStatusCode();
        },
        1, TimeUnit.MINUTES, 
        3, TimeUnit.SECONDS,
        "api server not available in reasonable time");
	}

     private TomcatServer startTomcat(NamespacedHierarchicalStore<Namespace> store, Configuration configuration) throws Exception
	{
        // TODO: Move to individual configuration
        if(CwmsOracleConfiguration.NAME.equals(configuration.getName()))
		{
			System.setProperty(TomcatServer.DB_DRIVER_CLASS, "oracle.jdbc.driver.OracleDriver");
			System.setProperty(TomcatServer.DB_DATASOURCE_CLASS, "org.apache.tomcat.jdbc.pool.DataSourceFactory");
			System.setProperty(TomcatServer.DB_VALIDATION_QUERY, "SELECT 1 FROM dual");
		}
		else
		{
			String validationQuery = "SELECT 1";
			System.setProperty(TomcatServer.DB_DRIVER_CLASS, "org.postgresql.Driver");
			System.setProperty(TomcatServer.DB_DATASOURCE_CLASS, "org.apache.tomcat.jdbc.pool.DataSourceFactory");
			System.setProperty(TomcatServer.DB_VALIDATION_QUERY, validationQuery);
		}
		String restWarFile = Objects.requireNonNull(System.getProperty("opendcs.restapi.warfile"), "opendcs.restapi.warfile is not set");
		String guiWarFile = Objects.requireNonNull(System.getProperty("opendcs.gui.warfile"), "opendcs.gui.warfile is not set");
		TomcatServer tomcat = new TomcatServer("build/tomcat", 0, restWarFile, guiWarFile);
        SystemHelpers.withEnvProps(store, tomcat::start);
		return tomcat;
	}
}
