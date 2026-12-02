package com.workshop.loanservice.validation;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Assigns one unique report key per row: the trimmed primary key when it is usable,
 * otherwise {@code row:<n>} (1-based position in the loaded table) when the key is
 * blank or shared by several rows after trimming.
 */
public final class RecordKeys {

    private final List<String> keys;
    private final Map<String, List<Integer>> duplicates;

    private RecordKeys(List<String> keys, Map<String, List<Integer>> duplicates) {
        this.keys = keys;
        this.duplicates = duplicates;
    }

    public static <T> RecordKeys assign(List<T> records, Function<T, String> idGetter) {
        Map<String, List<Integer>> rowsById = new LinkedHashMap<>();
        for (int i = 0; i < records.size(); i++) {
            String id = FieldChecks.trimToNull(idGetter.apply(records.get(i)));
            if (id != null) {
                rowsById.computeIfAbsent(id, k -> new ArrayList<>()).add(i + 1);
            }
        }
        Map<String, List<Integer>> duplicates = new HashMap<>();
        rowsById.forEach((id, rows) -> {
            if (rows.size() > 1) {
                duplicates.put(id, rows);
            }
        });
        List<String> keys = new ArrayList<>(records.size());
        for (int i = 0; i < records.size(); i++) {
            String id = FieldChecks.trimToNull(idGetter.apply(records.get(i)));
            keys.add(id == null || duplicates.containsKey(id) ? rowKey(i + 1) : id);
        }
        return new RecordKeys(keys, duplicates);
    }

    public static String rowKey(int rowNumber) {
        return "row:" + rowNumber;
    }

    public List<String> keys() {
        return keys;
    }

    public String keyAt(int index) {
        return keys.get(index);
    }

    /** Rows (1-based) sharing the given trimmed id, or an empty list when it is unique. */
    public List<Integer> duplicateRows(String rawId) {
        String id = FieldChecks.trimToNull(rawId);
        return id == null ? List.of() : duplicates.getOrDefault(id, List.of());
    }
}
