package com.billhub.transaction.dto;

import com.fasterxml.jackson.annotation.JsonSetter;

/**
 * PATCH /api/transactions/{id} 请求体：每个字段都要区分「没传」和「传了 null」，
 * 因此不用 record，而是用 setter 记录字段是否出现。
 * - categoryId 出现（含 null）：设置分类并锁定（categoryLocked=true）
 * - categoryLocked=false：解锁并按当前规则重算分类
 * - kind 出现：设置 kind 并锁定（kindLocked=true），清空自动挂接的转账组/退款关联
 * - kindLocked=false：解锁 kind 并重新对账
 * - note：直接更新
 */
public class TransactionPatchRequest {

    private Long categoryId;
    private boolean categoryIdPresent;
    private String note;
    private boolean notePresent;
    private String kind;
    private boolean kindPresent;
    private Boolean categoryLocked;
    private boolean categoryLockedPresent;
    private Boolean kindLocked;
    private boolean kindLockedPresent;

    @JsonSetter("categoryId")
    public void setCategoryId(Long categoryId) {
        this.categoryId = categoryId;
        this.categoryIdPresent = true;
    }

    @JsonSetter("note")
    public void setNote(String note) {
        this.note = note;
        this.notePresent = true;
    }

    @JsonSetter("kind")
    public void setKind(String kind) {
        this.kind = kind;
        this.kindPresent = true;
    }

    @JsonSetter("categoryLocked")
    public void setCategoryLocked(Boolean categoryLocked) {
        this.categoryLocked = categoryLocked;
        this.categoryLockedPresent = true;
    }

    @JsonSetter("kindLocked")
    public void setKindLocked(Boolean kindLocked) {
        this.kindLocked = kindLocked;
        this.kindLockedPresent = true;
    }

    public Long categoryId() {
        return categoryId;
    }

    public boolean hasCategoryId() {
        return categoryIdPresent;
    }

    public String note() {
        return note;
    }

    public boolean hasNote() {
        return notePresent;
    }

    public String kind() {
        return kind;
    }

    public boolean hasKind() {
        return kindPresent;
    }

    public Boolean categoryLocked() {
        return categoryLocked;
    }

    public boolean hasCategoryLocked() {
        return categoryLockedPresent;
    }

    public Boolean kindLocked() {
        return kindLocked;
    }

    public boolean hasKindLocked() {
        return kindLockedPresent;
    }
}
