package com.billhub.billimport;

import java.util.List;

public record ParseResult(BillFormat format, List<ParsedRow> rows, List<RowError> errors, int totalRows) {

    public ParseResult {
        rows = List.copyOf(rows);
        errors = List.copyOf(errors);
    }
}
