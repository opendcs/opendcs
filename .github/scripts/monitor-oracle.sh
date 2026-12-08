#!/usr/bin/env bash

# Collect Oracle listener status, session counts, resource usage, and logs while integration tests run.
set -u

output_dir=$1
mkdir -p "$output_dir" || exit 1
monitor_log="$output_dir/monitor.log"

log_monitor() {
    printf '%s %s\n' "$(date -u '+%Y-%m-%dT%H:%M:%SZ')" "$*" >> "$monitor_log"
}

log_monitor 'Starting Oracle container monitor'
previous_containers='unknown'

collect_snapshot() {
    local snapshot=$1 sample_log=$2 temporary status
    shift 2

    temporary=$(mktemp "$output_dir/.${snapshot##*/}.XXXXXX" 2>> "$sample_log") || return
    if timeout 8s "$@" > "$temporary" 2>&1; then
        mv -f -- "$temporary" "$snapshot" 2>> "$sample_log" && return
    else
        status=$?
        printf 'Failed to collect %s (exit %s)\n' "${snapshot##*/}" "$status" >> "$sample_log"
        cat "$temporary" >> "$sample_log"
    fi
    rm -f -- "$temporary"
}

while true; do
    if ! containers=$(timeout 8s docker ps --filter 'label=org.opendcs.test.oracle=true' \
            --format '{{.ID}}' 2>> "$monitor_log"); then
        log_monitor 'Docker container discovery failed'
        sleep 10
        continue
    fi
    if [[ "$containers" != "$previous_containers" ]]; then
        container_list=${containers//$'\n'/, }
        log_monitor "Oracle containers: ${container_list:-none}"
        previous_containers=$containers
    fi
    while IFS= read -r container_id; do
        [[ -n "$container_id" ]] || continue
        sample_log="$output_dir/samples-$container_id.log"
        {
            date -u '+%Y-%m-%dT%H:%M:%SZ'
            timeout 8s docker exec --user oracle "$container_id" bash -lc 'lsnrctl services'
            timeout 8s docker exec -i --user oracle "$container_id" bash -lc 'sqlplus -L -s / as sysdba' <<'SQL'
WHENEVER SQLERROR EXIT FAILURE
SET LINESIZE 240 PAGESIZE 1000 TRIMSPOOL ON
COLUMN username FORMAT A24
COLUMN program FORMAT A48
SELECT resource_name, current_utilization, max_utilization, limit_value
FROM v$resource_limit
WHERE resource_name IN ('processes', 'sessions');
SELECT con_id, username, status, program, COUNT(*) AS session_count
FROM v$session
WHERE type = 'USER'
GROUP BY con_id, username, status, program
ORDER BY session_count DESC;
EXIT
SQL
            timeout 8s docker stats --no-stream "$container_id"
        } >> "$sample_log" 2>&1
        collect_snapshot "$output_dir/container-$container_id.log" "$sample_log" \
            docker logs --timestamps --tail 200 "$container_id"
        collect_snapshot "$output_dir/alert-listener-$container_id.log" "$sample_log" \
            docker exec --user oracle "$container_id" bash -lc \
            'find /opt/oracle/diag -type f \( -name "alert_*.log" -o -name "listener.log" \) -exec tail -n 200 {} +'
    done <<< "$containers"
    sleep 10
done
