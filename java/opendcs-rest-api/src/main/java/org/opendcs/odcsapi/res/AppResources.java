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

package org.opendcs.odcsapi.res;

import java.util.List;
import java.util.Properties;

import decodes.sql.DbKey;
import decodes.tsdb.CompAppInfo;
import decodes.tsdb.TsdbCompLock;
import ilex.util.PropertiesUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.annotation.security.RolesAllowed;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.opendcs.odcsapi.beans.ApiAppRef;
import org.opendcs.odcsapi.beans.ApiAppStatus;
import org.opendcs.odcsapi.beans.ApiLoadingApp;
import org.opendcs.odcsapi.beans.Status;
import org.opendcs.odcsapi.dao.DbException;
import org.opendcs.odcsapi.errorhandling.DatabaseItemNotFoundException;
import org.opendcs.odcsapi.errorhandling.MissingParameterException;
import org.opendcs.odcsapi.errorhandling.WebAppException;
import org.opendcs.odcsapi.util.ApiConstants;
import org.opendcs.database.api.OpenDcsDataException;
import org.opendcs.database.dai.CompLockDao;
import org.opendcs.database.dai.LoadingAppDao;

/**
 * Resources for editing, monitoring, stopping, and starting processes.
 */
@Path("/")
public final class AppResources extends OpenDcsResource
{
	private static final String NO_APP_FOUND = "No such app with ID: %s";
	private static final String APP_TYPE_PROPERTY = "appType";
	private static final WebAppException UNABLE_TO_GET_APP_DAO =
		new WebAppException(Response.Status.INTERNAL_SERVER_ERROR.getStatusCode(),
							"No Loading Application DAO available.");
	private static final WebAppException UNABLE_TO_GET_COMPLOCK_DAO =
		new WebAppException(Response.Status.INTERNAL_SERVER_ERROR.getStatusCode(),
				 			"No Comp Lock DAO available.");

	@GET
	@Path("apprefs")
	@Produces(MediaType.APPLICATION_JSON)
	@RolesAllowed({ApiConstants.ODCS_API_USER, ApiConstants.ODCS_API_ADMIN})
	@Operation(
			summary = "Retrieves a list of application references",
			description = "Example:  \n\n    http://localhost:8080/odcsapi/apprefs",
			responses = {
					@ApiResponse(responseCode = "200", description = "Success",
							content = @Content(mediaType = MediaType.APPLICATION_JSON,
									array = @ArraySchema(schema = @Schema(implementation = ApiAppRef.class)))),
					@ApiResponse(responseCode = "500", description = "Internal Server Error")
			},
			tags = {"REST - Loading Application Records"}
	)
	public Response getAppRefs() throws WebAppException
	{
		final var db = createDb();
		try (var tx = db.newTransaction())
		{
			final var appDao = db.getDao(LoadingAppDao.class)
								   .orElseThrow(() -> UNABLE_TO_GET_APP_DAO);
			final var apps = appDao.getAll(tx, -1, -1);
			List<ApiAppRef> ret = apps.stream().map(AppResources::map).toList();
			return Response.ok().entity(ret).build();
		}
		catch (OpenDcsDataException ex)
		{
			throw new WebAppException(Response.Status.INTERNAL_SERVER_ERROR.getStatusCode(),
									  "Unable to retrieve Loading App References.", ex);
		}
	}

	static ApiAppRef map(CompAppInfo app)
	{
		ApiAppRef ret = new ApiAppRef();
		ret.setAppId(app.getAppId().getValue());
		ret.setAppName(app.getAppName());
		ret.setAppType(app.getAppType());
		ret.setComment(app.getComment());
		ret.setLastModified(app.getLastModified());
		return ret;
	}

	@GET
	@Path("app")
	@Produces(MediaType.APPLICATION_JSON)
	@RolesAllowed({ApiConstants.ODCS_API_USER, ApiConstants.ODCS_API_ADMIN})
	@Operation(
			summary = "Retrieve a Single Application by its ID",
			description = "Example: \n\n    http://localhost:8080/odcsapi/app?appid=4  \n",
			responses = {
					@ApiResponse(responseCode = "200", description = "Success",
							content = @Content(mediaType = MediaType.APPLICATION_JSON,
									schema = @Schema(implementation = ApiLoadingApp.class))),
					@ApiResponse(responseCode = "400", description = "Bad Request - Missing required appId parameter"),
					@ApiResponse(responseCode = "404", description = "Not Found - No app found with the given ID"),
					@ApiResponse(responseCode = "500", description = "Internal Server Error")
			},
			tags = {"REST - Loading Application Records"}
	)
	public Response getApp(@Parameter(description = "App ID", required = true, example = "4",
			schema = @Schema(implementation = Long.class))
		@QueryParam("appid") Long appId)
			throws WebAppException, DbException
	{
		if (appId == null)
		{
			throw new MissingParameterException("Missing required appid parameter.");
		}

		final var db = createDb();
		try (var tx = db.newTransaction())
		{
			final var appDao = db.getDao(LoadingAppDao.class)
								   .orElseThrow(() -> UNABLE_TO_GET_APP_DAO);
			final var app = appDao.getById(tx, DbKey.createDbKey(appId))
								  .orElseThrow(() -> new DatabaseItemNotFoundException(String.format(NO_APP_FOUND, appId)));
			return Response.ok().entity(mapLoading(app)).build();
		}
		catch (OpenDcsDataException ex)
		{
			throw new WebAppException(Response.Status.INTERNAL_SERVER_ERROR.getStatusCode(),
									  "Unable to retrieve Loading App", ex);
		}
	}

	@POST
	@Path("app")
	@Consumes(MediaType.APPLICATION_JSON)
	@Produces(MediaType.APPLICATION_JSON)
	@RolesAllowed({ApiConstants.ODCS_API_USER, ApiConstants.ODCS_API_ADMIN})
	@Operation(
			summary = "Create or Overwrite Existing App",
			description = "The App POST method takes a single DECODES Loading Application in JSON format, "
					+ "as described above for GET.  \n\n"
					+ "For creating a new record, leave appId out of the passed data structure.  \n\n"
					+ "For overwriting an existing one, include the appId that was previously returned. "
					+ "The app in the database is replaced with the one sent.",
			requestBody = @RequestBody(
					description = "Loading App",
					required = true,
					content = @Content(mediaType = MediaType.APPLICATION_JSON,
							schema = @Schema(implementation = ApiLoadingApp.class),
					examples = {
							@ExampleObject(name = "Basic", value = ResourceExamples.AppExamples.BASIC),
							@ExampleObject(name = "New", value = ResourceExamples.AppExamples.NEW),
							@ExampleObject(name = "Update", value = ResourceExamples.AppExamples.UPDATE)
					})
			),
			responses = {
					@ApiResponse(responseCode = "201", description = "Successfully stored application",
							content = @Content(schema = @Schema(implementation = ApiLoadingApp.class),
									mediaType = MediaType.APPLICATION_JSON)),
					@ApiResponse(responseCode = "500", description = "Database error occurred",
							content = @Content(schema = @Schema(implementation = Status.class),
									mediaType = MediaType.APPLICATION_JSON))
			},
			tags = {"REST - Loading Application Records"}
	)
	public Response postApp(ApiLoadingApp app)
			throws WebAppException
	{
		final var db = createDb();
		final var appDao = db.getDao(LoadingAppDao.class)
							   .orElseThrow(() -> UNABLE_TO_GET_APP_DAO);
		try (var tx = db.newTransaction())
		{
			return tx.wrapErrors(() ->
			{
				CompAppInfo compApp = map(app);
				final var savedApp = appDao.save(tx, compApp);
				return Response.status(Response.Status.CREATED)
						.entity(mapLoading(savedApp))
						.build();
			});
		}
		catch (OpenDcsDataException ex)
		{
			throw new WebAppException(Response.Status.INTERNAL_SERVER_ERROR.getStatusCode(),
									  "Unable save Loading App", ex);
		}
	}

	static CompAppInfo map(ApiLoadingApp app)
	{
		CompAppInfo ret = new CompAppInfo();
		if (app.getAppId() != null)
		{
			ret.setAppId(DbKey.createDbKey(app.getAppId()));
		}
		else
		{
			ret.setAppId(DbKey.NullKey);
		}
		ret.setAppName(app.getAppName());
		ret.setComment(app.getComment());
		ret.setLastModified(app.getLastModified());
		ret.setProperties(app.getProperties());
		ret.setManualEditApp(app.isManualEditingApp());
		// The app type is stored as the "appType" property but exposed as its own
		// field, so the field wins over any copy a client sends in properties.
		// Without a field, a properties copy is kept for clients that only set it
		// there.
		String appType = app.getAppType();
		if (appType != null && !appType.isEmpty())
		{
			removeAppTypeProperty(ret.getProperties());
			ret.setProperty(APP_TYPE_PROPERTY, appType);
		}
		return ret;
	}

	/**
	 * Removes every key CompAppInfo.getAppType() could read the app type from.
	 * It matches the name ignoring case and surrounding spaces, so a stray
	 * "apptype" left beside "appType" could still be read as the app's type.
	 */
	private static void removeAppTypeProperty(Properties props)
	{
		props.keySet().removeIf(key -> APP_TYPE_PROPERTY.equalsIgnoreCase(key.toString().trim()));
	}

	@DELETE
	@Path("app")
	@Consumes(MediaType.APPLICATION_JSON)
	@Produces(MediaType.APPLICATION_JSON)
	@RolesAllowed({ApiConstants.ODCS_API_USER, ApiConstants.ODCS_API_ADMIN})
	@Operation(
			summary = "Delete Existing Loading App",
			description = "Required argument appid must be passed in the URL.  \n\n"
					+ "This operation will fail if the loading application is currently being used by any "
					+ "computations or schedule entries, or if it is currently running and has "
					+ "an active CP_COMP_PROC_LOCK record.",
			responses = {
					@ApiResponse(responseCode = "204", description = "Successfully deleted application"),
					@ApiResponse(responseCode = "400", description = "Bad Request - Missing required appId parameter"),
					@ApiResponse(responseCode = "409", description = "Unable to process request, Application is in use.",
							content = @Content(mediaType = MediaType.APPLICATION_JSON,
									schema = @Schema(implementation = Status.class))),
					@ApiResponse(responseCode = "404", description = "Not Found - No app found with the given ID"),
					@ApiResponse(responseCode = "500", description = "Internal Server Error")
			},
			tags = {"REST - Loading Application Records"}
	)
	public Response deleteApp(@Parameter(description = "App ID", required = true, example = "4",
			schema = @Schema(implementation = Long.class))
		@QueryParam("appid") Long appId)
			throws WebAppException
	{
		if (appId == null)
		{
			throw new MissingParameterException("Missing required appid parameter.");
		}

		final var db = createDb();
		final var appDao = db.getDao(LoadingAppDao.class)
							   .orElseThrow(() -> UNABLE_TO_GET_APP_DAO);
		try (var tx = db.newTransaction())
		{
			return tx.wrapErrors(() ->
			{
				appDao.delete(tx, DbKey.createDbKey(appId));
				return Response.noContent()
						.entity("appId with ID " + appId + " deleted").build();
			});
		}
		catch (OpenDcsDataException ex)
		{
			throw new WebAppException(Response.Status.INTERNAL_SERVER_ERROR.getStatusCode(),
									  "Unable to delete Loading APp", ex);
		}
	}

	@GET
	@Path("appstat")
	@Produces(MediaType.APPLICATION_JSON)
	@RolesAllowed({ApiConstants.ODCS_API_USER, ApiConstants.ODCS_API_ADMIN})
	@Operation(
			summary = "Returns an array with one element for each application",
			description = "REST - Loading Application Records describes API methods for retrieving and manipulating "
					+ "'Loading Application' records. The concept of a 'Loading App' has been generalized to include "
					+ "any application that is known by the OpenDCS software. \nApplications each have a set of properties. "
					+ "The following properties are relevant to M&C: \n\n"
					+ "•\tstartCmd – A string contains a command used to start the application on this server. "
					+ "Most of the OpenDCS apps use lock records to ensure that only a single instance can run at a time.\n\n"
					+ "•\tMonitor – A Boolean (true/false) value indicating whether this app should listen for "
					+ "'event clients.' The API can act as an event client. Event clients can connect to the app "
					+ "via a socket and pull a list of events generated by the app. This is typically used to provide "
					+ "a scrolling event window.\n\n •\tEventPort – If set, this property determines the port that this "
					+ "app will listen on for event clients. If not set (the usual case), the port is determined by "
					+ "the formula: port = (pid % 10000) + 20000\n\n"
					+ "Example:  \n\n"
					+ "`http://localhost:8080/odcsapi/appstat`\n          \n          \n"
					+ "The returned structure is an array with one element for each application returned by the "
					+ "'GET apprefs' method described in the method GET /apprefs\n\n"
					+ "If an application is currently running, the 'pid' will be the system process ID, "
					+ "and 'heartbeat' will be a valid date/time. Also 'status' will be set to some relevant string "
					+ "for that application. For example, the *compproc app* sets its status to the number of "
					+ "computation runs and errors.\n\n"
					+ "         [\n"
					+ "            {\n"
					+ "              \"appId\": 1,\n"
					+ "              \"appName\": \"decodes\",\n"
					+ "              \"appType\": null,\n"
					+ "              \"hostname\": null,\n"
					+ "              \"pid\": null,\n"
					+ "              \"heartbeat\": null,\n"
					+ "              \"eventPort\": null,\n"
					+ "              \"status\": \"Inactive\"\n"
					+ "            },\n"
					+ "            {\n"
					+ "              \"appId\": 4,\n"
					+ "              \"appName\": \"compproc\",\n"
					+ "              \"appType\": \"computationprocess\",\n"
					+ "              \"hostname\": \"mmaloney3.local\",\n"
					+ "              \"pid\": 12176,\n"
					+ "              \"heartbeat\": \"2023-05-25T16:34:18.073Z[UTC]\",\n"
					+ "              \"eventPort\": null,\n"
					+ "              \"status\": \"Cmps: 0/0\"\n"
					+ "            },\n"
					+ "            {\n"
					+ "              \"appId\": 5,\n"
					+ "              \"appName\": \"compproc_regtest\",\n"
					+ "              \"appType\": null,\n"
					+ "              \"hostname\": null,\n"
					+ "              \"pid\": null,\n"
					+ "              \"heartbeat\": null,\n"
					+ "              \"eventPort\": null,\n"
					+ "              \"status\": \"Inactive\"\n"
					+ "            },\n"
					+ "            {\n"
					+ "              \"appId\": 8,\n"
					+ "              \"appName\": \"utility\",\n"
					+ "              \"appType\": \"utility\",\n"
					+ "              \"hostname\": null,\n"
					+ "              \"pid\": null,\n"
					+ "              \"heartbeat\": null,\n"
					+ "              \"eventPort\": null,\n"
					+ "              \"status\": \"Inactive\"\n"
					+ "            },\n"
					+ "            {\n"
					+ "              \"appId\": 18,\n"
					+ "              \"appName\": \"StaleDataChecker\",\n"
					+ "              \"appType\": null,\n"
					+ "              \"hostname\": null,\n"
					+ "              \"pid\": null,\n"
					+ "              \"heartbeat\": null,\n"
					+ "              \"eventPort\": null,\n"
					+ "              \"status\": \"Inactive\"\n"
					+ "            },\n"
					+ "            {\n"
					+ "              \"appId\": 19,\n"
					+ "              \"appName\": \"compedit\",\n"
					+ "              \"appType\": null,\n"
					+ "              \"hostname\": null,\n"
					+ "              \"pid\": null,\n"
					+ "              \"heartbeat\": null,\n"
					+ "              \"eventPort\": null,\n"
					+ "              \"status\": \"Inactive\"\n"
					+ "            },\n"
					+ "            {\n"
					+ "              \"appId\": 20,\n"
					+ "              \"appName\": \"corrections\",\n"
					+ "              \"appType\": null,\n"
					+ "              \"hostname\": null,\n"
					+ "              \"pid\": null,\n"
					+ "              \"heartbeat\": null,\n"
					+ "              \"eventPort\": null,\n"
					+ "              \"status\": \"Inactive\"\n"
					+ "            },\n"
					+ "            {\n"
					+ "              \"appId\": 21,\n"
					+ "              \"appName\": \"limits\",\n"
					+ "              \"appType\": null,\n"
					+ "              \"hostname\": null,\n"
					+ "              \"pid\": null,\n"
					+ "              \"heartbeat\": null,\n"
					+ "              \"eventPort\": null,\n"
					+ "              \"status\": \"Inactive\"\n"
					+ "            },\n"
					+ "            {\n"
					+ "              \"appId\": 22,\n"
					+ "              \"appName\": \"statmon\",\n"
					+ "              \"appType\": null,\n"
					+ "              \"hostname\": null,\n"
					+ "              \"pid\": null,\n"
					+ "              \"heartbeat\": null,\n"
					+ "              \"eventPort\": null,\n"
					+ "              \"status\": \"Inactive\"\n"
					+ "            },\n"
					+ "            {\n"
					+ "              \"appId\": 23,\n"
					+ "              \"appName\": \"dcpmon\",\n"
					+ "              \"appType\": null,\n"
					+ "              \"hostname\": null,\n"
					+ "              \"pid\": null,\n"
					+ "              \"heartbeat\": null,\n"
					+ "              \"eventPort\": null,\n"
					+ "              \"status\": \"Inactive\"\n"
					+ "            },\n"
					+ "            {\n"
					+ "              \"appId\": 25,\n"
					+ "              \"appName\": \"CompEdit\",\n"
					+ "              \"appType\": \"gui\",\n"
					+ "              \"hostname\": null,\n"
					+ "              \"pid\": null,\n"
					+ "              \"heartbeat\": null,\n"
					+ "              \"eventPort\": null,\n"
					+ "              \"status\": \"Inactive\"\n"
					+ "            },\n"
					+ "            {\n"
					+ "              \"appId\": 26,\n"
					+ "              \"appName\": \"RoutingScheduler\",\n"
					+ "              \"appType\": \"routingscheduler\",\n"
					+ "              \"hostname\": null,\n"
					+ "              \"pid\": null,\n"
					+ "              \"heartbeat\": null,\n"
					+ "              \"eventPort\": null,\n"
					+ "              \"status\": \"Inactive\"\n"
					+ "            },\n"
					+ "            {\n"
					+ "              \"appId\": 27,\n"
					+ "              \"appName\": \"compdepends\",\n"
					+ "              \"appType\": \"compdepends\",\n"
					+ "              \"hostname\": null,\n"
					+ "              \"pid\": null,\n"
					+ "              \"heartbeat\": null,\n"
					+ "              \"eventPort\": null,\n"
					+ "              \"status\": \"Inactive\"\n"
					+ "            }\n"
					+ "          ]\n"
					+ "\n",
			responses = {
					@ApiResponse(responseCode = "200", description = "Successfully retrieved application statistics",
						content = @Content(mediaType = MediaType.APPLICATION_JSON,
							array = @ArraySchema(schema = @Schema(implementation = ApiAppStatus.class)))),
					@ApiResponse(responseCode = "500", description = "Internal Server Error")
			},
			tags = {"OpenDCS Process Monitor and Control (APP)"}
	)
	public Response getAppStat() throws WebAppException
	{
		var db = createDb();
		var dao = db.getDao(CompLockDao.class).orElseThrow(() -> UNABLE_TO_GET_COMPLOCK_DAO); 
		try (var tx = db.newTransaction())
		{
			return Response.ok()
					.entity(
						tx.wrapErrors(() ->
							dao.getAll(tx, -1, -1)
								.stream()
								.filter(l -> !l.isStale())
								.map(l -> map(l))
								.toList()
						))
					.build();
		}
		catch (OpenDcsDataException ex)
		{
			throw new WebAppException(Response.Status.INTERNAL_SERVER_ERROR.getStatusCode(), "Unable to retrieve comp locks.", ex);
		}
	}

	static ApiAppStatus map(TsdbCompLock lock)
	{
		ApiAppStatus ret = new ApiAppStatus();
		ret.setAppId(lock.getAppId().getValue());
		ret.setAppName(lock.getAppName());
		ret.setHostname(lock.getHost());
		ret.setPid((long) lock.getPID());
		ret.setHeartbeat(lock.getHeartbeat());
		ret.setStatus(lock.getStatus());
		// Event port is not longer supported, don't propagate the data in new systems.
		return ret;
	}

	static ApiLoadingApp mapLoading(CompAppInfo app)
	{
		ApiLoadingApp ret = new ApiLoadingApp();
		ret.setAppId(app.getAppId().getValue());
		ret.setAppName(app.getAppName());
		ret.setComment(app.getComment());
		ret.setLastModified(app.getLastModified());
		ret.setManualEditingApp(app.getManualEditApp());
		ret.setAppType(app.getAppType());
		// appType is returned only as its own field. Echoing it in properties as
		// well gave editors two controls for one value: deleting the property
		// came back on save because the field rewrote it, and clearing the field
		// was undone by the property copy (#2349).
		Properties props = new Properties();
		if (app.getProperties() != null)
		{
			PropertiesUtil.copyProps(props, app.getProperties());
		}
		removeAppTypeProperty(props);
		ret.setProperties(props);
		return ret;
	}

}
