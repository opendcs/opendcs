/*
 *  Copyright 2024 OpenDCS Consortium and its Contributors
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

package org.opendcs.odcsapi.sec;

import java.io.Serializable;
import java.security.Principal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Map;

import org.opendcs.database.model.User;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonUnwrapped;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema (description = "user principal object.")
public final class OpenDcsPrincipal implements Principal, Serializable
{
	public static final String USER_PRINCIPAL_SESSION_ATTRIBUTE = "opendcs-user-principal";
	private static final long serialVersionUID = -2116796045388257540L;

	// IdentityProviders may not be fully initialized and thus information can't be retrieved.
	// NOTE: that may need to change as better user profile information is created.
	@JsonIgnoreProperties({"roles", "identityProviders"})
	@JsonUnwrapped
	@SuppressWarnings ("java:S1948") // User is serializable just doesn't get seen as such
	private final User user;

	private final Map<String, ArrayList<OpenDcsApiRole>> roles;

	public OpenDcsPrincipal(User user, Map<String, ArrayList<OpenDcsApiRole>> roles)
	{
		this.user = user;
		this.roles = Collections.unmodifiableMap(roles);
	}

	@JsonIgnore
	@Override
	public String getName()
	{
		return user.email;
	}

	@JsonIgnore
	public User getUser()
	{
		return this.user;
	}

	public Map<String, ArrayList<OpenDcsApiRole>> getRoles()
	{
		return roles;
	}
}
