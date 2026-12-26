package com.acme.shop.web;

import com.acme.shop.model.Order;
import com.acme.shop.service.OrderService;

/** 订单接口层。 */
public class OrderController {
    private final OrderService service;

    public OrderController(OrderService service) {
        this.service = service;
    }

    public Order createOrder(String customerId, double amount) {
        return service.placeOrder(customerId, amount);
    }

    public Order getOrder(String id) {
        return service.find(id);
    }
}
