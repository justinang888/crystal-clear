package com.spring.aurora.service;

import java.math.BigDecimal;
import java.sql.Date;
import java.util.List;

import com.spring.aurora.model.Debt;

public interface DebtService {
    Debt insert(Debt debt);
    Debt insert(Debt debt, long linkedOrderId);
    void delete(Debt debt);

    List<Debt> findAllByCustomerId(long customerId);

    List<Debt> findAllByCustomerIdAndDate(long customerId, Date date);

    BigDecimal findDebtsTotalByCustomerId(long customerId);
    BigDecimal findTotalARs();
}
