package com.spring.aurora;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;

import java.math.BigDecimal;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.spring.aurora.service.ContainerService;
import com.spring.aurora.service.CustomerService;

/**
 * Creating, editing, delivering and cancelling an order each write several tables: the order and
 * its lines, the debt and A/R summary, container activity and the customer's container balance.
 * If one write fails, none of them may stay: half a save leaves balances and A/R that don't add up.
 * Each test makes one of the later writes fail and checks that the earlier ones were undone.
 */
class OrderSavesAreAtomicTest extends PostgresIntegrationTest {

    private static final String FAILURE = "the database went away";

    @MockitoSpyBean
    private ContainerService containerService;

    @MockitoSpyBean
    private CustomerService customerService;

    private long customerId;

    @BeforeEach
    void setUp() {
        insertProducts();
        this.customerId = insertCustomer("Test Customer");
    }

    /** 3 round refills at 55.00, 1 round container returned, unpaid. */
    private MockHttpServletRequestBuilder newOrder() {
        return post("/orders/save")
                .param("order.customerId", String.valueOf(this.customerId))
                .param("order.deliveryReceiptNum", "DR-1")
                .param("order.roundRefillOnlyCount", "3")
                .param("order.roundReturned", "1")
                .param("order.slimReturned", "0")
                .param("order.totalAmount", "165.00")
                .param("order.amountPaid", "0")
                .param("orderInterval", "5")
                .param("opList[0].productId", "1").param("opList[0].quantity", "3");
    }

    private long createOrder() throws Exception {
        this.mvc.perform(newOrder()).andExpect(redirectedUrl("/orders/list"));
        return this.jdbc.queryForObject("SELECT max(order_id) FROM orders", Long.class);
    }

    private void deliver(long orderId) throws Exception {
        this.mvc.perform(post("/orders/deliver").param("orderId", String.valueOf(orderId)))
                .andExpect(redirectedUrl("/orders/list"));
    }

    /** Runs the request and checks it failed with the planted error, not something else. */
    private void failsPartWay(MockHttpServletRequestBuilder request) {
        assertThatThrownBy(() -> this.mvc.perform(request)).satisfies(error -> {
            Throwable cause = error;
            while (cause.getCause() != null) {
                cause = cause.getCause();
            }
            assertThat(cause).hasMessage(FAILURE);
        });
    }

    private void failOnContainerActivity() {
        doThrow(new IllegalStateException(FAILURE)).when(this.containerService).insert(any());
    }

    private void failOnCustomerUpdate() {
        doThrow(new IllegalStateException(FAILURE)).when(this.customerService).update(any());
    }

    private int count(String table) {
        return this.jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
    }

    private Map<String, Object> customer() {
        return this.jdbc.queryForMap("SELECT * FROM customer WHERE customer_id = ?", this.customerId);
    }

    @Test
    void aNewOrderThatFailsLeavesNoOrderBehind() {
        failOnCustomerUpdate();

        // The order row is written before the customer's container balance.
        failsPartWay(newOrder());

        assertThat(count("orders")).isZero();
        assertThat(count("order_product")).isZero();
        assertThat(customer().get("total_round")).isEqualTo(0);
    }

    @Test
    void aDeliveryThatFailsLeavesTheOrderPendingWithNoDebt() throws Exception {
        long orderId = createOrder();
        failOnContainerActivity();

        // The debt and A/R are written before the container activity.
        failsPartWay(post("/orders/deliver").param("orderId", String.valueOf(orderId)));

        assertThat(this.jdbc.queryForObject("SELECT status FROM orders WHERE order_id = ?", String.class, orderId))
                .isEqualTo("Pending");
        assertThat(count("debt")).isZero();
        assertThat(count("ar_summary")).isZero();
    }

    @Test
    void anEditThatFailsKeepsTheOriginalOrder() throws Exception {
        long orderId = createOrder();
        deliver(orderId);
        String createdAt = this.jdbc.queryForObject("SELECT created_at FROM orders WHERE order_id = ?",
                String.class, orderId);
        failOnContainerActivity();

        // The edit deletes the order and inserts it again before it rewrites the container activity.
        failsPartWay(post("/orders/update")
                .param("order.orderId", String.valueOf(orderId))
                .param("order.customerId", String.valueOf(this.customerId))
                .param("order.deliveryReceiptNum", "DR-1")
                .param("order.status", "Delivered")
                .param("order.createdAt", createdAt)
                .param("order.roundRefillOnlyCount", "3")
                .param("order.roundReturned", "2")
                .param("order.totalAmount", "165.00")
                .param("order.amountPaid", "165.00")
                .param("opList[0].productId", "1").param("opList[0].quantity", "3"));

        assertThat(this.jdbc.queryForList("SELECT order_id FROM orders", Long.class)).containsExactly(orderId);
        assertThat(this.jdbc.queryForObject("SELECT amount FROM debt WHERE linked_order_id = ?", BigDecimal.class, orderId))
                .isEqualByComparingTo("165.00");
        assertThat(this.jdbc.queryForObject("SELECT ar_amount FROM ar_summary", BigDecimal.class))
                .isEqualByComparingTo("165.00");
        assertThat(count("container")).as("the delivered order's B, BC and RO rows").isEqualTo(3);
        assertThat(customer().get("total_round")).as("borrowed 3, returned 1").isEqualTo(2);
    }

    @Test
    void aCancellationThatFailsLeavesTheOrderPending() throws Exception {
        long orderId = createOrder();
        failOnCustomerUpdate();

        // The order is marked cancelled before its containers are taken back.
        failsPartWay(post("/orders/cancel").param("orderId", String.valueOf(orderId)));

        assertThat(this.jdbc.queryForObject("SELECT status FROM orders WHERE order_id = ?", String.class, orderId))
                .isEqualTo("Pending");
        assertThat(customer().get("total_round")).isEqualTo(2);
    }
}
