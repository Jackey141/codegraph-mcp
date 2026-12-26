package com.acme.shop.service;

import com.acme.shop.model.Order;

/** 下单通知。 */
public class NotificationSender {
    public void notifyCreated(Order order) {
        System.out.println("order created: " + order.getId());
    }
}
