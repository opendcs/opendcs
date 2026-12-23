package org.opendcs.fixtures;

import java.io.File;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.TimeUnit;

import org.jspecify.annotations.NonNull;
import org.junit.jupiter.api.extension.AfterAllCallback;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.ExtensionContext.StoreScope;
import org.junit.platform.commons.PreconditionViolationException;
import org.junit.platform.commons.support.AnnotationSupport;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestPlan;
import org.opendcs.ForDemo;
import org.opendcs.ForDemo2;
import org.opendcs.database.api.OpenDcsDatabase;
import org.opendcs.fixtures.annotations.ComputationConfigurationRequired;
import org.opendcs.fixtures.annotations.ConfiguredField;
import org.opendcs.fixtures.annotations.DecodesConfigurationRequired;
import org.opendcs.fixtures.annotations.TsdbAppRequired;
import org.opendcs.fixtures.configurations.cwms.CwmsOracleConfiguration;
import org.opendcs.fixtures.helpers.BackgroundTsDbApp;
import org.opendcs.fixtures.helpers.TestResources;
import org.opendcs.fixtures.junit.Namespaces;
import org.opendcs.fixtures.junit.Resources;
import org.opendcs.fixtures.spi.Configuration;
import org.opendcs.utils.logging.OpenDcsLoggerFactory;
import org.slf4j.Logger;
import decodes.db.Database;
import decodes.tsdb.TimeSeriesDb;
import decodes.tsdb.TsdbAppTemplate;
import decodes.util.DecodesSettings;
import io.restassured.RestAssured;
import jakarta.ws.rs.core.Response;
import lrgs.gui.DecodesInterface;
import uk.org.webcompere.systemstubs.ThrowingRunnable;
import uk.org.webcompere.systemstubs.environment.EnvironmentVariables;
import uk.org.webcompere.systemstubs.properties.SystemProperties;
import uk.org.webcompere.systemstubs.security.SystemExit;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.opendcs.fixtures.assertions.Waiting.assertResultWithinTimeFrame;

public class OpenDCSTestConfigExtension implements BeforeAllCallback, BeforeEachCallback, AfterAllCallback, TestExecutionListener
{
    private static final Logger log = OpenDcsLoggerFactory.getLogger();

    private static TomcatServer tomcatInstance = null;
    private static Map<String,BackgroundTsDbApp<? extends TsdbAppTemplate>> runningApps = new HashMap<>();

    private SystemExit exit = null;
    private EnvironmentVariables environment = null;
    private SystemProperties properties = null;

    @Override
    public void beforeEach(@NonNull ExtensionContext ctx) throws Exception
    {
        assumeTrue(false || ctx.getTestClass().map(c -> c == ForDemo.class || c == ForDemo2.class).orElse(false));
        Method method = ctx.getRequiredTestMethod();
        Object testInstance = ctx.getRequiredTestInstance();
        setupStubs(ctx);
        applyPerMethodConfig(testInstance,method,ctx);
    }

    /**
     * Perform initial or per test environment setup.
     */
    @Override
    public void beforeAll(@NonNull ExtensionContext ctx) throws Exception
    {
        assumeTrue(false || ctx.getTestClass().map(c -> c == ForDemo.class || c == ForDemo2.class).orElse(false));
        final var configuration = getConfiguration(ctx);
        Object testInstance = ctx.getRequiredTestInstance();
        setupStubs(ctx);
        applyPerInstanceConfig(ctx);
        assignFields(testInstance, configuration);
    }

    /**
     * Retrieve the stub instances and make sure the environments
     * are appropriately setup.
     */
    private void setupStubs(@NonNull ExtensionContext ctx) throws Exception
    {
        this.properties = getStub(ctx, SystemProperties.class);
        this.exit = getStub(ctx, SystemExit.class);
        this.environment = getStub(ctx, EnvironmentVariables.class);
    }

    /**
     * This will
     * <ul>
     *  <li>Start the configuration (e.g. external resources, final config generation) if it's not already run.</li>
     *  <li>Set the current DecodesSettings global instance.
     * </ul>
     *
     * @param ctx
     * @throws Exception
     */
    private void applyPerInstanceConfig(ExtensionContext ctx) throws Exception
    {
        final var configuration = getConfiguration(ctx);
        
            try
            {
                if (configuration.supportsRestApi() && tomcatInstance == null)
                {
                    tomcatInstance = startTomcat(configuration);
                    RestAssured.baseURI = "http://localhost";
                    RestAssured.port = tomcatInstance.getPort();
                    RestAssured.basePath = "odcsapi";
                    healthCheck();
                    TomcatServer.setupTestUser(configuration.getOpenDcsDatabase(), configuration);
                }
            }
            catch(Throwable t)
            {
                log.atError()
                   .setCause(t)
                   .log("Unable to initialize configuration.");
                throw new Exception(t);
            }
        
        log.info("Initializing decodes.");
        DecodesSettings settings = DecodesSettings.instance();
        Properties props = new Properties();
        try(InputStream propStream = configuration.getPropertiesFile().toURI().toURL().openStream())
        {
            props.load(propStream);
        }
        settings.loadFromUserProperties(props);
    }

    /**
     * This will apply configuration requirements from the following annotations:
     * <ul>
     *  <li>{@link org.opendcs.fixtures.annotations.DecodesConfigurationRequired}</li>
     *  <li>{@link org.opendcs.fixtures.annotations.ComputationConfigurationRequired}<li>
     * </ul>
     *
     * And that applications in {@link org.opendcs.fixtures.annotations.TsdbAppsRequired} annotations
     * are currently running.
     *
     * @param testInstance any Object instance derived from AppTestBase
     * @param testMethod Current TestMethod
     * @param ctx {@see org.junit.jupiter.api.extension.ExtensionContext}
     * @throws Exception
     */
    private void applyPerMethodConfig(Object testInstance, Method testMethod, ExtensionContext ctx) throws Exception
    {
        setupDecodesTestData(testInstance, testMethod, ctx, environment, properties, exit);
        setupComputationTestData(testInstance, testMethod, ctx,environment, properties, exit);
        startOrCheckApplications(testInstance, testMethod, ctx, environment, properties, exit);
    }

    private void startOrCheckApplications(Object testInstance, Method testMethod, ExtensionContext ctx, EnvironmentVariables environment,
            SystemProperties properties, SystemExit exit) throws Exception
    {
        final var configuration = getConfiguration(ctx);
        log.info("Starting or Checking required applications.");
        ArrayList<TsdbAppRequired> requiredApps = new ArrayList<>();
        TsdbAppRequired apps[] = testInstance.getClass().getAnnotationsByType(TsdbAppRequired.class);
        for (TsdbAppRequired app: apps)
        {
            requiredApps.add(app);
        }

        apps = testMethod.getAnnotationsByType(TsdbAppRequired.class);
        for (TsdbAppRequired app: apps)
        {
            requiredApps.add(app);
        }

        for (TsdbAppRequired app : apps)
        {
            BackgroundTsDbApp<? extends TsdbAppTemplate> runningApp = runningApps.get(app.appName());
            if (runningApp == null)
            {
                log.info("Starting Application " + app.appName() + "{" + app.app().getName()+"}");
                runningApp = BackgroundTsDbApp.forApp(
                                app.app(),app.appName(),configuration.getPropertiesFile(),
                                setupLog(app.appName()+".log", configuration),environment
                            );
                runningApps.put(app.appName(),runningApp);
            }
            else if (!runningApp.isRunning())
            {
                throw new PreconditionViolationException(
                    "Application " + app.appName() + "{" + app.app().getName() + "}"
                  + " has stopped running."
                );
            }
        }
    }

    /**
     * Handle assigning configured fields
     * @param testInstance current test
     * @param configuration current configuration
     * @throws Exception
     */
    private void assignFields(Object testInstance, Configuration configuration) throws Exception
    {
        final List<Field> fields = AnnotationSupport.findAnnotatedFields(testInstance.getClass(),ConfiguredField.class);
        for (Field f: fields)
        {
            try
            {
                if( f.getType().equals(Configuration.class))
                {
                    f.setAccessible(true);
                    f.set(testInstance,configuration);
                }
                else if (f.getType().equals(TimeSeriesDb.class) && configuration.isRunning())
                {
                    f.setAccessible(true);
                    withEnvProps(() -> f.set(testInstance,configuration.getTsdb()));
                }
                else if (f.getType().equals(Database.class) && configuration.isRunning())
                {
                    f.setAccessible(true);
                    withEnvProps(() -> f.set(testInstance,configuration.getDecodesDatabase()));
                }
                else if (f.getType().equals(OpenDcsDatabase.class) && configuration.isRunning())
                {
                    f.setAccessible(true);
                    withEnvProps(() -> f.set(testInstance,configuration.getOpenDcsDatabase()));
                }
                else if (f.getType().equals(TomcatServer.class) && configuration.isRunning())
                {
                    f.setAccessible(true);
                    withEnvProps(() -> f.set(testInstance, tomcatInstance));
                }
            }
            catch (Throwable ex)
            {
                throw new PreconditionViolationException("Unable to assign configuration to field.", ex);
            }
        }
    }

    private void withEnvProps(ThrowingRunnable runnable) throws Exception
    {
        this.environment.execute(() -> this.properties.execute(runnable));
    }

    /**
     * Gather and run dbimport on any required Decodes Test data.
     * @param testInstance actual instance of the test class
     * @param ctx Junit extension context, used to get test method
     * @param env EnvironmentVariables stub used to call DbImport
     * @param exit SystemExit stub used to call DbImport
     * @throws Exception
     */
    private void setupDecodesTestData(Object testInstance, Method testMethod, ExtensionContext ctx, EnvironmentVariables env, SystemProperties properties, SystemExit exit) throws Exception
    {
        final var configuration = getConfiguration(ctx);
        DecodesConfigurationRequired decodesConfig = testInstance.getClass().getAnnotation(DecodesConfigurationRequired.class);
        ArrayList<String> files = new ArrayList<>();
        if (decodesConfig != null)
        {
            for(String file: decodesConfig.value())
            {
                files.add(TestResources.getResource(configuration,file));
            }
        }
        decodesConfig = testMethod.getAnnotation(DecodesConfigurationRequired.class);
        if (decodesConfig != null)
        {
            for(String file: decodesConfig.value())
            {
                files.add(TestResources.getResource(configuration,file));
            }
        }

        if (!files.isEmpty())
        {
           Programs.DbImport(setupLog("decodes-setup.log", configuration), configuration.getPropertiesFile(), env, exit, properties, files.toArray(new String[0]));
        }
    }

    /**
     * Gather and run compimport on any required computation setup data Test data.
     * @param testInstance actual instance of the test class
     * @param ctx Junit extension context, used to get test method
     * @param env EnvironmentVariables stub used to call DbImport
     * @param exit SystemExit stub used to call DbImport
     * @throws Exception
     */
    private void setupComputationTestData(Object testInstance, Method testMethod, ExtensionContext ctx, EnvironmentVariables env,
                                          SystemProperties properties, SystemExit exit) throws Exception
    {
        final var configuration = getConfiguration(ctx);
        ComputationConfigurationRequired compConfig = testInstance.getClass().getAnnotation(ComputationConfigurationRequired.class);
        ArrayList<String> files = new ArrayList<>();
        if (compConfig != null)
        {
            for(String file: compConfig.value())
            {
                files.add(TestResources.getResource(configuration,file));
            }
        }

        compConfig = testMethod.getAnnotation(ComputationConfigurationRequired.class);
        if (compConfig != null)
        {
            for(String file: compConfig.value())
            {
                files.add(TestResources.getResource(configuration,file));
            }
        }

        if (!files.isEmpty())
        {
            Programs.CompImport(setupLog("computation-setup.log", configuration), configuration.getPropertiesFile(), env, exit, files.toArray(new String[0]));
        }
    }
    /**
     * Save a little typing to generate a log name in the test data setup handlers.
     * @return
     */
    private File setupLog(String logName, Configuration configuration)
    {
        return new File(configuration.getUserDir(),"/" + logName);
    }

    private Configuration getConfiguration(ExtensionContext ctx)
    {
        return ctx.getStore(StoreScope.LAUNCHER_SESSION, Namespaces.OPENDCS_SETUP).get(Resources.CONFIGURATION, Configuration.class);
    }

    /**
     * Reset environment, properties, DecodesSettings, etc;
     */
    @Override
    public void afterAll(@NonNull ExtensionContext ctx) throws Exception
    {
        assumeTrue(false || ctx.getTestClass().map(c -> c == ForDemo.class || c == ForDemo2.class).orElse(false));
        EnvironmentVariables environment = getStub(ctx,EnvironmentVariables.class);
        SystemProperties properties = getStub(ctx,SystemProperties.class);
        environment.teardown();
        properties.teardown();
        DecodesSettings settings = DecodesSettings.instance();
        Class<?> clazz = settings.getClass();
        Field isLoaded = clazz.getDeclaredField("_isLoaded");
        Field theInstance = clazz.getDeclaredField("_instance");
        isLoaded.setAccessible(true);
        isLoaded.setBoolean(settings, false);

        theInstance.setAccessible(true);
        theInstance.set(settings,null);
    }

    @Override
    public void testPlanExecutionStarted(@NonNull TestPlan testPlan)
    {
        log.info("All tests are starting.");
        try
        {
            Field preventDecodesShutdownField = DecodesInterface.class.getDeclaredField("preventDecodesShutdown");
            preventDecodesShutdownField.setAccessible(true);
            preventDecodesShutdownField.setBoolean(null, true);
        }
        catch (IllegalAccessException | NoSuchFieldException | SecurityException ex)
        {
            throw new PreconditionViolationException("Unable to set required base parameters", ex);
        }        
    }

    private TomcatServer startTomcat(Configuration configuration) throws Exception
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
        withEnvProps(tomcat::start);
		return tomcat;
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

    @Override
    public void testPlanExecutionFinished(@NonNull TestPlan testPlan)
    {
        try
        {
            for (String app: runningApps.keySet())
            {
                runningApps.get(app).stop();
                runningApps.remove(app);
            }
        }
        catch (Throwable t)
        {
            throw new RuntimeException("Unable to cleanup resources.",t);
        }
    }

    /**
     * Get the appropriate SystemStub instance from the extended class.
     *
     * It is up to the calling code to perform proper conversions
     *
     * @param ctx Junit ExtensionContext
     * @param stubClass which stub to get
     * @return The Stub Instance.
     * @throws Exception Stub can't be found for any reason
     */
    private static @NonNull <T> T getStub(@NonNull ExtensionContext ctx, @NonNull Class<T> stubClass) throws Exception
    {
        var store = ctx.getStore(StoreScope.LAUNCHER_SESSION, Namespaces.OPENDCS_SETUP);
        return store.get(switch (stubClass)
        {
            case Class<?> c when c == SystemExit.class -> Resources.EXIT_STUB;
            case Class<?> c when c == SystemProperties.class -> Resources.PROPERTIES_STUB;
            case Class<?> c when c == EnvironmentVariables.class -> Resources.ENVIRONMENT_STUB;
            default -> throw new PreconditionViolationException("No stub for " + stubClass.getName());

        }, stubClass);
    }
}
