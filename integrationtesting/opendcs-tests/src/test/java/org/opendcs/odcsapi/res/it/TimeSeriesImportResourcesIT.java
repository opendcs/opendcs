/*
 *  Copyright 2026 OpenDCS Consortium and its Contributors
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

import jakarta.ws.rs.core.MediaType;
import opendcs.opentsdb.OpenTsdb;
import org.junit.jupiter.api.Test;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

final class TimeSeriesImportResourcesIT extends BaseApiIT
{
    @Test
    void importStoresTimeSeries() throws Throwable
    {
        assumeTrue(getTsdb() instanceof OpenTsdb);
        setUpCreds();
        authenticate();
        String uploadId = given()
            .spec(authSpec)
            .contentType(MediaType.TEXT_PLAIN)
            .body("SET:TZ=UTC\nSET:UNITS=in\nTSID:testsite-pattern.Precip-Cum.Total.1Hour.0.importTest\n"
                + "2024/06/13-11:00:00,1.0,0\n")
        .when()
            .post("import/preview")
        .then()
            .statusCode(200)
            .body("importType", is("timeseries"))
            .extract().path("uploadId");

        given()
            .spec(authSpec)
        .when()
            .post("import/" + uploadId + "/confirm")
        .then()
            .statusCode(200)
            .body("success", is(true))
            .body("message", is("Imported 1 of 1 time series."));
    }
}
