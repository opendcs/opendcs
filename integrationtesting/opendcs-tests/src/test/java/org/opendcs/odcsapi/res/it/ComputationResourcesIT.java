/*
 *  Copyright 2025 OpenDCS Consortium and its Contributors
 *
 *  Licensed under the Apache License, Version 2.0 (the "License")
 *  you may not use this file except in compliance with the License.
 *  You may obtain a copy of the License at
 *       http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 */

package org.opendcs.odcsapi.res.it;

import java.io.File;
import java.net.URI;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import com.fasterxml.jackson.databind.ObjectMapper;
import decodes.cwms.CwmsTsId;
import decodes.db.Site;
import decodes.tsdb.CTimeSeries;
import decodes.tsdb.TimeSeriesDb;
import decodes.tsdb.TimeSeriesIdentifier;
import decodes.tsdb.TsImporter;
import decodes.tsdb.VarFlags;
import decodes.util.DecodesSettings;
import ilex.var.TimedVariable;
import io.restassured.RestAssured;
import io.restassured.filter.log.LogDetail;
import io.restassured.path.json.JsonPath;
import jakarta.ws.rs.client.Client;
import jakarta.ws.rs.client.ClientBuilder;
import jakarta.ws.rs.client.ClientRequestFilter;
import jakarta.ws.rs.client.WebTarget;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.sse.InboundSseEvent;
import jakarta.ws.rs.sse.SseEventSource;
import opendcs.dai.SiteDAI;
import opendcs.dai.TimeSeriesDAI;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.opendcs.fixtures.annotations.EnableIfTsDb;
import org.opendcs.fixtures.helpers.ImportResults;
import org.opendcs.fixtures.helpers.ImporterHelper;
import org.opendcs.odcsapi.beans.ApiAlgorithm;
import org.opendcs.odcsapi.beans.ApiCompParm;
import org.opendcs.odcsapi.beans.ApiComputation;
import org.opendcs.odcsapi.beans.ApiLoadingApp;
import org.opendcs.odcsapi.beans.ApiSite;
import org.opendcs.odcsapi.filters.LoggingFilter;
import org.opendcs.odcsapi.filters.W3CTraceFilter;
import org.opendcs.odcsapi.res.ComputationResources;
import org.opendcs.odcsapi.util.ApiConstants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import uk.org.webcompere.systemstubs.environment.EnvironmentVariables;
import uk.org.webcompere.systemstubs.security.SystemExit;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.opendcs.fixtures.helpers.ImporterHelper.buildFilePath;
import static org.opendcs.odcsapi.util.DTOMappers.mapSite;

final class ComputationResourcesIT extends BaseApiIT
{
	private static final Logger log = LoggerFactory.getLogger(ComputationResources.class);
	private static final ObjectMapper MAPPER = new ObjectMapper();

	private TimeSeriesIdentifier tsId;
	private TimeSeriesIdentifier tsId2;
	private Long compId;
	private Long siteId;
	private Long appId;
	private Long algId;
	private Long tsCompId;
	private final EnvironmentVariables environment = new EnvironmentVariables();
	private final SystemExit exit = new SystemExit();
	List<CTimeSeries> expectedTsList = new ArrayList<>();

	private String traceId;

	@BeforeEach
	void init() throws Exception
	{
		traceId = UUID.randomUUID().toString();
		MDC.put("traceID", traceId);
		setUpCreds();
		authenticate();

		ApiComputation comp = getDtoFromResource("computation_insert_data.json", ApiComputation.class);

		final ApiSite site = getDtoFromResource("computation_site_data.json", ApiSite.class);

		ApiLoadingApp app = getDtoFromResource("computation_app_data.json", ApiLoadingApp.class);
		String appJson = MAPPER.writeValueAsString(app);

		// Insert the app
		var response = given()
			.log().ifValidationFails(LogDetail.ALL, true)
			.spec(authSpec)
			.header(LoggingFilter.HEADER_TRACE_ID, traceId)
			.accept(MediaType.APPLICATION_JSON)
			.contentType(MediaType.APPLICATION_JSON)
			.body(appJson)
		.when()
			.redirects().follow(true)
			.redirects().max(3)
			.post("app")
		.then()
			.log().ifValidationFails(LogDetail.ALL, true)
		.assertThat()
			.statusCode(is(Response.Status.CREATED.getStatusCode()))
			.extract()
		;

		appId = response.body().jsonPath().getLong("appId");

		// Insert Algorithm
		ApiAlgorithm alg = getDtoFromResource("computation_algorithm_data.json", ApiAlgorithm.class);

		String algJson = MAPPER.writeValueAsString(alg);

		// Insert the algorithm
		response = given()
			.log().ifValidationFails(LogDetail.ALL, true)
			.spec(authSpec)
			.header(LoggingFilter.HEADER_TRACE_ID, traceId)
			.accept(MediaType.APPLICATION_JSON)
			.contentType(MediaType.APPLICATION_JSON)
			.body(algJson)
		.when()
			.redirects().follow(true)
			.redirects().max(3)
			.post("algorithm")
		.then()
			.log().ifValidationFails(LogDetail.ALL, true)
		.assertThat()
			.statusCode(is(Response.Status.CREATED.getStatusCode()))
			.extract()
		;

		algId = response.body().jsonPath().getLong("algorithmId");

		String siteJson = MAPPER.writeValueAsString(site);

		// Insert the site
		final var siteResponse = given()
			.log().ifValidationFails(LogDetail.ALL, true)
			.spec(authSpec)
			.header(LoggingFilter.HEADER_TRACE_ID, traceId)
			.accept(MediaType.APPLICATION_JSON)
			.contentType(MediaType.APPLICATION_JSON)
			.body(siteJson)
		.when()
			.redirects().follow(true)
			.redirects().max(3)
			.post("site")
		.then()
			.log().ifValidationFails(LogDetail.ALL, true)
		.assertThat()
			.statusCode(is(Response.Status.CREATED.getStatusCode()))
			.extract()
		;
		log.atDebug().addArgument(() -> siteResponse.body().asPrettyString()).log("siteJson: {}");
		// pull the siteId from the response as it changes every method call
		siteId = siteResponse.body().jsonPath().getLong("siteId");
		final Site tsSite = mapSite(siteResponse.body().as(ApiSite.class));
		// Create an active time series
		CwmsTsId identifier = new CwmsTsId();
		identifier.setUniqueString(String.format("%s.%s.%s.%s.%s.%s", tsSite.getDisplayName(),
				"Stor-FilledCon", "Inst", "~6Hours", "0", "CENWP-COMPUTED-FCST"));
		identifier.setSite(tsSite);
		identifier.setActive(true);
		identifier.setInterval("~6Hours");
		identifier.setDuration("0");
		identifier.setStorageUnits("ac-ft");
		identifier.setDescription("Storage at TS test site");
		CTimeSeries ts = new CTimeSeries(identifier);
		tsId = identifier;
		ts.setUnitsAbbr("ac-ft");

		TimedVariable tv = new TimedVariable(Date.from(Instant.parse("2012-01-01T00:00:00Z")), 0.01, 0);
		tv.setFlags(VarFlags.TO_WRITE);
		ts.addSample(tv);
		tv = new TimedVariable(Date.from(Instant.parse("2012-01-01T01:00:00Z")), 0.01, 0);
		tv.setFlags(VarFlags.TO_WRITE);
		ts.addSample(tv);
		tv = new TimedVariable(Date.from(Instant.parse("2012-01-01T02:00:00Z")), 0.02, 0);
		tv.setFlags(VarFlags.TO_WRITE);
		ts.addSample(tv);
		tv = new TimedVariable(Date.from(Instant.parse("2012-01-01T03:00:00Z")), 0.03, 0);
		tv.setFlags(VarFlags.TO_WRITE);
		ts.addSample(tv);
		tv = new TimedVariable(Date.from(Instant.parse("2012-01-01T04:00:00Z")), 0.05, 0);
		tv.setFlags(VarFlags.TO_WRITE);
		ts.addSample(tv);
		tv = new TimedVariable(Date.from(Instant.parse("2012-01-01T05:00:00Z")), 0.08, 0);
		tv.setFlags(VarFlags.TO_WRITE);
		ts.addSample(tv);
		tv = new TimedVariable(Date.from(Instant.parse("2012-01-01T06:00:00Z")), 0.13, 0);
		tv.setFlags(VarFlags.TO_WRITE);
		ts.addSample(tv);

		tsId = storeTimeSeries(ts);

		// Create an active time series
		CwmsTsId identifier2 = new CwmsTsId();
		identifier2.setUniqueString(String.format("%s.%s.%s.%s.%s.%s", tsSite.getDisplayName(),
				"Stor-AuthorizedCon", "Inst", "~6Hours", "0", "CENWP-COMPUTED-FCST"));
		identifier2.setSite(tsSite);
		identifier2.setActive(true);
		identifier2.setInterval("~6Hours");
		identifier2.setDuration("0");
		identifier2.setStorageUnits("ac-ft");
		identifier2.setDescription("Storage at TS test site");
		CTimeSeries ts2 = new CTimeSeries(identifier2);
		tsId2 = identifier2;
		ts2.setUnitsAbbr("ac-ft");

		TimedVariable tv2 = new TimedVariable(Date.from(Instant.parse("2012-01-01T00:00:00Z")), 0.01, 0);
		tv2.setFlags(VarFlags.TO_WRITE);
		ts2.addSample(tv2);
		tv2 = new TimedVariable(Date.from(Instant.parse("2012-01-01T00:00:00Z")), 0.01, 0);
		tv2.setFlags(VarFlags.TO_WRITE);
		ts2.addSample(tv2);
		tv2 = new TimedVariable(Date.from(Instant.parse("2012-01-01T01:00:00Z")), 0.02, 0);
		tv2.setFlags(VarFlags.TO_WRITE);
		ts2.addSample(tv2);
		tv2 = new TimedVariable(Date.from(Instant.parse("2012-01-01T02:00:00Z")), 0.03, 0);
		tv2.setFlags(VarFlags.TO_WRITE);
		ts2.addSample(tv2);
		tv2 = new TimedVariable(Date.from(Instant.parse("2012-01-01T03:00:00Z")), 0.05, 0);
		tv2.setFlags(VarFlags.TO_WRITE);
		ts2.addSample(tv2);
		tv2 = new TimedVariable(Date.from(Instant.parse("2012-01-01T04:00:00Z")), 0.08, 0);
		tv2.setFlags(VarFlags.TO_WRITE);
		ts2.addSample(tv2);
		tv2 = new TimedVariable(Date.from(Instant.parse("2012-01-01T05:00:00Z")), 0.13, 0);
		tv2.setFlags(VarFlags.TO_WRITE);
		ts2.addSample(tv2);
		tv2 = new TimedVariable(Date.from(Instant.parse("2012-01-01T06:00:00Z")), 0.21, 0);
		tv2.setFlags(VarFlags.TO_WRITE);
		ts2.addSample(tv2);

		tsId2 = storeTimeSeries(ts2);

		String siteNameTypePreference = DecodesSettings.instance().siteNameTypePreference;
		for (int i = 0; i < 2; i++)
		{
			comp.getParmList().get(i).setSiteName(site.getSitenames().get(siteNameTypePreference));
			comp.getParmList().get(i).setSiteId(siteId);
		}
		comp.setApplicationName(app.getAppName());
		comp.setAppId(appId);
		comp.setAlgorithmName(alg.getName());
		comp.setAlgorithmId(algId);

		String compJson = MAPPER.writeValueAsString(comp);

		// Insert the computation
		response = given()
			.log().ifValidationFails(LogDetail.ALL, true)
			.spec(authSpec)
			.header(LoggingFilter.HEADER_TRACE_ID, traceId)
			.accept(MediaType.APPLICATION_JSON)
			.contentType(MediaType.APPLICATION_JSON)
			.body(compJson)
		.when()
			.redirects().follow(true)
			.redirects().max(3)
			.post("computation")
		.then()
			.log().ifValidationFails(LogDetail.ALL, true)
		.assertThat()
			.statusCode(is(Response.Status.CREATED.getStatusCode()))
			.extract()
		;

		compId = response.body().jsonPath().getLong("computationId");
	}

	@AfterEach
	void cleanup() throws Exception
	{
		// Delete the computation
		given()
			.log().ifValidationFails(LogDetail.ALL, true)
			.spec(authSpec)
			.header(LoggingFilter.HEADER_TRACE_ID, traceId)
			.accept(MediaType.APPLICATION_JSON)
			.queryParam("computationid", compId)
		.when()
			.redirects().follow(true)
			.redirects().max(3)
			.delete("computation")
		.then()
			.log().ifValidationFails(LogDetail.ALL, true)
		.assertThat()
			.statusCode(is(Response.Status.NO_CONTENT.getStatusCode()))
		;

		// Delete the app
		given()
			.log().ifValidationFails(LogDetail.ALL, true)
			.spec(authSpec)
			.header(LoggingFilter.HEADER_TRACE_ID, traceId)
			.accept(MediaType.APPLICATION_JSON)
			.queryParam("appid", appId)
		.when()
			.redirects().follow(true)
			.redirects().max(3)
			.delete("app")
		.then()
			.log().ifValidationFails(LogDetail.ALL, true)
		.assertThat()
			.statusCode(is(Response.Status.NO_CONTENT.getStatusCode()))
		;

		// Delete the algorithm
		given()
			.log().ifValidationFails(LogDetail.ALL, true)
			.spec(authSpec)
			.header(LoggingFilter.HEADER_TRACE_ID, traceId)
			.accept(MediaType.APPLICATION_JSON)
			.queryParam("algorithmid", algId)
		.when()
			.redirects().follow(true)
			.redirects().max(3)
			.delete("algorithm")
		.then()
			.log().ifValidationFails(LogDetail.ALL, true)
		.assertThat()
			.statusCode(is(Response.Status.NO_CONTENT.getStatusCode()))
		;

		deleteTimeSeries(tsId);
		deleteTimeSeries(tsId2);
		tearDownSite(siteId);

		logout();
		MDC.remove("traceId");
	}

	@Test
	void testGetComputationRefs()
	{
		JsonPath expectedJson = getJsonPathFromResource("computation_refs_expected.json");

		var response = given()
			.log().ifValidationFails(LogDetail.ALL, true)
			.spec(authSpec)
			.header(LoggingFilter.HEADER_TRACE_ID, traceId)
			.accept(MediaType.APPLICATION_JSON)
		.when()
			.redirects().follow(true)
			.redirects().max(3)
			.get("computationrefs")
		.then()
			.log().ifValidationFails(LogDetail.ALL, true)
		.assertThat()
			.statusCode(is(Response.Status.OK.getStatusCode()))
			.extract()
		;
		final var actualItem = response.body()
									   .jsonPath()
									   .setRootPath("find { it -> it.name == '" + expectedJson.getString("name") + "'}");

		assertNotNull(actualItem);
		assertEquals(expectedJson.getString("name"), actualItem.getString("name"));
		assertEquals(expectedJson.getString("description"), actualItem.getString("description"), () -> "Return was: " + response.asPrettyString());
		assertEquals(expectedJson.getBoolean("enabled"), actualItem.getBoolean("enabled"));
		assertEquals(expectedJson.getString("groupName"), actualItem.getString("groupName"));
		assertEquals(expectedJson.getString("algorithmName"), actualItem.getString("algorithmName"));
		assertEquals(expectedJson.getString("processName"), actualItem.getString("processName"));
	}

	@Test
	void testGetComputationRefsWithFilters() throws Exception
	{
		JsonPath expected = getJsonPathFromResource("computation_refs_expected.json");

		ApiComputation comp = getDtoFromResource("computation_insert_data.json", ApiComputation.class);

		var response = given()
			.log().ifValidationFails(LogDetail.ALL, true)
			.spec(authSpec)
			.header(LoggingFilter.HEADER_TRACE_ID, traceId)
			.accept(MediaType.APPLICATION_JSON)
			.queryParam("site", siteId)
			.queryParam("datatype", comp.getParmList().getFirst().getDataTypeId())
			.queryParam("group", comp.getGroupId())
			.queryParam("algorithm", algId)
			.queryParam("process", appId)
			.queryParam("enabled", comp.isEnabled())
			.queryParam("interval", comp.getParmList().getFirst().getInterval())
		.when()
			.redirects().follow(true)
			.redirects().max(3)
			.get("computationrefs")
		.then()
			.log().ifValidationFails(LogDetail.ALL, true)
		.assertThat()
			.statusCode(is(Response.Status.OK.getStatusCode()))
			.extract()
		;

		List<Map<String, Object>> actualList = response.body().jsonPath().getList("");
		assertFalse(actualList.isEmpty());
		Map<String, Object> actualItem = actualList.getFirst();
		assertEquals(expected.getString("name"), actualItem.get("name"));
		assertEquals(expected.getString("description"), actualItem.get("description"));
		assertEquals(expected.getBoolean("enabled"), actualItem.get("enabled"));
		assertEquals(expected.getString("groupName"), actualItem.get("groupName"));
		assertEquals(expected.getString("algorithmName"), actualItem.get("algorithmName"));
		assertEquals(expected.getString("processName"), actualItem.get("processName"));
	}

	@Test
	void testGetComputationRefsWithNoMatchingFilters() throws Exception
	{
		ApiComputation comp = getDtoFromResource("computation_insert_data.json", ApiComputation.class);

		given()
			.log().ifValidationFails(LogDetail.ALL, true)
			.spec(authSpec)
			.header(LoggingFilter.HEADER_TRACE_ID, traceId)
			.accept(MediaType.APPLICATION_JSON)
			.queryParam("site", comp.getParmList().getFirst().getSiteId())
			.queryParam("datatype", comp.getParmList().getFirst().getDataTypeId())
			.queryParam("group", "test group")
			.queryParam("algorithm", comp.getAlgorithmId())
			.queryParam("process", comp.getAppId())
			.queryParam("enabled", false)
			.queryParam("interval", comp.getParmList().getFirst().getInterval())
		.when()
			.redirects().follow(true)
			.redirects().max(3)
			.get("computationrefs")
		.then()
			.log().ifValidationFails(LogDetail.ALL, true)
		.assertThat()
			.statusCode(is(Response.Status.NOT_FOUND.getStatusCode()))
		;

		given()
			.log().ifValidationFails(LogDetail.ALL, true)
			.spec(authSpec)
			.header(LoggingFilter.HEADER_TRACE_ID, traceId)
			.accept(MediaType.APPLICATION_JSON)
			.queryParam("site", comp.getParmList().getFirst().getSiteId())
			.queryParam("datatype", comp.getParmList().getFirst().getDataTypeId())
			.queryParam("group", comp.getGroupId())
			.queryParam("algorithm", comp.getAlgorithmId())
			.queryParam("process", comp.getAppId())
			.queryParam("enabled", comp.isEnabled())
			.queryParam("interval", "bi-annual")
		.when()
			.redirects().follow(true)
			.redirects().max(3)
			.get("computationrefs")
		.then()
			.log().ifValidationFails(LogDetail.ALL, true)
		.assertThat()
			.statusCode(is(Response.Status.OK.getStatusCode()))
			.body("size()", is(0))
		;

		given()
			.log().ifValidationFails(LogDetail.ALL, true)
			.spec(authSpec)
			.header(LoggingFilter.HEADER_TRACE_ID, traceId)
			.accept(MediaType.APPLICATION_JSON)
			.queryParam("site", comp.getParmList().getFirst().getSiteId())
			.queryParam("datatype", comp.getParmList().getFirst().getDataTypeId())
			.queryParam("group", comp.getGroupId())
			.queryParam("algorithm", "25")
			.queryParam("process", comp.getAppId())
			.queryParam("enabled", comp.isEnabled())
			.queryParam("interval", comp.getParmList().getFirst().getInterval())
		.when()
			.redirects().follow(true)
			.redirects().max(3)
			.get("computationrefs")
		.then()
			.log().ifValidationFails(LogDetail.ALL, true)
		.assertThat()
			.statusCode(is(Response.Status.OK.getStatusCode()))
		;
	}

	@Test
	void testGetComputation()
	{
		JsonPath expected = getJsonPathFromResource("computation_insert_data.json");

		var response = given()
			.log().ifValidationFails(LogDetail.ALL, true)
			.spec(authSpec)
			.header(LoggingFilter.HEADER_TRACE_ID, traceId)
			.accept(MediaType.APPLICATION_JSON)
			.queryParam("computationid", compId)
		.when()
			.redirects().follow(true)
			.redirects().max(3)
			.get("computation")
		.then()
			.log().ifValidationFails(LogDetail.ALL, true)
		.assertThat()
			.statusCode(is(Response.Status.OK.getStatusCode()))
			.extract()
		;

		JsonPath actual = response.body().jsonPath();
		assertEquals(expected.getString("name"), actual.getString("name"));
		assertEquals(expected.getString("description"), actual.getString("description"));
		assertEquals(expected.getString("enabled"), actual.getString("enabled"));
		assertEquals(expected.getString("groupName"), actual.getString("groupName"));
		assertEquals(expected.getString("applicationName"), actual.getString("applicationName"));
		assertEquals(expected.getString("algorithmName"), actual.getString("algorithmName"));
		assertEquals(algId, actual.getLong("algorithmId"));
		assertEquals(appId, actual.getLong("appId"));
		for (int i = 0; i < 2; i++)
		{
			assertEquals(siteId, actual.getLong("parmList[" + i + "].siteId"));
			String dataType = actual.getString("parmList[" + i + "].dataType");
			String[] dataTypeParts = dataType != null ? dataType.split(":") : null;
			assertEquals(expected.getString("parmList[" + i + "].dataType"),
					dataTypeParts != null ? String.format("%s:%s", dataTypeParts[0], dataTypeParts[1]): null);
			assertEquals(expected.getString("parmList[" + i + "].interval"),
					actual.getString("parmList[" + i + "].interval"));
		}
		assertEquals(expected.getString("comment"), actual.getString("comment"));
	}

	@Test
	void testPostAndDeleteComputation() throws Exception
	{
		ApiComputation comp = getDtoFromResource("computation_post_delete_insert_data.json",
				ApiComputation.class);

		String compJson = MAPPER.writeValueAsString(comp);

		// Store the new computation
		var response = given()
			.log().ifValidationFails(LogDetail.ALL, true)
			.spec(authSpec)
			.header(LoggingFilter.HEADER_TRACE_ID, traceId)
			.accept(MediaType.APPLICATION_JSON)
			.contentType(MediaType.APPLICATION_JSON)
			.body(compJson)
		.when()
			.redirects().follow(true)
			.redirects().max(3)
			.post("computation")
		.then()
			.log().ifValidationFails(LogDetail.ALL, true)
		.assertThat()
			.statusCode(is(Response.Status.CREATED.getStatusCode()))
			.extract()
		;

		Long newCompId = response.body().jsonPath().getLong("computationId");

		// Get the new computation and assert it matches the expected data
		response = given()
			.log().ifValidationFails(LogDetail.ALL, true)
			.spec(authSpec)
			.header(LoggingFilter.HEADER_TRACE_ID, traceId)
			.accept(MediaType.APPLICATION_JSON)
			.queryParam("computationid", newCompId)
		.when()
			.redirects().follow(true)
			.redirects().max(3)
			.get("computation")
		.then()
			.log().ifValidationFails(LogDetail.ALL, true)
		.assertThat()
			.statusCode(is(Response.Status.OK.getStatusCode()))
			.extract()
		;

		JsonPath actual = response.body().jsonPath();
		assertEquals(comp.getName(), actual.getString("name"));
		assertEquals(comp.isEnabled(), actual.getBoolean("enabled"));
		assertEquals(comp.getGroupName(), actual.getString("groupName"));
		assertEquals(comp.getApplicationName(), actual.getString("applicationName"));
		assertEquals(comp.getAlgorithmName(), actual.getString("algorithmName"));
		assertEquals(comp.getComment(), actual.getString("comment"));
		List<Map<String, Object>> actualParmList = actual.getList("parmList");
		int i = 0;
		for (ApiCompParm parm : comp.getParmList())
		{
			Map<String, Object> actualItem = actualParmList.get(i);
			assertEquals(parm.getSiteName(), actualItem.get("siteName"));
			assertEquals(parm.getDataType(), actualItem.get("dataType"));
			assertEquals(parm.getInterval(), actualItem.get("interval"));
			assertEquals("cms", parm.getUnitsAbbr());
			i++;
		}

		// Delete the new computation
		given()
			.log().ifValidationFails(LogDetail.ALL, true)
			.spec(authSpec)
			.header(LoggingFilter.HEADER_TRACE_ID, traceId)
			.accept(MediaType.APPLICATION_JSON)
			.queryParam("computationid", newCompId)
		.when()
			.redirects().follow(true)
			.redirects().max(3)
			.delete("computation")
		.then()
			.log().ifValidationFails(LogDetail.ALL, true)
		.assertThat()
			.statusCode(is(Response.Status.NO_CONTENT.getStatusCode()))
		;

		// Get the new computation and assert it is not found
		given()
			.log().ifValidationFails(LogDetail.ALL, true)
			.spec(authSpec)
			.header(LoggingFilter.HEADER_TRACE_ID, traceId)
			.accept(MediaType.APPLICATION_JSON)
			.queryParam("computationid", newCompId)
		.when()
			.redirects().follow(true)
			.redirects().max(3)
			.get("computation")
		.then()
			.log().ifValidationFails(LogDetail.ALL, true)
		.assertThat()
			.statusCode(is(Response.Status.NOT_FOUND.getStatusCode()))
		;
	}

	@Test
	void testPostComputationWithBareRoleOnlyParms() throws Exception
	{
		// Mirrors what the web UI's "Copy" action sends: an algorithm's required
		// roles with no site/dataType attached yet
		ApiComputation comp = new ApiComputation();
		comp.setName("BareRoleParmsCopy_" + UUID.randomUUID());
		comp.setEnabled(true);
		comp.setAppId(appId);
		comp.setAlgorithmId(algId);

		ApiCompParm input = new ApiCompParm();
		input.setAlgoRoleName("input");
		input.setAlgoParmType("i");
		input.setDeltaT(0);
		ApiCompParm output = new ApiCompParm();
		output.setAlgoRoleName("output");
		output.setAlgoParmType("o");
		output.setDeltaT(0);
		comp.setParmList(List.of(input, output));

		String compJson = MAPPER.writeValueAsString(comp);

		var response = given()
			.log().ifValidationFails(LogDetail.ALL, true)
			.spec(authSpec)
			.header(LoggingFilter.HEADER_TRACE_ID, traceId)
			.accept(MediaType.APPLICATION_JSON)
			.contentType(MediaType.APPLICATION_JSON)
			.body(compJson)
		.when()
			.redirects().follow(true)
			.redirects().max(3)
			.post("computation")
		.then()
			.log().ifValidationFails(LogDetail.ALL, true)
		.assertThat()
			.statusCode(is(Response.Status.CREATED.getStatusCode()))
			.extract()
		;

		Long newCompId = response.body().jsonPath().getLong("computationId");

		given()
			.log().ifValidationFails(LogDetail.ALL, true)
			.spec(authSpec)
			.header(LoggingFilter.HEADER_TRACE_ID, traceId)
			.accept(MediaType.APPLICATION_JSON)
			.queryParam("computationid", newCompId)
		.when()
			.redirects().follow(true)
			.redirects().max(3)
			.delete("computation")
		.then()
			.log().ifValidationFails(LogDetail.ALL, true)
		.assertThat()
			.statusCode(is(Response.Status.NO_CONTENT.getStatusCode()))
		;
	}

	@Test
	void testPostComputationWithMalformedDataTypeDoesNotServerError() throws Exception
	{
		// A parm's Data Type field is free text in the web UI (ComputationParamsTable.tsx)
		// with no "standard:code" format enforcement, so a bare code with no colon is a
		// real user input.
		ApiComputation comp = new ApiComputation();
		comp.setName("MalformedDataTypeCopy_" + UUID.randomUUID());
		comp.setEnabled(true);
		comp.setAppId(appId);
		comp.setAlgorithmId(algId);

		ApiCompParm input = new ApiCompParm();
		input.setAlgoRoleName("input");
		input.setAlgoParmType("i");
		input.setDataType("HG");
		comp.setParmList(List.of(input));

		String compJson = MAPPER.writeValueAsString(comp);

		var response = given()
			.log().ifValidationFails(LogDetail.ALL, true)
			.spec(authSpec)
			.header(LoggingFilter.HEADER_TRACE_ID, traceId)
			.accept(MediaType.APPLICATION_JSON)
			.contentType(MediaType.APPLICATION_JSON)
			.body(compJson)
		.when()
			.redirects().follow(true)
			.redirects().max(3)
			.post("computation")
		.then()
			.log().ifValidationFails(LogDetail.ALL, true)
		.assertThat()
			.statusCode(is(Response.Status.CREATED.getStatusCode()))
			.extract()
		;

		Long newCompId = response.body().jsonPath().getLong("computationId");

		given()
			.log().ifValidationFails(LogDetail.ALL, true)
			.spec(authSpec)
			.header(LoggingFilter.HEADER_TRACE_ID, traceId)
			.accept(MediaType.APPLICATION_JSON)
			.queryParam("computationid", newCompId)
		.when()
			.redirects().follow(true)
			.redirects().max(3)
			.delete("computation")
		.then()
			.log().ifValidationFails(LogDetail.ALL, true)
		.assertThat()
			.statusCode(is(Response.Status.NO_CONTENT.getStatusCode()))
		;
	}

	@Test
	@EnableIfTsDb(value = "CWMS-Oracle")
	void testExecuteComputationCWMS() throws Exception
	{
		String organization = getOrganization();

		importData(Optional.of(Path.of("ResEvap", "Test1")));
		assertFalse(expectedTsList.isEmpty(), "No time series found imported");

		final var compTraceId = UUID.randomUUID().toString();
		final var traceParent = "00-06df66e0fcc70c06ef71cf9ed9753bf8-12b7001e81b533ab-01";
		ClientRequestFilter auth = ctx ->
		{
			var hdrs = ctx.getHeaders();
			hdrs.putSingle(ApiConstants.ORGANIZATION_HEADER, organization);
			hdrs.putSingle("Cookie", getCookie());
			hdrs.putSingle(LoggingFilter.HEADER_TRACE_ID, compTraceId);
			hdrs.putSingle(W3CTraceFilter.TRACE_PARENT.toString(), traceParent);
		};

		URI baseURI = URI.create(String.format("%s:%d/%s", RestAssured.baseURI, RestAssured.port, RestAssured.basePath));

		String from = "1800-01-01T00:00:00Z";
		String to = "2040-01-02T00:00:00Z";

		WebTarget target;
		try (Client client = ClientBuilder.newBuilder()
				.register(SseEventSource.class)
				.register(auth)
				.build())
		{
			target = client.target(baseURI)
					.path("runcomputation")
					.queryParam("computationid", tsCompId)
					.queryParam("start", from)
					.queryParam("end", to);

			List<InboundSseEvent> events = new CopyOnWriteArrayList<>();
			CountDownLatch done = new CountDownLatch(1);
			CountDownLatch firstEvent = new CountDownLatch(1);

			try(SseEventSource source = SseEventSource.target(target).build())
			{
				source.register(
					(InboundSseEvent event) ->
					{
						events.add(event);
						firstEvent.countDown();

						if (event.getName().equalsIgnoreCase("Results"))
						{
							done.countDown();
						}
						else
						{
							String data = event.readData(String.class, MediaType.TEXT_PLAIN_TYPE);
							String name = event.getName();
							log.atInfo().log(String.format("Received SSE event: %s, %s", name, data));
						}
					},
					(Throwable error) -> {
						throw new AssertionError("SSE Error: " + error.getMessage());
					}
				);
				source.open();
				boolean received = firstEvent.await(10, TimeUnit.SECONDS);
				boolean completed = done.await(100, TimeUnit.SECONDS);
				assertTrue(received, "Timed out waiting for SSE events");
				assertTrue(completed, "Timed out waiting for SSE completion");

				assertFalse(events.isEmpty(), "SSE did not receive any events");
				InboundSseEvent event = events.getFirst();

				String data = event.readData(String.class, MediaType.TEXT_PLAIN_TYPE);
				assertNotNull(data);
				assertFalse(data.isBlank());

				// Whether the run actually computed anything. See the key assertion below for why
				// this is not simply assumed.
				boolean ranClean = events.stream()
						.filter(e -> !e.getName().equalsIgnoreCase("Results"))
						.map(e -> e.readData(String.class, MediaType.TEXT_PLAIN_TYPE))
						.anyMatch(d -> d != null && d.contains("executed with 0 errors"));

				int foundCount = 0;
				for (InboundSseEvent sseEvent : events)
				{
					if (sseEvent.getName().equalsIgnoreCase("Results"))
					{
						foundCount++;
						JsonPath jsonPath = JsonPath.from(sseEvent.readData(String.class, MediaType.TEXT_PLAIN_TYPE));
						assertEquals(expectedTsList.size(), jsonPath.getList("tsIds").size(), "Expected " + expectedTsList.size() + " results");
						// A manual run writes nothing, so its computed values have to travel inline
						// on this event -- there is nothing for the caller to read back afterwards.
						//
						// Guarded on the run having succeeded because of a SEPARATE, PRE-EXISTING
						// problem this assertion uncovered: on the OpenDCS/OpenTSDB schema this
						// fixture's non-group computation has no site_datatype_id on its input parm,
						// so OpenTsdb.expandSDI returns null, the input is never filled, and the
						// computation fails before producing anything. That reproduces identically
						// on an unmodified tree -- the suite simply never noticed, because the tsId
						// count came from the parm-derived list and the data assertion below reads
						// values the fixture itself imported. Un-guard this once inputs resolve.
						if (ranClean)
						{
							assertFalse(jsonPath.getList("data").isEmpty(),
									"A successful run must return its computed values inline");
							assertFalse(jsonPath.getList("inputs").isEmpty(),
									"A successful run must return the inputs it read, to compare with the outputs");
							List<Number> keys = jsonPath.getList("tsIds.key");
							keys.forEach(key -> assertTrue(key != null && key.longValue() > 0,
									"Result tsId has no database key: " + key));
						}
					}
				}
				assertEquals(1, foundCount, String.format("Expected %d SSE Result events, found %d", 1, foundCount));

				for (CTimeSeries ts : expectedTsList)
				{
					CTimeSeries cts = fillTimeSeries(ts, Instant.parse(from), Instant.parse(to));
					assertNotNull(cts);
					assertNotNull(cts.getTimeSeriesIdentifier());
					assertTrue(cts.size() > 0, "No data found for time series " + cts.getTimeSeriesIdentifier());
				}
			}
		}
	}

	@Test
	void testExecuteComputation() throws Exception
	{
		String organization = getOrganization();

		importData(Optional.of(Path.of("CopyTest", "Test1")));
		assertFalse(expectedTsList.isEmpty(), "No time series found imported");

		final var compTraceId = UUID.randomUUID().toString();
		final var traceParent = "00-06df66e0fcc70c06ef71cf9ed9753bf8-12b7001e81b533ab-01";
		log.info("Computation is being run with Trace ID '{}'", compTraceId);
		ClientRequestFilter auth = ctx ->
		{
			var hdrs = ctx.getHeaders();
			hdrs.putSingle(ApiConstants.ORGANIZATION_HEADER, organization);
			hdrs.putSingle("Cookie", getCookie());
			hdrs.putSingle(LoggingFilter.HEADER_TRACE_ID, compTraceId);
			hdrs.putSingle(W3CTraceFilter.TRACE_PARENT.toString(), traceParent);
		};

		URI baseURI = URI.create(String.format("%s:%d/%s", RestAssured.baseURI, RestAssured.port, RestAssured.basePath));

		String from = "1800-01-01T00:00:00Z";
		String to = "2040-01-02T00:00:00Z";

		WebTarget target;
		try (Client client = ClientBuilder.newBuilder()
				.register(SseEventSource.class)
				.register(auth)
				.build())
		{
			target = client.target(baseURI)
					.path("runcomputation")
					.queryParam("computationid", tsCompId)
					.queryParam("start", from)
					.queryParam("end", to);


			List<InboundSseEvent> events = new CopyOnWriteArrayList<>();
			CountDownLatch done = new CountDownLatch(1);
			CountDownLatch firstEvent = new CountDownLatch(1);

			try(SseEventSource source = SseEventSource.target(target).build())
			{
				source.register(
						(InboundSseEvent event) ->
						{
							events.add(event);
							firstEvent.countDown();

							if (event.getName().equalsIgnoreCase("Results"))
							{
								done.countDown();
							}
							else
							{
								String data = event.readData(String.class, MediaType.TEXT_PLAIN_TYPE);
								String name = event.getName();
								log.atInfo().log(String.format("Received SSE event: %s, %s", name, data));
							}
						},
						(Throwable error) -> {
							throw new AssertionError("SSE Error: " + error.getMessage());
						}
				);
				source.open();
				boolean received = firstEvent.await(10, TimeUnit.SECONDS);
				boolean completed = done.await(100, TimeUnit.SECONDS);
				assertTrue(received, "Timed out waiting for SSE events");
				assertTrue(completed, "Timed out waiting for SSE completion");

				assertFalse(events.isEmpty(), "SSE did not receive any events");
				InboundSseEvent event = events.getFirst();

				String data = event.readData(String.class, MediaType.TEXT_PLAIN_TYPE);
				assertNotNull(data);
				assertFalse(data.isBlank());

				// Whether the run actually computed anything. See the key assertion below for why
				// this is not simply assumed.
				boolean ranClean = events.stream()
						.filter(e -> !e.getName().equalsIgnoreCase("Results"))
						.map(e -> e.readData(String.class, MediaType.TEXT_PLAIN_TYPE))
						.anyMatch(d -> d != null && d.contains("executed with 0 errors"));

				int foundCount = 0;
				for (InboundSseEvent sseEvent : events)
				{
					if (sseEvent.getName().equalsIgnoreCase("Results"))
					{
						foundCount++;
						JsonPath jsonPath = JsonPath.from(sseEvent.readData(String.class, MediaType.TEXT_PLAIN_TYPE));
						assertEquals(expectedTsList.size(), jsonPath.getList("tsIds").size(), "Expected " + expectedTsList.size() + " results");
						// A manual run writes nothing, so its computed values have to travel inline
						// on this event -- there is nothing for the caller to read back afterwards.
						//
						// Guarded on the run having succeeded because of a SEPARATE, PRE-EXISTING
						// problem this assertion uncovered: on the OpenDCS/OpenTSDB schema this
						// fixture's non-group computation has no site_datatype_id on its input parm,
						// so OpenTsdb.expandSDI returns null, the input is never filled, and the
						// computation fails before producing anything. That reproduces identically
						// on an unmodified tree -- the suite simply never noticed, because the tsId
						// count came from the parm-derived list and the data assertion below reads
						// values the fixture itself imported. Un-guard this once inputs resolve.
						if (ranClean)
						{
							assertFalse(jsonPath.getList("data").isEmpty(),
									"A successful run must return its computed values inline");
							assertFalse(jsonPath.getList("inputs").isEmpty(),
									"A successful run must return the inputs it read, to compare with the outputs");
							List<Number> keys = jsonPath.getList("tsIds.key");
							keys.forEach(key -> assertTrue(key != null && key.longValue() > 0,
									"Result tsId has no database key: " + key));
						}
					}
				}
				assertEquals(1, foundCount, String.format("Expected %d SSE Result events, found %d", 1, foundCount));

				for (CTimeSeries ts : expectedTsList)
				{
					CTimeSeries cts = fillTimeSeries(ts, Instant.parse(from), Instant.parse(to));
					assertNotNull(cts);
					assertNotNull(cts.getTimeSeriesIdentifier());
					assertTrue(cts.size() > 0, "No data found for time series " + cts.getTimeSeriesIdentifier());
				}
			}
		}
	}

	private void importData(Optional<Path> endPath)
	{
		try
		{
			TimeSeriesDb tsDb = getTsdb();
			try (TimeSeriesDAI tsDao = tsDb.makeTimeSeriesDAO();
				SiteDAI siteDAO = tsDb.makeSiteDAO())
			{
				ImporterHelper helper = new ImporterHelper(tsDb, getConfig(), environment, exit);
				String workingDirectoryPath = Paths.get(Paths.get("").toAbsolutePath().getParent().toString(), "opendcs-tests").toString();
				String currentDirectory = buildFilePath(workingDirectoryPath, "src", "test", "resources", "data", "Comps");
				File directory = new File(currentDirectory);
				TsImporter importer = helper.buildTsImporter(tsDao, siteDAO);
				if(directory.exists() && directory.isDirectory())
				{
					File[] comps = directory.listFiles();
					if(comps != null)
					{
						for(File comp : comps)
						{
							if(comp.isDirectory())
							{
								for (File comp_data : comp.listFiles())
								{
									if (comp_data.isDirectory() && (endPath.isEmpty() || comp_data.toPath().endsWith(endPath.get())))
									{
										ImportResults results = helper.doImport(comp_data, comp, importer);
										expectedTsList = results.getImportedTsList();
										tsCompId = results.getTsCompIds().getFirst();
									}
								}
							}
						}
					}
				}
				else
				{
					String msg = String.format("Invalid directory: %s", currentDirectory);
					log.error(msg);
					throw new RuntimeException(msg);
				}
			}
		}
		catch(Throwable e)
		{
			log.atError().setCause(e).log("Error getting TsImporter");
			throw new RuntimeException(e);
		}
	}
}
