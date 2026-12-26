package com.acme.shop.service;

import com.acme.shop.model.Order;
import com.acme.shop.repo.OrderRepository;
import com.acme.shop.util.Ids;

/** 订单核心服务。 */
public class OrderService {
    private final OrderRepository repository;
    private final PricingCalculator calculator;
    private final NotificationSender notifier;

    public OrderService(OrderRepository repository, PricingCalculator calculator, NotificationSender notifier) {
        this.repository = repository;
        this.calculator = calculator;
        this.notifier = notifier;
    }

    /** 下单：建单 → 计价 → 落库 → 通知。 */
    public Order placeOrder(String customerId, double rawAmount) {
        Order order = new Order(Ids.nextId(), customerId, rawAmount);
        double total = calculator.calculate(order);
        order.setAmount(total);
        repository.save(order);
        notifier.notifyCreated(order);
        return order;
    }

    public Order find(String id) {
        return repository.findById(id);
    }
}
