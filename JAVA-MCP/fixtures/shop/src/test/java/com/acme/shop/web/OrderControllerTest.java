package com.acme.shop.web;

import com.acme.shop.model.Order;
import com.acme.shop.repo.InMemoryOrderRepository;
import com.acme.shop.service.NotificationSender;
import com.acme.shop.service.OrderService;
import com.acme.shop.service.PricingCalculator;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;

class OrderControllerTest {

    @Test
    void shouldCreateOrder() {
        OrderService service = new OrderService(new InMemoryOrderRepository(), new PricingCalculator(), new NotificationSender());
        OrderController controller = new OrderController(service);
        Order order = controller.createOrder("c-2", 50.0);
        assertNotNull(order);
    }
}
