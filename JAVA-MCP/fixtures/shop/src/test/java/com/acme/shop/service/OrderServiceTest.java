package com.acme.shop.service;

import com.acme.shop.model.Order;
import com.acme.shop.repo.InMemoryOrderRepository;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class OrderServiceTest {

    @Test
    void shouldPlaceOrder() {
        OrderService service = new OrderService(new InMemoryOrderRepository(), new PricingCalculator(), new NotificationSender());
        Order order = service.placeOrder("c-1", 100.0);
        assertEquals("CREATED", order.getStatus());
    }

    @Test
    void shouldFindOrder() {
        OrderService service = new OrderService(new InMemoryOrderRepository(), new PricingCalculator(), new NotificationSender());
        service.find("o-1");
    }
}
