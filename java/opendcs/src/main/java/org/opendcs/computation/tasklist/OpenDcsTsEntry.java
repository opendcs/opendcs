package org.opendcs.computation.tasklist;

import java.time.Instant;
import java.util.Map;

import decodes.sql.DbKey;

/**
 * NOTE this *SHOULD* go in opendcs-implementation. However, we haven't gotten that far in the OpenDcsOperations
 * or DAO design. Thus, we're starting here.
 * OpenDcsTsEntry
 */
public record OpenDcsTsEntry(long recordNumber, DbKey loadingApplicationId,
    DbKey dataSourceId, Instant timeLoaded, Instant failTime, Map<String, Object> message, DbKey tsId, Instant start,Instant end, boolean delete) implements TaskListEntry
{
    public OpenDcsTsEntry(long recordNumber, DbKey loadingApplicationId,
    DbKey dataSourceId, Instant timeLoaded, Instant failTime, Map<String, Object> message)
    {
        this(recordNumber, loadingApplicationId, dataSourceId, timeLoaded, failTime, message,
            DbKey.createDbKey((Long)message.get("ts_id")),
            Instant.ofEpochMilli((long)message.get("begin")),
            Instant.ofEpochMilli((long)message.get("end")),
            message.get("delete").equals("Y") ? true : false
        );
    }
}
