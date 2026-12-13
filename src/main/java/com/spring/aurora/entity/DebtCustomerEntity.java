package com.spring.aurora.entity;

import java.math.BigDecimal;

public class DebtCustomerEntity {
    private String customerName;
    private BigDecimal debtsTotal;
    private BigDecimal paymentsTotal;

    public DebtCustomerEntity(String name, BigDecimal debtsTotal, BigDecimal paymentsTotal) {
        this.customerName = name;
        this.debtsTotal = debtsTotal;
        this.paymentsTotal = paymentsTotal;
    }

    public String getCustomerName() {
        return customerName;
    }

    public void setCustomerName(String customerName) {
        this.customerName = customerName;
    }

    public BigDecimal getDebtsTotal() {
        return debtsTotal;
    }

    public void setDebtsTotal(BigDecimal debtsTotal) {
        this.debtsTotal = debtsTotal;
    }

	public BigDecimal getPaymentsTotal() {
		return paymentsTotal;
	}

	public void setPaymentsTotal(BigDecimal paymentsTotal) {
		this.paymentsTotal = paymentsTotal;
	}
}
