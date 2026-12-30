package com.billhub.billimport.dto;

import java.time.LocalDateTime;
import java.util.List;

public record ImportPreviewResponse(
        String source,
        String fileName,
        String fileHash,
        boolean alreadyImported,
        int totalRows,
        int newRows,
        int duplicateRows,
        int errorRows,
        LocalDateTime periodStart,
        LocalDateTime periodEnd,
        List<RowErrorDto> errors,
        List<PreviewRowDto> sample) {
}
