package com.billhub.billimport;

import com.billhub.auth.CurrentUser;
import com.billhub.billimport.dto.ImportBatchDto;
import com.billhub.billimport.dto.ImportPreviewResponse;
import com.billhub.billimport.dto.ImportResultResponse;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/imports")
public class ImportController {

    private final ImportService importService;

    public ImportController(ImportService importService) {
        this.importService = importService;
    }

    @PostMapping(value = "/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ImportPreviewResponse preview(@RequestPart("file") MultipartFile file,
                                         @RequestParam(name = "accountId", required = false) Long accountId) {
        return importService.preview(CurrentUser.id(), file, accountId);
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public ImportResultResponse commit(@RequestPart("file") MultipartFile file,
                                       @RequestParam(name = "accountId", required = false) Long accountId,
                                       @RequestParam(name = "force", defaultValue = "false") boolean force) {
        return importService.commit(CurrentUser.id(), file, accountId, force);
    }

    @GetMapping
    public List<ImportBatchDto> list(@RequestParam(name = "limit", defaultValue = "50") int limit) {
        return importService.listBatches(CurrentUser.id(), limit);
    }
}
