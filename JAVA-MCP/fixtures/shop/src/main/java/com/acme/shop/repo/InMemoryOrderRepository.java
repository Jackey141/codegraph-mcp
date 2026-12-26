package com.acme.shop.repo;

import com.acme.shop.model.Order;

import java.util.HashMap;
import java.util.Map;

/** 内存版订单仓库。 */
public class InMemoryOrderRepository implements OrderRepository {
    private final Map<String, Order> store = new HashMap<>();

    @Override
    public void save(Order order) {
        store.put(order.getId(), order);
    }

    @Override
    public Order findById(String id) {
        return store.get(id);
    }
}
