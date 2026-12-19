package com.sporthub.batch.shared;

import java.util.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.Authentication;
import org.springframework.http.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.security.access.prepost.PreAuthorize;

@RestController
@RequestMapping("/api/admin/batch")
@PreAuthorize("isAuthenticated()")
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(
        name = "sporthub.batch.enabled",
        havingValue = "true")
public class BatchController {
    private final BatchService service;

    public BatchController(BatchService service) {
        this.service = service;
    }

    @ModelAttribute
    public void noCache(jakarta.servlet.http.HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
    }

    public record Import(
            @jakarta.validation.constraints.NotBlank String previewToken,
            @jakarta.validation.constraints.NotBlank String digest,
            @jakarta.validation.constraints.NotBlank String commandId) {}

    public record Export(
            @jakarta.validation.constraints.NotNull Map<String, String> filters,
            @jakarta.validation.constraints.NotEmpty List<String> columns,
            @jakarta.validation.constraints.NotBlank String commandId) {}

    @GetMapping("/{resource}/configuration")
    public Object configuration(Authentication a, @PathVariable String resource) {
        return service.configuration(a.getName(), resource);
    }

    @GetMapping("/{resource}/template")
    public ResponseEntity<byte[]> template(Authentication a, @PathVariable String resource) {
        return csv(service.template(a.getName(), resource), "template.csv");
    }

    @PostMapping(value = "/{resource}/preview", consumes = "text/csv")
    public Object preview(
            Authentication a,
            @PathVariable String resource,
            jakarta.servlet.http.HttpServletRequest request)
            throws java.io.IOException {
        byte[] bytes = request.getInputStream().readNBytes(BatchCsv.MAX_BYTES + 1);
        if (bytes.length > BatchCsv.MAX_BYTES) throw new IllegalArgumentException("CSV_SIZE_LIMIT");
        return service.preview(a.getName(), resource, bytes);
    }

    @PostMapping("/{resource}/import")
    public Object startImport(
            Authentication a,
            @PathVariable String resource,
            @jakarta.validation.Valid @RequestBody Import request) {
        return Map.of(
                "id",
                service.importRows(
                        a.getName(),
                        resource,
                        request.previewToken(),
                        request.digest(),
                        request.commandId()));
    }

    @PostMapping("/{resource}/export")
    public Object export(
            Authentication a,
            @PathVariable String resource,
            @jakarta.validation.Valid @RequestBody Export request) {
        return Map.of(
                "id",
                service.export(
                        a.getName(),
                        resource,
                        request.filters(),
                        request.columns(),
                        request.commandId()));
    }

    @GetMapping("/jobs")
    public Object jobs(
            Authentication a,
            @RequestParam String resource,
            @RequestParam(defaultValue = "0") int page) {
        return service.history(a.getName(), resource, page);
    }

    @GetMapping("/jobs/{id}")
    public Object job(Authentication a, @PathVariable long id) {
        return service.detail(a.getName(), id);
    }

    @GetMapping("/jobs/{id}/download")
    public ResponseEntity<byte[]> download(Authentication a, @PathVariable long id) {
        return csv(service.download(a.getName(), id), "export.csv");
    }

    @GetMapping("/jobs/{id}/errors")
    public Object errors(Authentication a, @PathVariable long id) {
        var detail = service.detail(a.getName(), id);
        return Map.of("errors", detail.get("errors"), "rows", detail.get("rows"));
    }

    private ResponseEntity<byte[]> csv(byte[] bytes, String filename) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + filename + "\"")
                .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .body(BatchCsv.forExcel(bytes));
    }

    @ExceptionHandler(SecurityException.class)
    public ResponseEntity<?> forbidden() {
        return ResponseEntity.status(403).body(Map.of("code", "BATCH_FORBIDDEN"));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<?> invalid() {
        return ResponseEntity.badRequest().body(Map.of("code", "BATCH_INPUT_INVALID"));
    }

    @ExceptionHandler({
        org.springframework.web.bind.MethodArgumentNotValidException.class,
        org.springframework.http.converter.HttpMessageNotReadableException.class,
        jakarta.validation.ConstraintViolationException.class
    })
    public ResponseEntity<?> malformed() {
        return invalid();
    }

    @ExceptionHandler(org.springframework.web.server.ResponseStatusException.class)
    public ResponseEntity<?> status(org.springframework.web.server.ResponseStatusException e) {
        return ResponseEntity.status(e.getStatusCode())
                .body(Map.of("code", "BATCH_REQUEST_REJECTED_OR_UNAVAILABLE"));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<?> failed() {
        return ResponseEntity.status(503)
                .body(Map.of("code", "BATCH_OPERATION_UNAVAILABLE_RECONCILE"));
    }
}
