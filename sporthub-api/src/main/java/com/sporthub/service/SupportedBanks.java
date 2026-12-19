package com.sporthub.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;

public final class SupportedBanks {
    private static final Set<String> BINS = load();

    private SupportedBanks() {}

    public static boolean contains(Object bin) {
        return bin != null && BINS.contains(bin.toString());
    }

    private static Set<String> load() {
        try (var input = SupportedBanks.class.getResourceAsStream("/vietqr-banks.json")) {
            if (input == null) throw new IllegalStateException("BANK_CATALOG_REQUIRED");
            var banks = new ObjectMapper().readTree(input);
            var bins = new HashSet<String>();
            for (var bank : banks) {
                String bin = bank.path("bin").asText();
                if (!bin.matches("[0-9]{6}") || !bins.add(bin))
                    throw new IllegalStateException("BANK_CATALOG_INVALID");
            }
            if (bins.isEmpty()) throw new IllegalStateException("BANK_CATALOG_EMPTY");
            return Set.copyOf(bins);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("BANK_CATALOG_UNREADABLE", e);
        }
    }
}
