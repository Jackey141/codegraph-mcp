package com.acme.shop.repo;

import com.acme.shop.model.Order;

/** 订单存储抽象。 */
public interface OrderRepository {
    void save(Order order);

    Order findById(String id);
}
