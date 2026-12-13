package com.spring.aurora.model;

import java.math.BigDecimal;
import java.sql.Date;

import jakarta.persistence.Column;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;

import lombok.Data;

//@Entity
@Data
public class CashTransaction {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "transaction_id")
    private long transactionId;
    @Column(name = "transaction_type")
    private String transactionType;
    @Column(name = "customer_id")
    private String customerId;
    @Column(name ="description")
    private String description;
    @Column(name = "other_description")
    private String otherDescription;
    @Column(name = "amount")
    private BigDecimal amount;
    @Column(name = "createdAt")
    private Date createdAt;
}
