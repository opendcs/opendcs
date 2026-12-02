package org.opendcs.odcsapi.res;

import java.time.Instant;
import java.util.Date;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;
import org.opendcs.odcsapi.beans.ApiAppRef;
import org.opendcs.odcsapi.beans.ApiAppStatus;
import org.opendcs.odcsapi.beans.ApiLoadingApp;
import static org.opendcs.odcsapi.res.AppResources.map;
import static org.opendcs.odcsapi.res.AppResources.mapLoading;

import decodes.sql.DbKey;
import decodes.tsdb.CompAppInfo;
import decodes.tsdb.TsdbCompLock;
import ilex.util.PropertiesUtil;

final class AppResourcesTest
{
	@Test
	void testAppRefMap()
	{
		CompAppInfo compAppInfo = new CompAppInfo();
		compAppInfo.setAppName("Computation application");
		compAppInfo.setComment("Computation to find the volume of a river");
		compAppInfo.setLastModified(Date.from(Instant.parse("2021-07-01T00:00:00Z")));
		compAppInfo.setAppId(DbKey.createDbKey(151615L));
		compAppInfo.setNumComputations(1);
		// Properties are not mapped to the ApiAppRef object
		Properties properties = new Properties();
		properties.setProperty("compRef", "applicationValue");
		compAppInfo.setProperties(properties);

		ApiAppRef appRef = map(compAppInfo);

		assertNotNull(appRef);
		assertEquals(compAppInfo.getAppName(), appRef.getAppName());
		assertEquals(compAppInfo.getComment(), appRef.getComment());
		assertEquals(compAppInfo.getLastModified(), appRef.getLastModified());
		assertEquals(compAppInfo.getAppId().getValue(), appRef.getAppId());
		assertEquals(compAppInfo.getAppType(), appRef.getAppType());
	}

	@Test
	void testCompAppMap()
	{
		ApiLoadingApp app = new ApiLoadingApp();
		app.setAppId(151615L);
		app.setAppName("Calculation application");
		app.setAppType("Computation");
		app.setComment("Application to calculate the flow of a river");
		app.setLastModified(Date.from(Instant.parse("2021-07-01T00:00:00Z")));
		app.setManualEditingApp(true);
		Properties properties = new Properties();
		properties.setProperty("algorithm", "processName");
		app.setProperties(properties);

		CompAppInfo compAppInfo = map(app);

		assertNotNull(compAppInfo);
		assertEquals(app.getAppId(), compAppInfo.getAppId().getValue());
		assertEquals(app.getAppName(), compAppInfo.getAppName());
		assertEquals(app.getAppType(), compAppInfo.getAppType());
		assertEquals(app.getComment(), compAppInfo.getComment());
		assertEquals(app.getLastModified(), compAppInfo.getLastModified());
		assertEquals(app.isManualEditingApp(), compAppInfo.getManualEditApp());
		assertEquals(app.getProperties(), compAppInfo.getProperties());
	}

	@Test
	void testCompAppMapNewAppNoAppType()
	{
		// Creating a new process without setting the
		// "App Type" field must not NPE when syncing appType into properties.
		ApiLoadingApp app = new ApiLoadingApp();
		app.setAppName("New application");

		CompAppInfo compAppInfo = map(app);

		assertNotNull(compAppInfo);
		assertEquals(app.getAppName(), compAppInfo.getAppName());
	}

	@Test
	void testStatusMap()
	{
		DbKey appId = DbKey.createDbKey(151615L);
		int pid = 12345;
		String host = "localhost";
		Date heartbeat = Date.from(Instant.parse("2021-07-01T00:00:00Z"));
		String status = "Running";
		TsdbCompLock compLock = new TsdbCompLock(appId, pid, host, heartbeat, status);
		compLock.setAppName("Computation Application");

		ApiAppStatus appStatus = map(compLock);

		assertNotNull(appStatus);
		assertEquals(compLock.getAppId().getValue(), appStatus.getAppId());
		assertEquals(compLock.getPID(), appStatus.getPid());
		assertEquals(compLock.getHost(), appStatus.getHostname());
		assertEquals(compLock.getHeartbeat(), appStatus.getHeartbeat());
		assertEquals(compLock.getStatus(), appStatus.getStatus());
		assertEquals(compLock.getAppName(), appStatus.getAppName());
	}

	@Test
	void testLoadingAppMap()
	{
		CompAppInfo compAppInfo = new CompAppInfo();
		compAppInfo.setAppName("Dijkstra's Algorithm");
		compAppInfo.setComment("Runs Dijkstra's algorithm on a graph");
		compAppInfo.setLastModified(Date.from(Instant.parse("2021-07-01T00:00:00Z")));
		compAppInfo.setAppId(DbKey.createDbKey(151615L));
		compAppInfo.setNumComputations(1); // This field is not mapped to the ApiLoadingApp object
		Properties properties = new Properties();
		properties.setProperty("appType", "computation");
		properties.setProperty("cwbi-app", "compproc");
		compAppInfo.setProperties(properties);

		ApiLoadingApp app = mapLoading(compAppInfo);

		assertNotNull(app);
		assertEquals(compAppInfo.getAppName(), app.getAppName());
		assertEquals(compAppInfo.getComment(), app.getComment());
		assertEquals(compAppInfo.getLastModified(), app.getLastModified());
		assertEquals(compAppInfo.getAppId().getValue(), app.getAppId());
		assertEquals("computation", app.getAppType());
		assertEquals(compAppInfo.getManualEditApp(), app.isManualEditingApp());
		// appType is returned only as its own field, not duplicated in properties.
		Properties expectedProps = new Properties();
		expectedProps.setProperty("cwbi-app", "compproc");
		assertEquals(expectedProps, app.getProperties());
		// Mapping must not strip the property from the stored object itself.
		assertEquals("computation", compAppInfo.getAppType());
	}

	@Test
	void testLoadingAppMapStripsAnyAppTypeSpelling()
	{
		// CompAppInfo reads appType ignoring case and surrounding spaces, so
		// every spelling it accepts must be kept out of the returned properties.
		CompAppInfo stored = new CompAppInfo();
		stored.setAppName("routingsched");
		stored.setAppId(DbKey.createDbKey(1L));
		Properties properties = new Properties();
		properties.setProperty("AppType ", "routingscheduler");
		properties.setProperty("startCmd", "rs");
		stored.setProperties(properties);

		ApiLoadingApp app = mapLoading(stored);

		assertEquals("routingscheduler", app.getAppType());
		assertNull(PropertiesUtil.getIgnoreCase(app.getProperties(), "appType"));
		assertEquals("rs", app.getProperties().getProperty("startCmd"));
	}

	@Test
	void testAppTypeEditSurvivesRoundTrip()
	{
		// Mirrors the Web UI edit flow: GET /app returns the stored appType both
		// as its own field and inside properties; the user edits only the
		// "App Type" field and POSTs the whole object back.
		CompAppInfo stored = new CompAppInfo();
		stored.setAppName("compproc");
		stored.setAppId(DbKey.createDbKey(1L));
		Properties properties = new Properties();
		properties.setProperty("appType", "computationprocess");
		stored.setProperties(properties);

		ApiLoadingApp fromServer = mapLoading(stored);
		fromServer.setAppType("utility");

		CompAppInfo toSave = map(fromServer);

		assertEquals("utility", toSave.getAppType());
	}

	@Test
	void testDeletedPropertyStaysDeletedAndAppTypeKept()
	{
		CompAppInfo stored = new CompAppInfo();
		stored.setAppName("routingsched");
		stored.setAppId(DbKey.createDbKey(1L));
		Properties properties = new Properties();
		properties.setProperty("appType", "routingscheduler");
		properties.setProperty("cwbi-app", "routingsched");
		properties.setProperty("startCmd", "rs");
		stored.setProperties(properties);

		ApiLoadingApp fromServer = mapLoading(stored);
		fromServer.getProperties().remove("startCmd");

		CompAppInfo toSave = map(fromServer);

		Properties expected = new Properties();
		expected.setProperty("appType", "routingscheduler");
		expected.setProperty("cwbi-app", "routingsched");
		assertEquals(expected, toSave.getProperties());
	}

	@Test
	void testClearingAppTypeFieldRemovesIt()
	{
		// The properties copy used to be round-tripped, so clearing the App
		// Type field was silently undone by the stale appType property.
		CompAppInfo stored = new CompAppInfo();
		stored.setAppName("compproc");
		stored.setAppId(DbKey.createDbKey(1L));
		Properties properties = new Properties();
		properties.setProperty("appType", "computationprocess");
		stored.setProperties(properties);

		ApiLoadingApp fromServer = mapLoading(stored);
		fromServer.setAppType("");

		CompAppInfo toSave = map(fromServer);

		assertEquals("", toSave.getAppType());
		assertTrue(toSave.getProperties().isEmpty());
	}

	@Test
	void testAppTypeFieldReplacesEverySpellingInProperties()
	{
		// A client that still sends a differently cased copy must not end up
		// with two keys that CompAppInfo would both read as the app type.
		ApiLoadingApp app = new ApiLoadingApp();
		app.setAppName("compproc");
		app.setAppType("utility");
		Properties properties = new Properties();
		properties.setProperty("apptype", "computationprocess");
		app.setProperties(properties);

		CompAppInfo toSave = map(app);

		Properties expected = new Properties();
		expected.setProperty("appType", "utility");
		assertEquals(expected, toSave.getProperties());
	}

	@Test
	void testAppTypeOnlyInPropertiesIsKept()
	{
		// Clients that set the type only through properties keep working.
		ApiLoadingApp app = new ApiLoadingApp();
		app.setAppName("compproc");
		Properties properties = new Properties();
		properties.setProperty("appType", "computationprocess");
		app.setProperties(properties);

		CompAppInfo toSave = map(app);

		assertEquals("computationprocess", toSave.getAppType());
	}
}
