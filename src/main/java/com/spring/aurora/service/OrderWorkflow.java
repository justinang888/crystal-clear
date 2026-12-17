package com.spring.aurora.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.spring.aurora.entity.OrderProductEntity;
import com.spring.aurora.model.Container;
import com.spring.aurora.model.Customer;
import com.spring.aurora.model.Debt;
import com.spring.aurora.model.Order;
import com.spring.aurora.model.OrderProduct;
import com.spring.aurora.util.Money;

/**
 * Creating, editing, delivering and cancelling an order. Each one writes several tables (the order
 * and its lines, the debt and A/R summary, container activity, the customer's container balance)
 * and runs in one transaction: if any write fails, none of them stay.
 */
@Service
@Transactional
public class OrderWorkflow {

    private static final Logger logger = LoggerFactory.getLogger(OrderWorkflow.class);

    /** Container activity statuses that belong to an order: borrowed, bought, returned with the order. */
    private static final List<String> ORDER_CONTAINER_ACTIVITY = List.of("B", "BC", "RO");

    private final OrderService orderService;
    private final OrderProductService orderProductService;
    private final CustomerService customerService;
    private final ContainerService containerService;
    private final DebtService debtService;

    public OrderWorkflow(OrderService orderService, OrderProductService orderProductService,
            CustomerService customerService, ContainerService containerService, DebtService debtService) {
        this.orderService = orderService;
        this.orderProductService = orderProductService;
        this.customerService = customerService;
        this.containerService = containerService;
        this.debtService = debtService;
    }

    /**
     * Saves a new pending order with its lines and adds the containers it borrows, less those
     * returned, to the customer's balance. Debt and container activity wait for delivery.
     */
    public Order create(OrderProductEntity form) {
        Order order = withReturnedCounts(form.getOrder());
        order.setCreatedAt(Timestamp.valueOf(LocalDateTime.now()));
        order.setStatus("Pending");

        Order insertedOrder = this.orderService.insert(order);

        // Update some customer details including container balances
        Customer customer = this.customerService.view(order.getCustomerId());
        customer.setTotalRound(customer.getTotalRound() + insertedOrder.getRoundRefillOnlyCount()
                - Integer.parseInt(insertedOrder.getRoundReturned()));
        customer.setTotalSlim(customer.getTotalSlim() + insertedOrder.getSlimRefillOnlyCount()
                - Integer.parseInt(insertedOrder.getSlimReturned()));
        if (form.getOrderInterval() > 0) {
            customer.setOrderInterval(form.getOrderInterval());
        }
        this.customerService.update(customer);

        List<OrderProduct> lines = form.getOpList();
        if (lines != null) {
            for (OrderProduct op : lines) {
                if (!op.getQuantity().equalsIgnoreCase("") && !op.getQuantity().equalsIgnoreCase("0")) {
                    op.setOrderId(insertedOrder.getOrderId());
                    this.orderProductService.insert(op);
                }
            }
        }
        return insertedOrder;
    }

    /**
     * Replaces an order with the edited one, saved under a new id, and moves its lines, debt and
     * container activity to it. The customer's balance changes by the difference between the two.
     */
    public Order update(OrderProductEntity form) {
        Order order = withReturnedCounts(form.getOrder());
        long oldOrderId = order.getOrderId();

        Order oldOrder = this.orderService.findOrderByOrderId(oldOrderId);
        int roundBorrowedCountInitial = oldOrder.getRoundRefillOnlyCount();
        int slimBorrowedCountInitial = oldOrder.getSlimRefillOnlyCount();
        int roundReturnedInitial = Integer.parseInt(oldOrder.getRoundReturned());
        int slimReturnedInitial = Integer.parseInt(oldOrder.getSlimReturned());

        this.orderService.delete(order);
        // Re-insert as a new row with a new id (Hibernate 7 rejects saving a deleted id).
        order.setOrderId(0);
        Order updatedOrder = this.orderService.insert(order);
        form.setOrder(updatedOrder);

        for (OrderProduct op : form.getOpList()) {
            if (op.getQuantity().equalsIgnoreCase("")) {
                continue;
            }
            op.setOrderId(updatedOrder.getOrderId());
            if (op.getOrderProductId() == 0) {
                if (!op.getQuantity().equalsIgnoreCase("0")) {
                    this.orderProductService.insert(op);
                }
            } else {
                this.orderProductService.remove(op);
                if (!op.getQuantity().equalsIgnoreCase("0")) {
                    op.setOrderProductId(0);
                    this.orderProductService.insert(op);
                }
            }
        }
        // A line still on the old order was blanked (or left out of the form): it isn't part of the
        // edited order, and nothing can reach it once the old order is gone.
        for (OrderProduct stray : this.orderProductService.findAllByOrderId(oldOrderId)) {
            this.orderProductService.remove(stray);
        }

        int slimOutGoingCount = order.getSlimRefillOnlyCount() + order.getSlimFreeCount();
        int roundOutGoingCount = order.getRoundRefillOnlyCount() + order.getRoundFreeCount();
        int slimBuyCount = order.getSlimContainerOnlyCount() + order.getSlimRefillWithContainerCount();
        int roundBuyCount = order.getRoundContainerOnlyCount() + order.getRoundRefillWithContainerCount();

        Timestamp orderCreationDate = order.getCreatedAt();
        this.updateContainerActivity(slimOutGoingCount, roundOutGoingCount, slimBuyCount, roundBuyCount,
                Integer.parseInt(updatedOrder.getSlimReturned()), Integer.parseInt(updatedOrder.getRoundReturned()),
                updatedOrder.getCustomerId(), oldOrderId, updatedOrder.getOrderId(), orderCreationDate);

        this.saveDebt(order.getAmountPaid(), order.getTotalAmount(), order.getCustomerId(), oldOrderId,
                updatedOrder.getOrderId());
        logger.debug("Moved the debt of order {} to order {}", oldOrderId, updatedOrder.getOrderId());

        Customer customer = this.customerService.view(order.getCustomerId());
        customer.setTotalRound(customer.getTotalRound() - roundBorrowedCountInitial + order.getRoundRefillOnlyCount()
                + roundReturnedInitial - Integer.parseInt(order.getRoundReturned()));
        customer.setTotalSlim(customer.getTotalSlim() - slimBorrowedCountInitial + order.getSlimRefillOnlyCount()
                + slimReturnedInitial - Integer.parseInt(order.getSlimReturned()));
        this.customerService.update(customer);

        return updatedOrder;
    }

    /**
     * Records a pending order's debt and container activity and marks it delivered. Only pending
     * orders can be delivered (the order lists disable Deliver for the others): a cancelled order
     * already had its containers taken back, and delivering an order twice would move it to today.
     *
     * @return false, changing nothing, when the order isn't pending
     */
    public boolean deliver(long orderId) {
        Order order = this.orderService.findOrderByOrderId(orderId);
        if (!"Pending".equalsIgnoreCase(order.getStatus())) {
            return false;
        }

        this.saveDebt(order.getAmountPaid(), order.getTotalAmount(), order.getCustomerId(), order.getOrderId(),
                order.getOrderId());

        // An order edited while pending already has container activity: replace it, don't add to it.
        this.deleteOrderContainerActivity(order.getCustomerId(), order.getOrderId());

        int slimOutGoingCount = order.getSlimRefillOnlyCount() + order.getSlimFreeCount();
        int roundOutGoingCount = order.getRoundRefillOnlyCount() + order.getRoundFreeCount();
        int slimBuyCount = order.getSlimContainerOnlyCount() + order.getSlimRefillWithContainerCount();
        int roundBuyCount = order.getRoundContainerOnlyCount() + order.getRoundRefillWithContainerCount();

        this.saveContainerActivity(slimOutGoingCount, roundOutGoingCount, slimBuyCount, roundBuyCount,
                Integer.parseInt(order.getSlimReturned()), Integer.parseInt(order.getRoundReturned()),
                order.getCustomerId(), order.getOrderId());

        this.orderService.setToDelivered(orderId);
        return true;
    }

    /**
     * Cancels a pending order and takes back the containers it added to the customer's balance when
     * it was created. Only pending orders can be cancelled (the order list disables Cancel for the
     * others), so a repeated request can't undo the container balance twice.
     *
     * @return false, changing nothing, when the order isn't pending
     */
    public boolean cancel(long orderId) {
        Order order = this.orderService.findOrderByOrderId(orderId);
        if (!"Pending".equalsIgnoreCase(order.getStatus())) {
            return false;
        }

        this.orderService.cancelOrder(orderId);

        Customer customer = this.customerService.view(order.getCustomerId());
        customer.setTotalRound(customer.getTotalRound() - order.getRoundRefillOnlyCount()
                + Integer.parseInt(order.getRoundReturned()));
        customer.setTotalSlim(customer.getTotalSlim() - order.getSlimRefillOnlyCount()
                + Integer.parseInt(order.getSlimReturned()));
        this.customerService.update(customer);
        return true;
    }

    /** The order with a blank returned count stored as 0. */
    private static Order withReturnedCounts(Order order) {
        if (order.getRoundReturned().equalsIgnoreCase("")) {
            order.setRoundReturned("0");
        }
        if (order.getSlimReturned().equalsIgnoreCase("")) {
            order.setSlimReturned("0");
        }
        return order;
    }

    /**
     * Records what the customer still owes on an order (zero when paid in full), replacing the debt
     * recorded for the previous order id when there is one, and updates their A/R summary.
     */
    private void saveDebt(BigDecimal amountPaid, BigDecimal totalAmount, long customerId, long prevOrderId,
            long newOrderId) {
        BigDecimal deficit = Money.orZero(totalAmount).subtract(Money.orZero(amountPaid));

        Debt debtEntry = new Debt();
        debtEntry.setCustomerId(customerId);
        debtEntry.setOrderId(newOrderId);
        if (!Money.isZero(deficit)) {
            debtEntry.setAmount(deficit);
            if (Money.isZero(amountPaid)) {
                debtEntry.setRemarks("Total amount is: Php" + pesos(totalAmount)
                        + " but the customer hasn't paid yet. PreviousOrderId: " + prevOrderId);
            } else {
                debtEntry.setRemarks("Total amount is: Php" + pesos(totalAmount)
                        + " but the amount paid is only Php" + pesos(amountPaid) + ". PreviousOrderId: " + prevOrderId);
            }
            debtEntry.setCreatedAt(Date.valueOf(LocalDate.now()));
        }
        this.debtService.insert(debtEntry, prevOrderId);
    }

    /** An amount with its two decimals, as the debt's remarks show it: 165.00. */
    private static String pesos(BigDecimal amount) {
        return Money.orZero(amount).setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    /** Saves the containers an order borrows (B), buys (BC) and returns (RO). */
    private void saveContainerActivity(int slimBorrow, int roundBorrow, int slimBuy, int roundBuy, int slimReturned,
            int roundReturned, long customerId, long orderId) {
        this.insertContainerActivity(slimBorrow, roundBorrow, slimBuy, roundBuy, slimReturned, roundReturned,
                customerId, orderId, Timestamp.valueOf(LocalDateTime.now()));
    }

    /** The edited order is saved under a new id: moves its container activity there instead of copying it. */
    private void updateContainerActivity(int slimBorrow, int roundBorrow, int slimBuy, int roundBuy, int slimReturned,
            int roundReturned, long customerId, long orderId, long newOrderId, Timestamp containerActivityDate) {
        this.deleteOrderContainerActivity(customerId, orderId);
        this.insertContainerActivity(slimBorrow, roundBorrow, slimBuy, roundBuy, slimReturned, roundReturned,
                customerId, newOrderId, containerActivityDate);
    }

    private void insertContainerActivity(int slimBorrow, int roundBorrow, int slimBuy, int roundBuy, int slimReturned,
            int roundReturned, long customerId, long orderId, Timestamp createdAt) {
        this.containerService.insert(containerActivity("B", roundBorrow, slimBorrow, customerId, orderId, createdAt));
        this.containerService.insert(containerActivity("BC", roundBuy, slimBuy, customerId, orderId, createdAt));
        if (slimReturned != 0 || roundReturned != 0) {
            this.containerService.insert(
                    containerActivity("RO", roundReturned, slimReturned, customerId, orderId, createdAt));
        }
    }

    private static Container containerActivity(String status, int roundCount, int slimCount, long customerId,
            long orderId, Timestamp createdAt) {
        Container activity = new Container();
        activity.setCustomerId(customerId);
        activity.setOrderId(orderId);
        activity.setRoundCount(roundCount);
        activity.setSlimCount(slimCount);
        activity.setStatus(status);
        activity.setCreatedAt(createdAt);
        return activity;
    }

    /**
     * Deletes the borrow (B), buy (BC) and return-with-order (RO) rows recorded for an order.
     * Containers returned on their own (R) have no order and are never touched.
     */
    private void deleteOrderContainerActivity(long customerId, long orderId) {
        for (Container activity : this.containerService.findAllByCustomerIdAndOrderId(customerId, orderId)) {
            if (ORDER_CONTAINER_ACTIVITY.contains(activity.getStatus())) {
                this.containerService.delete(activity);
            }
        }
    }
}
