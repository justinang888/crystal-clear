package com.spring.aurora.service;

import com.spring.aurora.util.Money;
import java.math.BigDecimal;
import java.sql.Date;
import java.util.ArrayList;
import java.util.List;

import jakarta.transaction.Transactional;

import org.springframework.stereotype.Service;

import com.spring.aurora.dao.PaymentDao;
import com.spring.aurora.model.ArSummary;
import com.spring.aurora.model.ArSummaryRepository;
import com.spring.aurora.model.Payment;

import lombok.AllArgsConstructor;

@Service("paymentService")
@Transactional
@AllArgsConstructor
public class PaymentServiceImpl implements PaymentService {

    private ArSummaryRepository arSummaryRepo;
    private PaymentDao paymentDao;

    @Override
    public Payment insert(Payment payment) {
        ArSummary current = this.arSummaryRepo.findByCustomerId(payment.getCustomerId()).orElseGet(ArSummary::new);
        if (current.getCustomerId() != payment.getCustomerId()) {
            current.setCustomerId(payment.getCustomerId());
        }
        BigDecimal arAmount = current.getArAmount()
                .subtract(Money.orZero(payment.getAmount()).add(Money.orZero(payment.getWithholdingTax())));
        current.setArAmount(arAmount);
        this.arSummaryRepo.save(current);
        return this.paymentDao.save(payment);
    }

    @Override
    public List<Payment> findAllByCustomerId(long customerId) {
        return this.paymentDao.findAllByCustomerId(customerId);
    }

    @Override
    public List<Payment> findAllByCustomerIdAndDate(long customerId, Date date) {
        return this.paymentDao.findAllByCustomerIdAndCreatedAt(customerId, date);
    }

    @Override
    public BigDecimal getPaymentsTotalByCustomerId(long customerId) {
        List<Payment> payments = this.paymentDao.findAllByCustomerId(customerId);
        return Money.sum(payments, p -> Money.orZero(p.getAmount()).add(Money.orZero(p.getWithholdingTax())));
    }

    @Override
    public List<Payment> findAllByDate(Date date) {
        return this.paymentDao.findAllByCreatedAt(date);
    }

    @Override
    public BigDecimal getTotalPayments() {
        List<Payment> payments = new ArrayList<>();
        this.paymentDao.findAll().forEach(payments::add);
        return Money.sum(payments, p -> Money.orZero(p.getAmount()).add(Money.orZero(p.getWithholdingTax())));
    }
}
