package com.sporthub.batch.shared;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.batch.core.*;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.explore.JobExplorer;
import org.springframework.batch.item.support.ListItemReader;
import org.springframework.batch.repeat.RepeatStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Service;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@Service
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(
        name = "sporthub.batch.enabled",
        havingValue = "true")
public class BatchService {
    public record Preview(
            String token,
            int total,
            int valid,
            int invalid,
            List<RowError> errors,
            String digest,
            List<PreviewRow> rows) {}

    public record PreviewRow(int row, Map<String, String> values, List<String> errors) {}

    private static final class InputRow {
        final int number;
        final List<String> values;

        InputRow(int n, List<String> v) {
            number = n;
            values = new ArrayList<>(v);
        }

        void clear() {
            values.clear();
        }

        @Override
        public String toString() {
            return "InputRow[REDACTED]";
        }
    }

    public record RowError(int row, List<String> codes) {}

    private record Pending(
            long actor,
            String resource,
            String digest,
            Instant expires,
            List<InputRow> rows,
            List<RowError> errors,
            int total) {
        @Override
        public String toString() {
            return "Pending[REDACTED]";
        }

        void clear() {
            rows.forEach(InputRow::clear);
        }
    }

    private final ConcurrentMap<String, Pending> pending = new ConcurrentHashMap<>();
    private final BatchRegistry registry;
    private final BatchAccess access;
    private final JobRepository repository;
    private final JobExplorer explorer;
    private final PlatformTransactionManager manager;
    private final TaskExecutor executor;
    private final JdbcTemplate jdbc;
    private final BatchLineageGate gate;
    private final BatchReports reports;
    private final Set<Long> active = ConcurrentHashMap.newKeySet();

    public BatchService(
            BatchRegistry registry,
            BatchAccess access,
            JobRepository repository,
            JobExplorer explorer,
            PlatformTransactionManager manager,
            @Qualifier("sporthubBatchExecutor") TaskExecutor executor,
            javax.sql.DataSource ds,
            BatchLineageGate gate,
            BatchReports reports) {
        this.registry = registry;
        this.access = access;
        this.repository = repository;
        this.explorer = explorer;
        this.manager = manager;
        this.executor = executor;
        this.jdbc = new JdbcTemplate(ds);
        this.gate = gate;
        this.reports = reports;
    }

    private void ready() {
        try {
            gate.requireReady();
        } catch (RuntimeException missing) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE, "BATCH_SCHEMA_NOT_READY");
        }
    }

    public byte[] template(String username, String resource) {
        var type = registry.require(resource);
        access.require(username, type.importPermission());
        return (String.join(",", type.importColumns()) + "\r\n").getBytes(StandardCharsets.UTF_8);
    }

    @org.springframework.transaction.annotation.Transactional(
            readOnly = true,
            isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public synchronized Preview preview(String username, String resource, byte[] input) {
        var type = registry.require(resource);
        long actor = access.require(username, type.importPermission());
        ready();
        expirePreviews();
        if (pending.size() >= 20)
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "PREVIEW_CAPACITY");
        String digest;
        try {
            digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException();
        }
        List<List<String>> rows;
        try {
            rows = BatchCsv.parse(input);
        } finally {
            Arrays.fill(input, (byte) 0);
        }
        if (!rows.getFirst().equals(type.importColumns()))
            throw new IllegalArgumentException("CSV_COLUMNS_REQUIRED");
        var accepted = new ArrayList<InputRow>();
        var errors = new ArrayList<RowError>();
        var previewRows = new ArrayList<PreviewRow>();
        var seen = new HashSet<String>();
        for (int i = 1; i < rows.size(); i++) {
            var row = rows.get(i);
            var issues =
                    new ArrayList<>(
                            type.validateForActor(new BatchResource.Actor(actor, username), row));
            for (String key : type.duplicateKeys(row))
                if (!seen.add(key)) issues.add("DUPLICATE_IN_FILE");
            var safe = new LinkedHashMap<String, String>();
            for (int c = 0; c < Math.min(row.size(), type.importColumns().size()); c++)
                if (!type.secretColumns().contains(type.importColumns().get(c)))
                    safe.put(type.importColumns().get(c), row.get(c));
            previewRows.add(new PreviewRow(i + 1, Map.copyOf(safe), List.copyOf(issues)));
            if (issues.isEmpty()) accepted.add(new InputRow(i + 1, row));
            else errors.add(new RowError(i + 1, List.copyOf(issues)));
        }
        String token = UUID.randomUUID().toString();
        pending.put(
                token,
                new Pending(
                        actor,
                        resource,
                        digest,
                        Instant.now().plusSeconds(600),
                        List.copyOf(accepted),
                        List.copyOf(errors),
                        rows.size() - 1));
        return new Preview(
                token,
                rows.size() - 1,
                accepted.size(),
                errors.size(),
                List.copyOf(errors),
                digest,
                List.copyOf(previewRows));
    }

    @org.springframework.scheduling.annotation.Scheduled(fixedDelay = 60000)
    public synchronized void expirePreviews() {
        pending.entrySet()
                .removeIf(
                        e -> {
                            if (e.getValue().expires.isBefore(Instant.now())) {
                                e.getValue().clear();
                                return true;
                            }
                            return false;
                        });
    }

    @org.springframework.scheduling.annotation.Scheduled(fixedDelay = 3600000)
    public void expireArtifacts() {
        try {
            ready();
            reports.expire();
        } catch (RuntimeException unavailable) {
        }
    }

    public Map<String, Object> configuration(String username, String resource) {
        var type = registry.require(resource);
        access.require(username, type.exportPermission());
        ready();
        return Map.of(
                "id",
                type.id(),
                "importColumns",
                type.importColumns(),
                "secretColumns",
                type.secretColumns(),
                "exportColumns",
                type.exportColumns().stream().sorted().toList(),
                "maxBytes",
                BatchCsv.MAX_BYTES,
                "maxRows",
                BatchCsv.MAX_ROWS,
                "instructions",
                type.instructions(),
                "catchUp",
                type.catchUpAction(),
                "importAllowed",
                access.allows(username, type.importPermission()),
                "exportAllowed",
                access.allows(username, type.exportPermission()));
    }

    public synchronized String importRows(
            String username, String resource, String token, String digest, String command) {
        canonical(command);
        var type = registry.require(resource);
        long actor = access.require(username, type.importPermission());
        ready();
        var prior = findCommand(actor, resource, "IMPORT", command);
        if (prior != null) {
            if (!Objects.equals(
                    explorer.getJobExecution(Long.parseLong(prior))
                            .getJobParameters()
                            .getString("inputDigest"),
                    digest))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "COMMAND_PAYLOAD_CHANGED");
            return prior;
        }
        var input = pending.get(token);
        if (input == null
                || input.actor != actor
                || !input.resource.equals(resource)
                || !input.digest.equals(digest)
                || !Instant.now().isBefore(input.expires)
                || input.rows.isEmpty())
            throw new IllegalArgumentException("PREVIEW_EXPIRED_OR_SCOPE");
        var current = new java.util.concurrent.atomic.AtomicInteger();
        var read = new ListItemReader<InputRow>(input.rows);
        var step =
                new StepBuilder(resource + ".import", repository)
                        .<InputRow, InputRow>chunk(1, manager)
                        .transactionAttribute(readCommitted())
                        .reader(
                                () -> {
                                    var row = read.read();
                                    if (row != null) current.set(row.number);
                                    return row;
                                })
                        .processor(
                                row -> {
                                    try {
                                        if (access.require(username, type.importPermission())
                                                != actor)
                                            throw new SecurityException("ACTOR_CHANGED");
                                        return row;
                                    } catch (RuntimeException denied) {
                                        throw new IllegalStateException(
                                                "WORKER_PERMISSION_REVOKED");
                                    }
                                })
                        .writer(
                                chunk -> {
                                    if (access.require(username, type.importPermission()) != actor)
                                        throw new IllegalStateException(
                                                "WORKER_PERMISSION_REVOKED");
                                    for (var row : chunk) {
                                        List<String> issues;
                                        try {
                                            issues =
                                                    type.validateForActor(
                                                            new BatchResource.Actor(
                                                                    actor, username),
                                                            row.values);
                                        } catch (RuntimeException unavailable) {
                                            throw new IllegalStateException(
                                                    "ROW_VALIDATION_UNAVAILABLE");
                                        }
                                        long execution =
                                                org.springframework.batch.core.scope.context
                                                        .StepSynchronizationManager.getContext()
                                                        .getStepExecution()
                                                        .getJobExecutionId();
                                        if (!issues.isEmpty()) {
                                            reports.record(
                                                    execution,
                                                    row.number,
                                                    "REJECTED",
                                                    reportCode(issues));
                                            continue;
                                        }
                                        try {
                                            type.writeForActor(
                                                    new BatchResource.Actor(actor, username),
                                                    row.values);
                                        } catch (RuntimeException failure) {
                                            throw new IllegalStateException(
                                                    "ACCOUNT_ROW_WRITE_FAILED");
                                        }
                                        reports.record(execution, row.number, "SUCCESS", "CREATED");
                                    }
                                })
                        .listener(
                                new StepExecutionListener() {
                                    public ExitStatus afterStep(StepExecution execution) {
                                        if (execution.getStatus() != BatchStatus.COMPLETED) {
                                            try {
                                                new TransactionTemplate(manager)
                                                        .executeWithoutResult(
                                                                status ->
                                                                        reports.unresolvedIfAbsent(
                                                                                execution
                                                                                        .getJobExecutionId(),
                                                                                current.get()));
                                            } catch (RuntimeException unavailable) {
                                            }
                                            execution.getFailureExceptions().clear();
                                            execution.addFailureException(
                                                    new IllegalStateException(
                                                            "ROW_STOPPED_RECONCILE_COMMITTED_REPORTS"));
                                            return new ExitStatus(
                                                    "FAILED",
                                                    "ROW_STOPPED_RECONCILE_COMMITTED_REPORTS");
                                        }
                                        return null;
                                    }
                                })
                        .build();
        var job =
                new JobBuilder(resource + ".import", repository)
                        .preventRestart()
                        .listener(
                                new JobExecutionListener() {
                                    public void beforeJob(JobExecution execution) {
                                        try {
                                            if (access.require(username, type.importPermission())
                                                    != actor) throw new SecurityException();
                                        } catch (RuntimeException denied) {
                                            throw new IllegalStateException(
                                                    "WORKER_PERMISSION_REVOKED");
                                        }
                                        new TransactionTemplate(manager)
                                                .executeWithoutResult(
                                                        status -> {
                                                            for (var error : input.errors)
                                                                reports.record(
                                                                        execution.getId(),
                                                                        error.row(),
                                                                        "REJECTED",
                                                                        reportCode(error.codes()));
                                                        });
                                    }

                                    public void afterJob(JobExecution execution) {
                                        input.clear();
                                    }
                                })
                        .start(step)
                        .build();
        var params =
                params(actor, resource, "IMPORT", command)
                        .addString("inputDigest", digest, false)
                        .addLong("total", (long) input.total, false)
                        .addString("permission", type.importPermission(), false)
                        .toJobParameters();
        try {
            String result =
                    submit(username, type.importPermission(), job, params, () -> input.clear());
            pending.remove(token);
            return result;
        } catch (RuntimeException failure) {
            pending.remove(token);
            input.clear();
            throw failure;
        }
    }

    public synchronized String export(
            String username,
            String resource,
            Map<String, String> filters,
            List<String> columns,
            String command) {
        canonical(command);
        var type = registry.require(resource);
        long actor = access.require(username, type.exportPermission());
        ready();
        type.validateFilters(filters);
        if (columns.isEmpty()
                || columns.size() > type.exportColumns().size()
                || new HashSet<>(columns).size() != columns.size()
                || !type.exportColumns().containsAll(columns))
            throw new IllegalArgumentException("EXPORT_COLUMNS_INVALID");
        String exportDigest;
        try {
            exportDigest =
                    HexFormat.of()
                            .formatHex(
                                    MessageDigest.getInstance("SHA-256")
                                            .digest(
                                                    new ObjectMapper()
                                                            .writeValueAsBytes(
                                                                    List.of(
                                                                            new TreeMap<>(filters),
                                                                            columns))));
        } catch (Exception invalid) {
            throw new IllegalArgumentException("EXPORT_INVALID");
        }
        var previous = findCommand(actor, resource, "EXPORT", command);
        if (previous != null) {
            if (!Objects.equals(
                    explorer.getJobExecution(Long.parseLong(previous))
                            .getJobParameters()
                            .getString("inputDigest"),
                    exportDigest))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "COMMAND_PAYLOAD_CHANGED");
            return previous;
        }
        var output = new StringBuilder(String.join(",", columns)).append("\r\n");
        var step =
                new StepBuilder(resource + ".export", repository)
                        .tasklet(
                                (contribution, context) -> {
                                    if (access.require(username, type.exportPermission()) != actor)
                                        throw new IllegalStateException(
                                                "WORKER_PERMISSION_REVOKED");
                                    int page =
                                            contribution
                                                    .getStepExecution()
                                                    .getExecutionContext()
                                                    .getInt("page", 0);
                                    var rows =
                                            type.exportForActor(
                                                    new BatchResource.Actor(actor, username),
                                                    filters,
                                                    page,
                                                    100);
                                    for (var row : rows) {
                                        output.append(
                                                        String.join(
                                                                ",",
                                                                columns.stream()
                                                                        .map(
                                                                                c ->
                                                                                        BatchCsv
                                                                                                .cell(
                                                                                                        row
                                                                                                                .get(
                                                                                                                        c)))
                                                                        .toList()))
                                                .append("\r\n");
                                    }
                                    for (int i = 0; i < rows.size(); i++)
                                        contribution.incrementReadCount();
                                    contribution.incrementWriteCount(rows.size());
                                    if (output.length() > BatchCsv.MAX_BYTES || page >= 100)
                                        throw new IllegalStateException("EXPORT_LIMIT_REACHED");
                                    contribution
                                            .getStepExecution()
                                            .getExecutionContext()
                                            .putInt("page", page + 1);
                                    if (rows.size() == 100) return RepeatStatus.CONTINUABLE;
                                    jdbc.update(
                                            "INSERT INTO sporthub_batch_artifacts(execution_id,actor_user_id,resource_id,payload,expires_at) VALUES(?,?,?,?,?)",
                                            contribution.getStepExecution().getJobExecutionId(),
                                            actor,
                                            resource,
                                            exportBytes(output),
                                            java.sql.Timestamp.from(
                                                    Instant.now().plusSeconds(86400)));
                                    return RepeatStatus.FINISHED;
                                },
                                manager)
                        .build();
        return submit(
                username,
                type.exportPermission(),
                new JobBuilder(resource + ".export", repository)
                        .preventRestart()
                        .start(step)
                        .build(),
                params(actor, resource, "EXPORT", command)
                        .addString("inputDigest", exportDigest, false)
                        .addString("permission", type.exportPermission(), false)
                        .toJobParameters(),
                () -> {});
    }

    private org.springframework.transaction.interceptor.DefaultTransactionAttribute
            readCommitted() {
        var value = new org.springframework.transaction.interceptor.DefaultTransactionAttribute();
        value.setIsolationLevel(
                org.springframework.transaction.TransactionDefinition.ISOLATION_READ_COMMITTED);
        return value;
    }

    private String reportCode(List<String> issues) {
        return issues != null
                        && !issues.isEmpty()
                        && issues.getFirst() != null
                        && issues.getFirst().matches("[A-Z_]{1,80}")
                ? issues.getFirst()
                : "VALIDATION_REJECTED";
    }

    private byte[] exportBytes(StringBuilder output) {
        byte[] bytes = output.toString().getBytes(StandardCharsets.UTF_8);
        if (bytes.length > BatchCsv.MAX_BYTES) throw new IllegalStateException("EXPORT_SIZE_LIMIT");
        return bytes;
    }

    private JobParametersBuilder params(
            long actor, String resource, String operation, String command) {
        return new JobParametersBuilder()
                .addLong("actor", actor)
                .addString("resource", resource)
                .addString("operation", operation)
                .addString("command", command);
    }

    private String findCommand(long actor, String resource, String operation, String command) {
        var names =
                repository.getLastJobExecution(
                        resource + "." + operation.toLowerCase(Locale.ROOT),
                        params(actor, resource, operation, command)
                                .addString(
                                        "permission",
                                        operation.equals("IMPORT")
                                                ? registry.require(resource).importPermission()
                                                : registry.require(resource).exportPermission(),
                                        false)
                                .toJobParameters());
        return names == null ? null : names.getId().toString();
    }

    private String submit(
            String username, String permission, Job job, JobParameters params, Runnable release) {
        JobExecution execution;
        try {
            execution = repository.createJobExecution(job.getName(), params);
        } catch (Exception conflict) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "BATCH_COMMAND_EXISTS");
        }
        active.add(execution.getId());
        try {
            executor.execute(
                    () -> {
                        try {
                            try {
                                if (access.require(username, permission) != params.getLong("actor"))
                                    throw new SecurityException("ACTOR_CHANGED");
                            } catch (RuntimeException denied) {
                                execution.setStatus(BatchStatus.FAILED);
                                execution.setExitStatus(
                                        new ExitStatus("FAILED", "WORKER_PERMISSION_REVOKED"));
                                execution.setEndTime(java.time.LocalDateTime.now());
                                repository.update(execution);
                                return;
                            }
                            job.execute(execution);
                        } catch (Throwable failure) {
                            execution.setStatus(BatchStatus.UNKNOWN);
                            execution.setExitStatus(
                                    new ExitStatus("UNKNOWN", "BATCH_OUTCOME_UNRESOLVED"));
                            execution.setEndTime(java.time.LocalDateTime.now());
                            try {
                                repository.update(execution);
                            } catch (RuntimeException uncertain) {
                            }
                        } finally {
                            active.remove(execution.getId());
                            release.run();
                        }
                    });
        } catch (RuntimeException full) {
            active.remove(execution.getId());
            release.run();
            execution.setStatus(BatchStatus.FAILED);
            execution.setExitStatus(new ExitStatus("FAILED", "EXECUTOR_CAPACITY"));
            execution.setEndTime(java.time.LocalDateTime.now());
            repository.update(execution);
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE, "BATCH_EXECUTOR_FULL");
        }
        return execution.getId().toString();
    }

    public List<Map<String, Object>> history(String username, String resource, int page) {
        var type = registry.require(resource);
        long actor = access.require(username, type.exportPermission());
        ready();
        if (page < 0 || page > 10000) throw new IllegalArgumentException("PAGE_INVALID");
        var ids =
                jdbc.queryForList(
                        "SELECT DISTINCT e.JOB_EXECUTION_ID FROM BATCH_JOB_EXECUTION e JOIN BATCH_JOB_EXECUTION_PARAMS p ON p.JOB_EXECUTION_ID=e.JOB_EXECUTION_ID JOIN BATCH_JOB_EXECUTION_PARAMS r ON r.JOB_EXECUTION_ID=e.JOB_EXECUTION_ID WHERE p.PARAMETER_NAME='actor' AND p.PARAMETER_VALUE=? AND r.PARAMETER_NAME='resource' AND r.PARAMETER_VALUE=? ORDER BY e.JOB_EXECUTION_ID DESC LIMIT 20 OFFSET ?",
                        Long.toString(actor),
                        resource,
                        page * 20);
        return ids.stream()
                .map(r -> detail(username, ((Number) r.get("JOB_EXECUTION_ID")).longValue()))
                .toList();
    }

    public Map<String, Object> detail(String username, long id) {
        ready();
        var execution = explorer.getJobExecution(id);
        if (execution == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var p = execution.getJobParameters();
        var type = registry.require(p.getString("resource"));
        long actor = access.require(username, p.getString("permission"));
        if (!Objects.equals(p.getLong("actor"), actor))
            throw new SecurityException("BATCH_ARTIFACT_FORBIDDEN");
        var result = new LinkedHashMap<String, Object>();
        result.put("id", Long.toString(id));
        result.put("resource", type.id());
        result.put("operation", p.getString("operation"));
        result.put("commandId", p.getString("command"));
        result.put("status", execution.getStatus().name());
        result.put("createdAt", execution.getCreateTime());
        result.put(
                "processed",
                execution.getStepExecutions().stream()
                        .mapToLong(StepExecution::getReadCount)
                        .sum());
        result.put(
                "success",
                execution.getStepExecutions().stream()
                        .mapToLong(StepExecution::getWriteCount)
                        .sum());
        var committed = reports.counts(id);
        if ("IMPORT".equals(p.getString("operation"))) {
            result.put("success", committed.getOrDefault("SUCCESS", 0L));
            result.put(
                    "processed",
                    committed.getOrDefault("SUCCESS", 0L) + committed.getOrDefault("REJECTED", 0L));
            result.put("rejected", committed.getOrDefault("REJECTED", 0L));
            result.put("total", p.getLong("total", 0L));
        }
        result.put("restartable", false);
        result.put(
                "reconciliationRequired",
                execution.getStatus() == BatchStatus.UNKNOWN
                        || execution.getStepExecutions().stream()
                                .anyMatch(step -> step.getStatus() == BatchStatus.UNKNOWN)
                        || committed.getOrDefault("UNRESOLVED", 0L) > 0
                        || execution.getStatus().isRunning() && !active.contains(id));
        result.put("rows", reports.rows(id));
        result.put(
                "errors",
                execution.getStatus() == BatchStatus.FAILED
                        ? List.of("JOB_FAILED_REVIEW_COMMITTED_COUNTS_NO_AUTO_RETRY")
                        : List.of());
        return result;
    }

    public byte[] download(String username, long id) {
        var detail = detail(username, id);
        if (!"COMPLETED".equals(detail.get("status")))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "OUTPUT_NOT_READY");
        var rows =
                jdbc.queryForList(
                        "SELECT payload FROM sporthub_batch_artifacts WHERE execution_id=? AND actor_user_id=? AND resource_id=? AND expires_at>?",
                        id,
                        explorer.getJobExecution(id).getJobParameters().getLong("actor"),
                        detail.get("resource"),
                        java.sql.Timestamp.from(Instant.now()));
        if (rows.size() != 1) throw new ResponseStatusException(HttpStatus.GONE, "OUTPUT_EXPIRED");
        return (byte[]) rows.getFirst().get("payload");
    }

    private static void canonical(String id) {
        if (id == null
                || !id.matches(
                        "[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}"))
            throw new IllegalArgumentException("UUIDV4_REQUIRED");
    }
}
