package com.billhub.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;

@Entity
@Table(name = "subscriptions")
public class Subscription {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id")
    private Long userId;

    @Column(name = "merchant_key", nullable = false, length = 128)
    private String merchantKey;

    @Column(name = "amount_cents", nullable = false)
    private int amountCents;

    /** monthly / yearly / weekly */
    @Column(name = "cycle", nullable = false, length = 16)
    private String cycle;

    @Column(name = "first_charged_on")
    private LocalDate firstChargedOn;

    @Column(name = "last_charged_on")
    private LocalDate lastChargedOn;

    @Column(name = "next_expected_on")
    private LocalDate nextExpectedOn;

    @Column(name = "charge_count", nullable = false)
    private int chargeCount;

    @Column(name = "confidence", nullable = false)
    private double confidence;

    /** 最近一笔扣款所属分类；分类被删除时置空 */
    @Column(name = "category_id")
    private Long categoryId;

    /** candidate / active / ignored / ended */
    @Column(name = "status", nullable = false, length = 16)
    private String status;

    public Long getId() {
        return id;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public String getMerchantKey() {
        return merchantKey;
    }

    public void setMerchantKey(String merchantKey) {
        this.merchantKey = merchantKey;
    }

    public int getAmountCents() {
        return amountCents;
    }

    public void setAmountCents(int amountCents) {
        this.amountCents = amountCents;
    }

    public String getCycle() {
        return cycle;
    }

    public void setCycle(String cycle) {
        this.cycle = cycle;
    }

    public LocalDate getFirstChargedOn() {
        return firstChargedOn;
    }

    public void setFirstChargedOn(LocalDate firstChargedOn) {
        this.firstChargedOn = firstChargedOn;
    }

    public LocalDate getLastChargedOn() {
        return lastChargedOn;
    }

    public int getChargeCount() {
        return chargeCount;
    }

    public void setChargeCount(int chargeCount) {
        this.chargeCount = chargeCount;
    }

    public Long getCategoryId() {
        return categoryId;
    }

    public void setCategoryId(Long categoryId) {
        this.categoryId = categoryId;
    }

    public void setLastChargedOn(LocalDate lastChargedOn) {
        this.lastChargedOn = lastChargedOn;
    }

    public LocalDate getNextExpectedOn() {
        return nextExpectedOn;
    }

    public void setNextExpectedOn(LocalDate nextExpectedOn) {
        this.nextExpectedOn = nextExpectedOn;
    }

    public double getConfidence() {
        return confidence;
    }

    public void setConfidence(double confidence) {
        this.confidence = confidence;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }
}
