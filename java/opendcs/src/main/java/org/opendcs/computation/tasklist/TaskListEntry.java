package org.opendcs.computation.tasklist;

import java.time.Instant;
import java.util.Map;

import decodes.sql.DbKey;

public interface TaskListEntry
{
    long recordNumber();
    DbKey loadingApplicationId();
    DbKey dataSourceId();
    Instant timeLoaded();
    Instant failTime();
    Map<String, Object> message();
}
