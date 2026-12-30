package com.billhub.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

@Entity
@Table(name = "transactions")
public class Transaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id")
    private Long userId;

    @Column(name = "batch_id", nullable = false)
    private Long batchId;

    @Column(name = "account_id", nullable = false)
    private Long accountId;

    @Column(name = "external_id", length = 64)
    private String externalId;

    @Column(name = "occurred_at", nullable = false)
    private LocalDateTime occurredAt;

    /** expense / income / neutral */
    @Column(name = "direction", nullable = false, length = 8)
    private String direction;

    /** 始终为正数（分） */
    @Column(name = "amount_cents", nullable = false)
    private int amountCents;

    @Column(name = "merchant", nullable = false, length = 128)
    private String merchant;

    @Column(name = "product", nullable = false, length = 255)
    private String product;

    @Column(name = "pay_method", nullable = false, length = 64)
    private String payMethod;

    @Column(name = "status_raw", nullable = false, length = 64)
    private String statusRaw;

    @Column(name = "note", nullable = false, length = 1000)
    private String note;

    @Column(name = "category_id")
    private Long categoryId;

    /** 用户手动设定分类后锁定，规则重算时不再覆盖 */
    @Column(name = "category_locked", nullable = false)
    private boolean categoryLocked;

    /** normal / transfer / refund / repay / neutral */
    @Column(name = "kind", nullable = false, length = 16)
    private String kind;

    @Column(name = "transfer_group_id", length = 36)
    private String transferGroupId;

    /** 退款入账所冲抵的原支出交易 id（全额退款标记的原支出本身为 null） */
    @Column(name = "related_tx_id")
    private Long relatedTxId;

    /** kind 被用户手动指定，对账重算时不再覆盖 */
    @Column(name = "kind_locked", nullable = false)
    private boolean kindLocked;

    @Column(name = "dedupe_hash", nullable = false, length = 40, unique = true)
    private String dedupeHash;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    public Long getId() {
        return id;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public Long getBatchId() {
        return batchId;
    }

    public void setBatchId(Long batchId) {
        this.batchId = batchId;
    }

    public Long getAccountId() {
        return accountId;
    }

    public void setAccountId(Long accountId) {
        this.accountId = accountId;
    }

    public String getExternalId() {
        return externalId;
    }

    public void setExternalId(String externalId) {
        this.externalId = externalId;
    }

    public LocalDateTime getOccurredAt() {
        return occurredAt;
    }

    public void setOccurredAt(LocalDateTime occurredAt) {
        this.occurredAt = occurredAt;
    }

    public String getDirection() {
        return direction;
    }

    public void setDirection(String direction) {
        this.direction = direction;
    }

    public int getAmountCents() {
        return amountCents;
    }

    public void setAmountCents(int amountCents) {
        this.amountCents = amountCents;
    }

    public String getMerchant() {
        return merchant;
    }

    public void setMerchant(String merchant) {
        this.merchant = merchant;
    }

    public String getProduct() {
        return product;
    }

    public void setProduct(String product) {
        this.product = product;
    }

    public String getPayMethod() {
        return payMethod;
    }

    public void setPayMethod(String payMethod) {
        this.payMethod = payMethod;
    }

    public String getStatusRaw() {
        return statusRaw;
    }

    public void setStatusRaw(String statusRaw) {
        this.statusRaw = statusRaw;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public Long getCategoryId() {
        return categoryId;
    }

    public void setCategoryId(Long categoryId) {
        this.categoryId = categoryId;
    }

    public boolean isCategoryLocked() {
        return categoryLocked;
    }

    public void setCategoryLocked(boolean categoryLocked) {
        this.categoryLocked = categoryLocked;
    }

    public String getKind() {
        return kind;
    }

    public void setKind(String kind) {
        this.kind = kind;
    }

    public String getTransferGroupId() {
        return transferGroupId;
    }

    public void setTransferGroupId(String transferGroupId) {
        this.transferGroupId = transferGroupId;
    }

    public Long getRelatedTxId() {
        return relatedTxId;
    }

    public void setRelatedTxId(Long relatedTxId) {
        this.relatedTxId = relatedTxId;
    }

    public boolean isKindLocked() {
        return kindLocked;
    }

    public void setKindLocked(boolean kindLocked) {
        this.kindLocked = kindLocked;
    }

    public String getDedupeHash() {
        return dedupeHash;
    }

    public void setDedupeHash(String dedupeHash) {
        this.dedupeHash = dedupeHash;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
