package com.sporthub.batch.shared;

import java.util.*;
import org.springframework.stereotype.Component;

@Component
public final class BatchRegistry {
    private final Map<String, BatchResource> resources;

    public BatchRegistry(List<BatchResource> items) {
        var registry = new HashMap<String, BatchResource>();
        for (var item : items)
            if (!item.id().matches("[A-Z_]{1,30}") || registry.put(item.id(), item) != null)
                throw new IllegalStateException("DUPLICATE_BATCH_RESOURCE");
        resources = Map.copyOf(registry);
    }

    public BatchResource require(String id) {
        if (id == null) throw new IllegalArgumentException("BATCH_RESOURCE_UNAVAILABLE");
        var result = resources.get(id);
        if (result == null) throw new IllegalArgumentException("BATCH_RESOURCE_UNAVAILABLE");
        return result;
    }
}
