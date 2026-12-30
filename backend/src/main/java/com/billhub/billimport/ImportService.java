package com.billhub.billimport;

import com.billhub.billimport.dto.ImportBatchDto;
import com.billhub.billimport.dto.ImportPreviewResponse;
import com.billhub.billimport.dto.ImportResultResponse;
import com.billhub.billimport.dto.PreviewRowDto;
import com.billhub.billimport.dto.RowErrorDto;
import com.billhub.category.ClassificationService;
import com.billhub.category.CompiledRules;
import com.billhub.common.ApiException;
import com.billhub.domain.Account;
import com.billhub.domain.ImportBatch;
import com.billhub.domain.Transaction;
import com.billhub.reconcile.ReconciliationService;
import com.billhub.repository.AccountRepository;
import com.billhub.repository.ImportBatchRepository;
import com.billhub.repository.TransactionRepository;
import com.billhub.subscription.SubscriptionService;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class ImportService {

    private static final int SAMPLE_SIZE = 5;
    private static final int MAX_ERRORS_RETURNED = 20;
    private static final int HASH_CHUNK = 500;
    private static final DateTimeFormatter DISPLAY_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter HASH_TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final AccountRepository accountRepository;
    private final ImportBatchRepository batchRepository;
    private final TransactionRepository transactionRepository;
    private final BillParser parser;
    private final ClassificationService classificationService;
    private final ReconciliationService reconciliationService;
    private final SubscriptionService subscriptionService;

    public ImportService(AccountRepository accountRepository,
                         ImportBatchRepository batchRepository,
                         TransactionRepository transactionRepository,
                         BillParser parser,
                         ClassificationService classificationService,
                         ReconciliationService reconciliationService,
                         SubscriptionService subscriptionService) {
        this.accountRepository = accountRepository;
        this.batchRepository = batchRepository;
        this.transactionRepository = transactionRepository;
        this.parser = parser;
        this.classificationService = classificationService;
        this.reconciliationService = reconciliationService;
        this.subscriptionService = subscriptionService;
    }

    /**
     * 解析预览（不落库，只针对当前用户）：识别来源、统计可入/重复/异常行数、给出样例。
     */
    @Transactional(readOnly = true)
    public ImportPreviewResponse preview(long userId, MultipartFile file, Long accountId) {
        byte[] data = readUpload(file);
        ParseResult parsed = parser.parse(data);
        String fileHash = sha256Hex(data);
        boolean alreadyImported = batchRepository.findFirstByUserIdAndFileHashOrderByIdAsc(userId, fileHash).isPresent();

        long hashAccountId;
        if (accountId != null) {
            hashAccountId = accountRepository.findByIdAndUserId(accountId, userId)
                    .orElseThrow(() -> new ApiException(404, "ACCOUNT_NOT_FOUND", "账户 " + accountId + " 不存在"))
                    .getId();
        } else {
            hashAccountId = accountRepository.findByUserIdAndName(userId, parsed.format().accountName())
                    .map(Account::getId)
                    .orElse(0L);
        }

        Split split = splitNewAndDuplicate(hashAccountId, parsed.rows());
        List<RowErrorDto> errors = parsed.errors().stream()
                .limit(MAX_ERRORS_RETURNED)
                .map(e -> new RowErrorDto(e.lineNo(), e.message(), e.raw()))
                .toList();
        CompiledRules rules = classificationService.loadCompiled(userId);
        List<PreviewRowDto> sample = parsed.rows().stream()
                .limit(SAMPLE_SIZE)
                .map(row -> toPreviewRow(row, rules))
                .toList();

        return new ImportPreviewResponse(
                parsed.format().code(),
                safeFileName(file.getOriginalFilename()),
                fileHash,
                alreadyImported,
                parsed.totalRows(),
                split.newRows().size(),
                split.duplicates(),
                parsed.errors().size(),
                minTime(parsed.rows()),
                maxTime(parsed.rows()),
                errors,
                sample);
    }

    /**
     * 正式入库（当前用户）：同一文件（按内容哈希）默认只允许导入一次，force=true 可重跑（重复交易会被去重）。
     */
    @Transactional
    public ImportResultResponse commit(long userId, MultipartFile file, Long accountId, boolean force) {
        byte[] data = readUpload(file);
        ParseResult parsed = parser.parse(data);
        if (parsed.totalRows() == 0) {
            throw new ApiException(422, "EMPTY_BILL", "账单里没有可导入的交易记录");
        }
        String fileHash = sha256Hex(data);
        ImportBatch previous = batchRepository.findFirstByUserIdAndFileHashOrderByIdAsc(userId, fileHash).orElse(null);
        if (previous != null && !force) {
            throw new ApiException(409, "ALREADY_IMPORTED",
                    "该文件已于 " + previous.getCreatedAt().format(DISPLAY_FMT) + " 导入过（批次 #"
                            + previous.getId() + "），如需重跑请加 force=true");
        }

        Account account = resolveOrCreateAccount(userId, parsed.format(), accountId);
        Split split = splitNewAndDuplicate(account.getId(), parsed.rows());
        CompiledRules rules = classificationService.loadCompiled(userId);
        LocalDateTime now = LocalDateTime.now();

        ImportBatch batch = new ImportBatch();
        batch.setUserId(userId);
        batch.setAccountId(account.getId());
        batch.setSource(parsed.format().code());
        batch.setFileName(safeFileName(file.getOriginalFilename()));
        batch.setFileHash(fileHash);
        batch.setPeriodStart(minTime(parsed.rows()));
        batch.setPeriodEnd(maxTime(parsed.rows()));
        batch.setTotalRows(parsed.totalRows());
        batch.setInsertedRows(split.newRows().size());
        batch.setDuplicateRows(split.duplicates());
        batch.setErrorRows(parsed.errors().size());
        batch.setCreatedAt(now);
        batchRepository.saveAndFlush(batch);

        List<Transaction> toSave = new ArrayList<>(split.newRows().size());
        int categorizedRows = 0;
        for (HashedRow hashed : split.newRows()) {
            ParsedRow row = hashed.row();
            Transaction tx = new Transaction();
            tx.setUserId(userId);
            tx.setBatchId(batch.getId());
            tx.setAccountId(account.getId());
            tx.setExternalId(cut(row.externalId(), 64));
            tx.setOccurredAt(row.occurredAt());
            tx.setDirection(row.direction());
            tx.setAmountCents(Math.toIntExact(row.amountCents()));
            tx.setMerchant(cut(row.merchant(), 128));
            tx.setProduct(cut(row.product(), 255));
            tx.setPayMethod(cut(row.payMethod(), 64));
            tx.setStatusRaw(cut(row.statusRaw(), 64));
            tx.setNote(cut(row.note(), 1000));
            Long categoryId = rules.match(row.direction(), row.merchant(), row.product(), row.note(), row.statusRaw());
            tx.setCategoryId(categoryId);
            tx.setCategoryLocked(false);
            if (categoryId != null) {
                categorizedRows++;
            }
            tx.setKind("neutral".equals(row.direction()) ? "neutral" : "normal");
            tx.setTransferGroupId(null);
            tx.setDedupeHash(hashed.hash());
            tx.setCreatedAt(now);
            toSave.add(tx);
        }
        try {
            transactionRepository.saveAll(toSave);
            transactionRepository.flush();
        } catch (DataIntegrityViolationException ex) {
            throw new ApiException(409, "WRITE_CONFLICT", "写入时发现重复或冲突的交易，请重试导入");
        }

        // 入库后做一次 W2.5 口径对账：全额退款 / 退款入账挂原支出 / 内部转账配对
        reconciliationService.reconcileAll(userId);
        int transferRows = (int) transactionRepository.countByUserIdAndKind(userId, "transfer");
        int refundRows = (int) transactionRepository.countByUserIdAndKind(userId, "refund");

        // W3b：按最新交易重新识别周期扣款（候选），不覆盖用户已确认/忽略的状态
        subscriptionService.detect(userId);

        return new ImportResultResponse(
                batch.getId(),
                account.getId(),
                batch.getSource(),
                batch.getTotalRows(),
                batch.getInsertedRows(),
                batch.getDuplicateRows(),
                batch.getErrorRows(),
                categorizedRows,
                transferRows,
                refundRows);
    }

    @Transactional(readOnly = true)
    public List<ImportBatchDto> listBatches(long userId, int limit) {
        int safeLimit = Math.min(Math.max(limit, 1), 200);
        return batchRepository.findAllByUserIdOrderByIdDesc(userId, PageRequest.of(0, safeLimit)).stream()
                .map(b -> new ImportBatchDto(
                        b.getId(), b.getAccountId(), b.getSource(), b.getFileName(),
                        b.getTotalRows(), b.getInsertedRows(), b.getDuplicateRows(), b.getErrorRows(),
                        b.getPeriodStart(), b.getPeriodEnd(), b.getCreatedAt()))
                .toList();
    }

    private byte[] readUpload(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ApiException(422, "EMPTY_FILE", "上传的文件为空");
        }
        byte[] data;
        try {
            data = file.getBytes();
        } catch (IOException ex) {
            throw new ApiException(500, "READ_FAILED", "读取上传文件失败");
        }
        if (data.length > BillParser.MAX_FILE_BYTES) {
            throw new ApiException(413, "FILE_TOO_LARGE", "文件超过 20MB 限制");
        }
        return data;
    }

    private Account resolveOrCreateAccount(long userId, BillFormat format, Long accountId) {
        if (accountId != null) {
            return accountRepository.findByIdAndUserId(accountId, userId)
                    .orElseThrow(() -> new ApiException(404, "ACCOUNT_NOT_FOUND", "账户 " + accountId + " 不存在"));
        }
        return accountRepository.findByUserIdAndName(userId, format.accountName()).orElseGet(() -> {
            Account account = new Account();
            account.setUserId(userId);
            account.setName(format.accountName());
            account.setType(format.accountType());
            account.setArchived(false);
            account.setCreatedAt(LocalDateTime.now());
            return accountRepository.saveAndFlush(account);
        });
    }

    private Split splitNewAndDuplicate(long accountId, List<ParsedRow> rows) {
        List<HashedRow> hashed = new ArrayList<>(rows.size());
        for (ParsedRow row : rows) {
            hashed.add(new HashedRow(row, dedupeHash(accountId, row)));
        }
        Set<String> existing = new HashSet<>();
        for (int i = 0; i < hashed.size(); i += HASH_CHUNK) {
            List<String> chunk = hashed.subList(i, Math.min(i + HASH_CHUNK, hashed.size())).stream()
                    .map(HashedRow::hash)
                    .toList();
            existing.addAll(transactionRepository.findHashesIn(chunk));
        }
        Set<String> seen = new HashSet<>();
        List<HashedRow> fresh = new ArrayList<>();
        int duplicates = 0;
        for (HashedRow h : hashed) {
            if (existing.contains(h.hash()) || !seen.add(h.hash())) {
                duplicates++;
                continue;
            }
            fresh.add(h);
        }
        return new Split(fresh, duplicates);
    }

    static String dedupeHash(long accountId, ParsedRow row) {
        String raw = accountId + "|" + row.occurredAt().format(HASH_TS_FMT) + "|" + row.amountCents() + "|"
                + row.direction() + "|" + row.merchant() + "|" + (row.externalId() == null ? "" : row.externalId());
        return hex("SHA-1", raw.getBytes(StandardCharsets.UTF_8));
    }

    static String sha256Hex(byte[] data) {
        return hex("SHA-256", data);
    }

    private static String hex(String algorithm, byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance(algorithm);
            return HexFormat.of().formatHex(md.digest(data));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    static String safeFileName(String original) {
        if (original == null || original.isBlank()) {
            return "upload.csv";
        }
        String normalized = original.replace('\\', '/');
        int slash = normalized.lastIndexOf('/');
        String name = slash >= 0 ? normalized.substring(slash + 1) : normalized;
        name = name.replaceAll("[\\p{Cntrl}]", "").strip();
        return name.isEmpty() ? "upload.csv" : cut(name, 255);
    }

    static String cut(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    private static LocalDateTime minTime(List<ParsedRow> rows) {
        return rows.stream().map(ParsedRow::occurredAt).min(LocalDateTime::compareTo).orElse(null);
    }

    private static LocalDateTime maxTime(List<ParsedRow> rows) {
        return rows.stream().map(ParsedRow::occurredAt).max(LocalDateTime::compareTo).orElse(null);
    }

    private static PreviewRowDto toPreviewRow(ParsedRow r, CompiledRules rules) {
        Long categoryId = rules.match(r.direction(), r.merchant(), r.product(), r.note(), r.statusRaw());
        return new PreviewRowDto(
                r.occurredAt(), r.direction(), r.amountCents(), r.merchant(), r.product(),
                r.payMethod(), r.statusRaw(), r.externalId(), categoryId,
                "neutral".equals(r.direction()) ? "neutral" : "normal");
    }

    private record HashedRow(ParsedRow row, String hash) {
    }

    private record Split(List<HashedRow> newRows, int duplicates) {
    }
}
