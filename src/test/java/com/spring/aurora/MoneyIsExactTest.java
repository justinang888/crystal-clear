package com.spring.aurora;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Totals of money are exact to the centavo. Amounts are stored as numeric(10,2); adding or
 * subtracting them as doubles gives totals such as 0.30000000000000004, a customer who owes
 * 5.55E-17, or a total that is a fraction of a centavo short.
 */
class MoneyIsExactTest extends PostgresIntegrationTest {

    private long customerId;

    @BeforeEach
    void setUp() {
        this.customerId = insertCustomer("Test Customer");
    }

    private void debt(long customerId, String amount) {
        this.jdbc.update("INSERT INTO debt (customer_id, amount) VALUES (?, ?::numeric)", customerId, amount);
    }

    private void payment(long customerId, String amount, String withholdingTax) {
        this.jdbc.update("INSERT INTO payment (customer_id, amount, wh_tax) VALUES (?, ?::numeric, ?::numeric)",
                customerId, amount, withholdingTax);
    }

    private Map<String, Object> model(String url) throws Exception {
        return this.mvc.perform(get(url)).andReturn().getModelAndView().getModel();
    }

    /** A model value as the exact number it holds, however the controller typed it. */
    private static BigDecimal exact(Object value) {
        return new BigDecimal(String.valueOf(value));
    }

    @Test
    void aCustomerWhoPaidWhatTheyOweOwesExactlyNothing() throws Exception {
        debt(this.customerId, "0.10");
        debt(this.customerId, "0.20");
        payment(this.customerId, "0.30", "0.00");

        Object total = model("/debts/list?cid=" + this.customerId).get("debtsTotal");

        assertThat(exact(total)).isEqualByComparingTo("0");
    }

    @Test
    void aCustomersRunningTotalIsExactToTheCentavo() throws Exception {
        debt(this.customerId, "165.15");
        payment(this.customerId, "100.00", "0.05");

        Object total = model("/debts/list?cid=" + this.customerId).get("debtsTotal");

        assertThat(exact(total)).isEqualByComparingTo("65.10");
    }

    @Test
    void paymentsAddUpExactly() throws Exception {
        payment(this.customerId, "1.10", "0.00");
        payment(this.customerId, "2.20", "0.00");

        Object total = model("/payments/list?cid=" + this.customerId).get("paymentsTotal");

        assertThat(exact(total)).isEqualByComparingTo("3.30");
    }

    @Test
    void theArSummaryTotalIsExact() throws Exception {
        for (String name : new String[] {"Ana", "Ben", "Cora"}) {
            this.jdbc.update("INSERT INTO ar_summary (customer_id, ar_amount) VALUES (?, 10.10)", insertCustomer(name));
        }

        Object total = model("/debts/listAll").get("arTotal");

        assertThat(exact(total)).isEqualByComparingTo("30.30");
    }

    @Test
    void theOldArListLeavesOutCustomersWhoOweNothing() throws Exception {
        debt(this.customerId, "0.10");
        debt(this.customerId, "0.20");
        payment(this.customerId, "0.30", "0.00");

        Map<String, Object> model = model("/debts/listAllOld");

        assertThat((Map<?, ?>) model.get("debtsMap")).as("nobody owes anything").isEmpty();
        assertThat(exact(model.get("arTotal"))).isEqualByComparingTo("0");
    }

    @Test
    void anOrderPaidInPartOwesExactlyTheRest() throws Exception {
        insertProducts();
        this.mvc.perform(post("/orders/save")
                .param("order.customerId", String.valueOf(this.customerId))
                .param("order.deliveryReceiptNum", "DR-1")
                .param("order.roundRefillOnlyCount", "3")
                .param("order.roundReturned", "0")
                .param("order.slimReturned", "0")
                .param("order.totalAmount", "165.15")
                .param("order.amountPaid", "100.05")
                .param("opList[0].productId", "1").param("opList[0].quantity", "3"));
        long orderId = this.jdbc.queryForObject("SELECT max(order_id) FROM orders", Long.class);

        this.mvc.perform(post("/orders/deliver").param("orderId", String.valueOf(orderId)));

        Map<String, Object> debt = this.jdbc.queryForMap("SELECT amount, remarks FROM debt");
        assertThat((BigDecimal) debt.get("amount")).isEqualByComparingTo("65.10");
        assertThat(debt.get("remarks")).isEqualTo(
                "Total amount is: Php165.15 but the amount paid is only Php100.05. PreviousOrderId: " + orderId);
        Collection<BigDecimal> ar = this.jdbc.queryForList("SELECT ar_amount FROM ar_summary", BigDecimal.class);
        assertThat(ar).singleElement().satisfies(amount -> assertThat(amount).isEqualByComparingTo("65.10"));
    }
}
