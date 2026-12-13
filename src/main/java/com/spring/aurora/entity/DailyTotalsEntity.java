package com.spring.aurora.entity;

import java.math.BigDecimal;
import java.sql.Date;

public class DailyTotalsEntity {

	private Date date;
	private BigDecimal totalCash;
	private BigDecimal totalAr;
	private BigDecimal totalExpenses;
	private BigDecimal totalPayments;
	private int totalDeliveredRound;
	private int totalDeliveredSlim;
	private int totalDeliveredContainers;
	
	public Date getDate() {
		return date;
	}
	public void setDate(Date date) {
		this.date = date;
	}
	public BigDecimal getTotalCash() {
		return totalCash;
	}
	public void setTotalCash(BigDecimal totalCash) {
		this.totalCash = totalCash;
	}
	public BigDecimal getTotalAr() {
		return totalAr;
	}
	public void setTotalAr(BigDecimal totalAr) {
		this.totalAr = totalAr;
	}
	public BigDecimal getTotalExpenses() {
		return totalExpenses;
	}
	public void setTotalExpenses(BigDecimal totalExpenses) {
		this.totalExpenses = totalExpenses;
	}
	public BigDecimal getTotalPayments() {
		return totalPayments;
	}
	public void setTotalPayments(BigDecimal totalPayments) {
		this.totalPayments = totalPayments;
	}
	public int getTotalDeliveredRound() {
		return totalDeliveredRound;
	}
	public void setTotalDeliveredRound(int totalDeliveredRound) {
		this.totalDeliveredRound = totalDeliveredRound;
	}
	public int getTotalDeliveredSlim() {
		return totalDeliveredSlim;
	}
	public void setTotalDeliveredSlim(int totalDeliveredSlim) {
		this.totalDeliveredSlim = totalDeliveredSlim;
	}
	public int getTotalDeliveredContainers() {
		return totalDeliveredContainers;
	}
	public void setTotalDeliveredContainers(int totalDeliveredContainers) {
		this.totalDeliveredContainers = totalDeliveredContainers;
	}
	
}
